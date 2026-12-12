package com.example.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.VoiceStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Manages real-time squad voice capture (AudioRecord + AcousticEchoCanceler + NoiseSuppressor + IMA-ADPCM)
 * and multi-speaker AudioTrack playback inside a Tactical Pitch room.
 * Hardened against Huawei/EMUI/HarmonyOS audio HAL init failures, routing locks, and concurrent release races.
 */
class SquadVoiceManager(
  context: Context,
  private val scope: CoroutineScope,
  private val onVoiceChunkCaptured: (audioB64: String, speaking: Boolean, rmsLevel: Float) -> Unit,
  private val onMicStatusError: (String) -> Unit,
) {
  private val appContext = context.applicationContext
  private val audioManager =
    runCatching { appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }.getOrNull()

  private val recorderLock = Any()
  private var captureJob: Job? = null
  private var activeRecorder: AudioRecord? = null
  private var echoCanceler: AcousticEchoCanceler? = null
  private var noiseSuppressor: NoiseSuppressor? = null

  private data class SpeakerTrack(
    val track: AudioTrack,
    val lock: Any = Any(),
    @Volatile var released: Boolean = false,
    @Volatile var lastSeq: Long = -1L,
  )

  private val playbackTracks = ConcurrentHashMap<String, SpeakerTrack>()

  @Volatile private var soundEnabled: Boolean = true
  @Volatile private var micEnabled: Boolean = false

  fun hasRecordPermission(): Boolean =
    ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
      PackageManager.PERMISSION_GRANTED

  fun setSoundEnabled(enabled: Boolean) {
    soundEnabled = enabled
    if (!enabled) {
      releaseAllPlaybackTracks()
    }
    updateAudioRouting()
  }

  @SuppressLint("MissingPermission")
  fun startCapture(): Boolean {
    if (!hasRecordPermission()) {
      onMicStatusError("Microphone permission is required to talk to teammates.")
      return false
    }
    if (captureJob?.isActive == true) {
      micEnabled = true
      updateAudioRouting()
      return true
    }

    val minBufBytes =
      try {
        AudioRecord.getMinBufferSize(
          ImaAdpcmCodec.SAMPLE_RATE,
          AudioFormat.CHANNEL_IN_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
        )
      } catch (e: Exception) {
        Log.w(TAG, "AudioRecord.getMinBufferSize failed", e)
        -1
      }
    if (minBufBytes <= 0) {
      onMicStatusError("Microphone input is unavailable on this device.")
      return false
    }

    val chunkSamples = CHUNK_SAMPLES
    val bufferBytes = maxOf(minBufBytes * 2, chunkSamples * 4)

    val recorder = createInitializedRecorder(bufferBytes)
    if (recorder == null) {
      onMicStatusError("Microphone hardware is unavailable.")
      return false
    }

    try {
      runCatching {
        if (AcousticEchoCanceler.isAvailable()) {
          echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
        }
      }
      runCatching {
        if (NoiseSuppressor.isAvailable()) {
          noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
        }
      }
      recorder.startRecording()
    } catch (e: Throwable) {
      Log.w(TAG, "AudioRecord failed to start", e)
      releaseRecorderResources(recorder)
      onMicStatusError("Could not start microphone capture.")
      return false
    }

    synchronized(recorderLock) {
      activeRecorder = recorder
    }
    micEnabled = true
    updateAudioRouting()

    captureJob =
      scope.launch(Dispatchers.IO) {
        val chunkBuffer = ShortArray(chunkSamples)
        var silentChunks = 0
        var lastSpeakingSent = false

        try {
          while (isActive && micEnabled) {
            var filled = 0
            while (filled < chunkSamples && isActive && micEnabled) {
              val read =
                try {
                  recorder.read(
                    chunkBuffer,
                    filled,
                    chunkSamples - filled,
                    AudioRecord.READ_BLOCKING,
                  )
                } catch (e: Throwable) {
                  Log.w(TAG, "AudioRecord.read threw exception", e)
                  -1
                }
              if (read <= 0) {
                break
              }
              filled += read
            }

            if (!isActive || !micEnabled || filled <= 0) break

            val rms = ImaAdpcmCodec.normalizedRms(chunkBuffer, filled)
            val isSpeech = rms >= SPEECH_RMS_THRESHOLD
            if (isSpeech) {
              silentChunks = 0
            } else {
              silentChunks++
            }

            if (isSpeech || silentChunks <= TRAILING_HANGOVER_CHUNKS) {
              val encoded = ImaAdpcmCodec.encode(chunkBuffer, filled)
              if (encoded.isNotEmpty()) {
                val b64 = Base64.encodeToString(encoded, Base64.NO_WRAP)
                lastSpeakingSent = true
                onVoiceChunkCaptured(b64, true, rms)
              }
            } else if (lastSpeakingSent) {
              lastSpeakingSent = false
              onVoiceChunkCaptured("", false, 0f)
            }
          }
        } catch (e: Throwable) {
          Log.w(TAG, "Audio capture loop interrupted", e)
        } finally {
          synchronized(recorderLock) {
            if (activeRecorder === recorder) {
              activeRecorder = null
            }
          }
          releaseRecorderResources(recorder)
        }
      }
    return true
  }

  @SuppressLint("MissingPermission")
  private fun createInitializedRecorder(bufferBytes: Int): AudioRecord? {
    // Try VOICE_COMMUNICATION first for hardware AEC, then fall back to MIC (common requirement on Huawei/EMUI HALs)
    val sources =
      listOf(
        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
        MediaRecorder.AudioSource.MIC,
      )
    for (source in sources) {
      val candidate =
        try {
          AudioRecord(
            source,
            ImaAdpcmCodec.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferBytes,
          )
        } catch (e: Throwable) {
          Log.w(TAG, "Unable to construct AudioRecord with source=$source", e)
          null
        }
      if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
        return candidate
      }
      runCatching { candidate?.release() }
    }
    return null
  }

  fun stopCapture() {
    micEnabled = false
    captureJob?.cancel()
    captureJob = null
    val recorderToRelease =
      synchronized(recorderLock) {
        val current = activeRecorder
        activeRecorder = null
        current
      }
    recorderToRelease?.let { releaseRecorderResources(it) }
    updateAudioRouting()
  }

  fun onRemoteStreamsUpdated(streams: List<VoiceStream>, localUid: String) {
    if (!soundEnabled) return
    val activeRemoteUids = HashSet<String>(streams.size)
    var tracksChanged = false

    for (stream in streams) {
      if (stream.speakerUid == localUid || stream.speakerUid.isBlank()) continue
      activeRemoteUids.add(stream.speakerUid)

      if (!stream.speaking || stream.audioB64.isBlank()) continue
      if (stream.sampleRate != ImaAdpcmCodec.SAMPLE_RATE.toLong()) continue

      var speakerEntry = playbackTracks[stream.speakerUid]
      if (speakerEntry == null) {
        val newTrack = createSpeakerAudioTrack() ?: continue
        val candidate = SpeakerTrack(track = newTrack, lastSeq = -1L)
        val existing = playbackTracks.putIfAbsent(stream.speakerUid, candidate)
        if (existing != null) {
          safeReleaseTrack(candidate)
          speakerEntry = existing
        } else {
          speakerEntry = candidate
          tracksChanged = true
        }
      }

      // Skip already-played sequence packets (allow wrap/reset if speaker rejoined with lower seq)
      if (stream.seq == speakerEntry.lastSeq) continue
      speakerEntry.lastSeq = stream.seq

      val b64 = stream.audioB64
      val entry = speakerEntry
      scope.launch(Dispatchers.Default) {
        try {
          if (!soundEnabled || entry.released) return@launch
          val compressed = Base64.decode(b64, Base64.DEFAULT)
          val pcm = ImaAdpcmCodec.decode(compressed)
          if (pcm.isEmpty() || !soundEnabled || entry.released) return@launch

          synchronized(entry.lock) {
            if (entry.released || !soundEnabled) return@synchronized
            val track = entry.track
            if (track.state == AudioTrack.STATE_INITIALIZED) {
              if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                track.play()
              }
              track.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING)
            }
          }
        } catch (e: Throwable) {
          Log.w(TAG, "Failed decoding/playing voice chunk from ${stream.speakerUid}", e)
        }
      }
    }

    // Release AudioTracks for peers no longer present
    val stale = playbackTracks.keys.filter { it !in activeRemoteUids }
    for (uid in stale) {
      playbackTracks.remove(uid)?.let { entry ->
        safeReleaseTrack(entry)
        tracksChanged = true
      }
    }

    if (tracksChanged) {
      updateAudioRouting()
    }
  }

  fun stopAll() {
    stopCapture()
    releaseAllPlaybackTracks()
    resetAudioRouting()
  }

  private fun createSpeakerAudioTrack(): AudioTrack? {
    return try {
      val reportedMin =
        AudioTrack.getMinBufferSize(
          ImaAdpcmCodec.SAMPLE_RATE,
          AudioFormat.CHANNEL_OUT_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
        )
      val minOut =
        if (reportedMin > 0) maxOf(reportedMin, CHUNK_SAMPLES * 4)
        else CHUNK_SAMPLES * 8

      val attributes =
        AudioAttributes.Builder()
          .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
          .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
          .build()

      val format =
        AudioFormat.Builder()
          .setSampleRate(ImaAdpcmCodec.SAMPLE_RATE)
          .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
          .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
          .build()

      val track =
        AudioTrack.Builder()
          .setAudioAttributes(attributes)
          .setAudioFormat(format)
          .setTransferMode(AudioTrack.MODE_STREAM)
          .setBufferSizeInBytes(minOut)
          .build()

      if (track.state != AudioTrack.STATE_INITIALIZED) {
        runCatching { track.release() }
        null
      } else {
        track
      }
    } catch (e: Throwable) {
      Log.w(TAG, "Unable to create speaker AudioTrack", e)
      null
    }
  }

  private fun updateAudioRouting() {
    val am = audioManager ?: return
    val needsCommunicationRouting = micEnabled || (soundEnabled && playbackTracks.isNotEmpty())
    try {
      if (needsCommunicationRouting) {
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          val devices = am.availableCommunicationDevices
          val hasHeadset =
            devices.any {
              it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
          if (!hasHeadset) {
            val speaker = devices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            if (speaker != null) {
              am.setCommunicationDevice(speaker)
            }
          }
        } else {
          @Suppress("DEPRECATION")
          am.isSpeakerphoneOn = true
        }
      } else {
        resetAudioRouting()
      }
    } catch (e: Throwable) {
      Log.w(TAG, "Unable to adjust audio routing", e)
    }
  }

  private fun resetAudioRouting() {
    val am = audioManager ?: return
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        am.clearCommunicationDevice()
      } else {
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = false
      }
      am.mode = AudioManager.MODE_NORMAL
    } catch (e: Throwable) {
      Log.w(TAG, "Unable to reset audio routing", e)
    }
  }

  private fun releaseRecorderResources(recorder: AudioRecord) {
    synchronized(recorderLock) {
      runCatching { echoCanceler?.release() }
      echoCanceler = null
      runCatching { noiseSuppressor?.release() }
      noiseSuppressor = null
      runCatching {
        if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
          recorder.stop()
        }
      }
      runCatching { recorder.release() }
    }
  }

  private fun releaseAllPlaybackTracks() {
    val snapshot = playbackTracks.values.toList()
    playbackTracks.clear()
    for (entry in snapshot) {
      safeReleaseTrack(entry)
    }
  }

  private fun safeReleaseTrack(entry: SpeakerTrack) {
    entry.released = true
    synchronized(entry.lock) {
      runCatching {
        if (entry.track.playState == AudioTrack.PLAYSTATE_PLAYING) {
          entry.track.stop()
        }
      }
      runCatching { entry.track.release() }
    }
  }

  companion object {
    private const val TAG = "SquadVoiceManager"
    // 240 ms per packet @ 8000 Hz = 1920 samples (~964 bytes compressed)
    private const val CHUNK_SAMPLES = 1920
    private const val SPEECH_RMS_THRESHOLD = 0.0045f
    private const val TRAILING_HANGOVER_CHUNKS = 3
  }
}
