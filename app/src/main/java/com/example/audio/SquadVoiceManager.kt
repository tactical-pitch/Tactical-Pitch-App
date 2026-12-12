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
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Manages real-time squad voice capture (AudioRecord + AcousticEchoCanceler + NoiseSuppressor + IMA-ADPCM)
 * and multi-speaker AudioTrack playback inside a Tactical Pitch room.
 *
 * All native AudioRecord calls execute exclusively on a single dedicated capture thread (with non-blocking reads)
 * and all native AudioTrack calls execute exclusively on a single dedicated playback thread, preventing native
 * audio HAL deadlocks, Main-thread ANRs, and concurrent stop/release crashes across Huawei/Samsung/Pixel devices.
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

  private val captureDispatcher =
    Executors.newSingleThreadExecutor { r ->
      Thread(r, "SquadVoiceCapture").apply { isDaemon = true }
    }.asCoroutineDispatcher()

  private val playbackDispatcher =
    Executors.newSingleThreadExecutor { r ->
      Thread(r, "SquadVoicePlayback").apply { isDaemon = true }
    }.asCoroutineDispatcher()

  private var captureJob: Job? = null

  // Accessed exclusively on playbackDispatcher
  private data class SpeakerTrack(
    val track: AudioTrack,
    var lastSeq: Long = -1L,
  )

  private val playbackTracks = HashMap<String, SpeakerTrack>()
  private var lastRoutingNeedsComm: Boolean? = null

  @Volatile private var soundEnabled: Boolean = true
  @Volatile private var micEnabled: Boolean = false
  @Volatile private var isShutDown: Boolean = false

  fun hasRecordPermission(): Boolean =
    ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
      PackageManager.PERMISSION_GRANTED

  fun setSoundEnabled(enabled: Boolean) {
    if (isShutDown) return
    soundEnabled = enabled
    scope.launch(playbackDispatcher) {
      if (!enabled) {
        releaseAllPlaybackTracksOnPlaybackThread()
      }
      updateAudioRoutingLocked()
    }
  }

  @SuppressLint("MissingPermission")
  fun startCapture(): Boolean {
    if (isShutDown) return false
    if (!hasRecordPermission()) {
      onMicStatusError("Microphone permission is required to talk to teammates.")
      return false
    }
    if (captureJob?.isActive == true) {
      micEnabled = true
      scope.launch(playbackDispatcher) { updateAudioRoutingLocked() }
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

    micEnabled = true
    scope.launch(playbackDispatcher) { updateAudioRoutingLocked() }

    captureJob =
      scope.launch(captureDispatcher) {
        var recorder: AudioRecord? = null
        var echoCanceler: AcousticEchoCanceler? = null
        var noiseSuppressor: NoiseSuppressor? = null
        val chunkBuffer = ShortArray(chunkSamples)
        var silentChunks = 0
        var lastSpeakingSent = false

        try {
          recorder = createInitializedRecorder(bufferBytes)
          if (recorder == null) {
            micEnabled = false
            onMicStatusError("Microphone hardware is unavailable.")
            return@launch
          }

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

          try {
            recorder.startRecording()
          } catch (e: Throwable) {
            Log.w(TAG, "AudioRecord failed to start", e)
            micEnabled = false
            onMicStatusError("Could not start microphone capture.")
            return@launch
          }

          while (isActive && micEnabled && !isShutDown) {
            var filled = 0
            while (filled < chunkSamples && isActive && micEnabled && !isShutDown) {
              val read =
                try {
                  recorder.read(
                    chunkBuffer,
                    filled,
                    chunkSamples - filled,
                    AudioRecord.READ_NON_BLOCKING,
                  )
                } catch (e: Throwable) {
                  Log.w(TAG, "AudioRecord.read threw exception", e)
                  -1
                }
              if (read < 0) {
                filled = -1
                break
              }
              if (read == 0) {
                delay(12L)
                continue
              }
              filled += read
            }

            if (!isActive || !micEnabled || isShutDown || filled <= 0) {
              if (filled < 0) {
                micEnabled = false
                onMicStatusError("Microphone stream interrupted.")
              }
              break
            }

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
          withContext(NonCancellable) {
            releaseRecorderResources(recorder, echoCanceler, noiseSuppressor)
          }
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
    if (!isShutDown) {
      scope.launch(playbackDispatcher) { updateAudioRoutingLocked() }
    }
  }

  fun onRemoteStreamsUpdated(streams: List<VoiceStream>, localUid: String) {
    if (isShutDown) return
    // Snapshot stream list before crossing to single playback thread
    val snapshot = streams.toList()
    scope.launch(playbackDispatcher) {
      if (isShutDown || !soundEnabled) {
        releaseAllPlaybackTracksOnPlaybackThread()
        updateAudioRoutingLocked()
        return@launch
      }

      val activeRemoteUids = HashSet<String>(snapshot.size)
      var tracksChanged = false

      for (stream in snapshot) {
        if (stream.speakerUid == localUid || stream.speakerUid.isBlank()) continue
        activeRemoteUids.add(stream.speakerUid)

        if (!stream.speaking || stream.audioB64.isBlank()) continue
        if (stream.sampleRate != ImaAdpcmCodec.SAMPLE_RATE.toLong()) continue

        var speakerEntry = playbackTracks[stream.speakerUid]
        if (speakerEntry == null) {
          val newTrack = createSpeakerAudioTrack() ?: continue
          speakerEntry = SpeakerTrack(track = newTrack, lastSeq = -1L)
          playbackTracks[stream.speakerUid] = speakerEntry
          tracksChanged = true
        }

        // Skip duplicate sequence packets
        if (stream.seq == speakerEntry.lastSeq) continue
        speakerEntry.lastSeq = stream.seq

        try {
          val compressed = Base64.decode(stream.audioB64, Base64.DEFAULT)
          val pcm = ImaAdpcmCodec.decode(compressed)
          if (pcm.isEmpty()) continue

          val track = speakerEntry.track
          if (track.state == AudioTrack.STATE_INITIALIZED) {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
              track.play()
            }
            val written = track.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING)
            if (written < 0) {
              // AudioTrack died (e.g. Bluetooth / audio route disconnect): recycle so next packet rebuilds cleanly
              Log.w(TAG, "AudioTrack write error=$written for ${stream.speakerUid}; recycling")
              playbackTracks.remove(stream.speakerUid)
              safeReleaseTrack(speakerEntry)
              tracksChanged = true
            }
          }
        } catch (e: Throwable) {
          Log.w(TAG, "Failed decoding/playing voice chunk from ${stream.speakerUid}", e)
        }
      }

      // Release AudioTracks for peers no longer present
      val staleKeys = playbackTracks.keys.filter { it !in activeRemoteUids }
      for (uid in staleKeys) {
        playbackTracks.remove(uid)?.let { entry ->
          safeReleaseTrack(entry)
          tracksChanged = true
        }
      }

      if (tracksChanged) {
        updateAudioRoutingLocked()
      }
    }
  }

  fun stopAll() {
    micEnabled = false
    captureJob?.cancel()
    captureJob = null
    if (!isShutDown) {
      scope.launch(playbackDispatcher) {
        withContext(NonCancellable) {
          releaseAllPlaybackTracksOnPlaybackThread()
          resetAudioRouting()
        }
      }
    }
  }

  fun shutdown() {
    isShutDown = true
    micEnabled = false
    captureJob?.cancel()
    captureJob = null
    runCatching {
      playbackDispatcher.executor.execute {
        releaseAllPlaybackTracksOnPlaybackThread()
        resetAudioRouting()
      }
    }
    runCatching { captureDispatcher.close() }
    runCatching { playbackDispatcher.close() }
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

  private fun updateAudioRoutingLocked() {
    val am = audioManager ?: return
    val needsCommunicationRouting = micEnabled || (soundEnabled && playbackTracks.isNotEmpty())
    if (lastRoutingNeedsComm == needsCommunicationRouting) return
    lastRoutingNeedsComm = needsCommunicationRouting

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
    lastRoutingNeedsComm = false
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

  private fun releaseRecorderResources(
    recorder: AudioRecord?,
    echoCanceler: AcousticEchoCanceler?,
    noiseSuppressor: NoiseSuppressor?,
  ) {
    runCatching { echoCanceler?.release() }
    runCatching { noiseSuppressor?.release() }
    if (recorder != null) {
      runCatching {
        if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
          recorder.stop()
        }
      }
      runCatching { recorder.release() }
    }
  }

  private fun releaseAllPlaybackTracksOnPlaybackThread() {
    if (playbackTracks.isEmpty()) return
    val snapshot = playbackTracks.values.toList()
    playbackTracks.clear()
    for (entry in snapshot) {
      safeReleaseTrack(entry)
    }
  }

  private fun safeReleaseTrack(entry: SpeakerTrack) {
    runCatching {
      if (entry.track.playState == AudioTrack.PLAYSTATE_PLAYING) {
        entry.track.stop()
      }
    }
    runCatching { entry.track.release() }
  }

  companion object {
    private const val TAG = "SquadVoiceManager"
    // 240 ms per packet @ 8000 Hz = 1920 samples (~964 bytes compressed)
    private const val CHUNK_SAMPLES = 1920
    private const val SPEECH_RMS_THRESHOLD = 0.010f
    private const val TRAILING_HANGOVER_CHUNKS = 3
  }
}
