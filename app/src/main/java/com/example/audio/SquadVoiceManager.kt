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
 */
class SquadVoiceManager(
  context: Context,
  private val scope: CoroutineScope,
  private val onVoiceChunkCaptured: (audioB64: String, speaking: Boolean, rmsLevel: Float) -> Unit,
  private val onMicStatusError: (String) -> Unit,
) {
  private val appContext = context.applicationContext
  private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

  private var captureJob: Job? = null
  private var activeRecorder: AudioRecord? = null
  private var echoCanceler: AcousticEchoCanceler? = null
  private var noiseSuppressor: NoiseSuppressor? = null

  private data class SpeakerTrack(
    val track: AudioTrack,
    var lastSeq: Long = -1L,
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
      AudioRecord.getMinBufferSize(
        ImaAdpcmCodec.SAMPLE_RATE,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
      )
    if (minBufBytes <= 0) {
      onMicStatusError("Microphone input is unavailable on this device.")
      return false
    }

    val chunkSamples = CHUNK_SAMPLES
    val bufferBytes = maxOf(minBufBytes * 2, chunkSamples * 4)

    val recorder =
      try {
        AudioRecord(
          MediaRecorder.AudioSource.VOICE_COMMUNICATION,
          ImaAdpcmCodec.SAMPLE_RATE,
          AudioFormat.CHANNEL_IN_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
          bufferBytes,
        )
      } catch (e: Exception) {
        Log.w(TAG, "Unable to construct AudioRecord", e)
        null
      }

    if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
      recorder?.release()
      onMicStatusError("Microphone hardware is unavailable.")
      return false
    }

    try {
      if (AcousticEchoCanceler.isAvailable()) {
        echoCanceler = AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { enabled = true }
      }
      if (NoiseSuppressor.isAvailable()) {
        noiseSuppressor = NoiseSuppressor.create(recorder.audioSessionId)?.apply { enabled = true }
      }
      recorder.startRecording()
    } catch (e: Exception) {
      Log.w(TAG, "AudioRecord failed to start", e)
      releaseRecorderResources(recorder)
      onMicStatusError("Could not start microphone capture.")
      return false
    }

    activeRecorder = recorder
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
                recorder.read(
                  chunkBuffer,
                  filled,
                  chunkSamples - filled,
                  AudioRecord.READ_BLOCKING,
                )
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
              val b64 = Base64.encodeToString(encoded, Base64.NO_WRAP)
              lastSpeakingSent = true
              onVoiceChunkCaptured(b64, true, rms)
            } else if (lastSpeakingSent) {
              lastSpeakingSent = false
              onVoiceChunkCaptured("", false, 0f)
            }
          }
        } catch (e: Exception) {
          Log.w(TAG, "Audio capture loop interrupted", e)
        } finally {
          releaseRecorderResources(recorder)
        }
      }
    return true
  }

  fun stopCapture() {
    micEnabled = false
    captureJob?.cancel()
    captureJob = null
    activeRecorder?.let { releaseRecorderResources(it) }
    activeRecorder = null
    updateAudioRouting()
  }

  fun onRemoteStreamsUpdated(streams: List<VoiceStream>, localUid: String) {
    if (!soundEnabled) return
    val activeRemoteUids = HashSet<String>(streams.size)

    for (stream in streams) {
      if (stream.speakerUid == localUid || stream.speakerUid.isBlank()) continue
      activeRemoteUids.add(stream.speakerUid)

      if (!stream.speaking || stream.audioB64.isBlank()) continue
      if (stream.sampleRate != ImaAdpcmCodec.SAMPLE_RATE.toLong()) continue

      val speakerEntry =
        playbackTracks.getOrPut(stream.speakerUid) {
          SpeakerTrack(track = createSpeakerAudioTrack(), lastSeq = -1L)
        }

      // Skip already-played sequence packets (allow wrap/reset if speaker rejoined with lower seq)
      if (stream.seq == speakerEntry.lastSeq) continue
      speakerEntry.lastSeq = stream.seq

      val b64 = stream.audioB64
      scope.launch(Dispatchers.Default) {
        try {
          if (!soundEnabled) return@launch
          val compressed = Base64.decode(b64, Base64.DEFAULT)
          val pcm = ImaAdpcmCodec.decode(compressed)
          if (pcm.isNotEmpty() && soundEnabled) {
            val track = speakerEntry.track
            if (track.state == AudioTrack.STATE_INITIALIZED) {
              if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                track.play()
              }
              track.write(pcm, 0, pcm.size)
            }
          }
        } catch (e: Exception) {
          Log.w(TAG, "Failed decoding/playing voice chunk from ${stream.speakerUid}", e)
        }
      }
    }

    // Release AudioTracks for peers no longer present
    val stale = playbackTracks.keys.filter { it !in activeRemoteUids }
    for (uid in stale) {
      playbackTracks.remove(uid)?.track?.let { safeReleaseTrack(it) }
    }
  }

  fun stopAll() {
    stopCapture()
    releaseAllPlaybackTracks()
    resetAudioRouting()
  }

  private fun createSpeakerAudioTrack(): AudioTrack {
    val minOut =
      AudioTrack.getMinBufferSize(
        ImaAdpcmCodec.SAMPLE_RATE,
        AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
      ).coerceAtLeast(CHUNK_SAMPLES * 4)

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

    return AudioTrack.Builder()
      .setAudioAttributes(attributes)
      .setAudioFormat(format)
      .setTransferMode(AudioTrack.MODE_STREAM)
      .setBufferSizeInBytes(minOut)
      .build()
  }

  private fun updateAudioRouting() {
    val am = audioManager ?: return
    try {
      if (micEnabled || soundEnabled) {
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
    } catch (e: Exception) {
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
    } catch (e: Exception) {
      Log.w(TAG, "Unable to reset audio routing", e)
    }
  }

  private fun releaseRecorderResources(recorder: AudioRecord) {
    try {
      echoCanceler?.release()
    } catch (_: Exception) {}
    echoCanceler = null
    try {
      noiseSuppressor?.release()
    } catch (_: Exception) {}
    noiseSuppressor = null
    try {
      if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
        recorder.stop()
      }
    } catch (_: Exception) {}
    try {
      recorder.release()
    } catch (_: Exception) {}
  }

  private fun releaseAllPlaybackTracks() {
    val snapshot = playbackTracks.values.toList()
    playbackTracks.clear()
    for (entry in snapshot) {
      safeReleaseTrack(entry.track)
    }
  }

  private fun safeReleaseTrack(track: AudioTrack) {
    try {
      if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
        track.stop()
      }
    } catch (_: Exception) {}
    try {
      track.release()
    } catch (_: Exception) {}
  }

  companion object {
    private const val TAG = "SquadVoiceManager"
    // 240 ms per packet @ 8000 Hz = 1920 samples (~964 bytes compressed)
    private const val CHUNK_SAMPLES = 1920
    private const val SPEECH_RMS_THRESHOLD = 0.0045f
    private const val TRAILING_HANGOVER_CHUNKS = 3
  }
}
