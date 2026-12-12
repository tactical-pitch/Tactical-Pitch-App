package com.example.audio

import kotlin.math.sqrt

/**
 * Pure Kotlin 4-bit IMA-ADPCM codec tuned for 8 kHz mono squad voice chunks (~4:1 compression).
 * A 240ms chunk (1,920 PCM16 samples) compresses to 964 bytes (~1.29 KB Base64),
 * keeping real-time Firestore voice packets compact and fast.
 */
object ImaAdpcmCodec {
  const val SAMPLE_RATE = 8000

  private val INDEX_TABLE =
    intArrayOf(-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8)

  private val STEP_TABLE =
    intArrayOf(
      7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
      50, 55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230,
      253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963,
      1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327,
      3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442,
      11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794,
      32767,
    )

  fun encode(pcm: ShortArray, sampleCount: Int = pcm.size): ByteArray {
    if (sampleCount <= 0) return ByteArray(0)
    val count = sampleCount.coerceAtMost(pcm.size)
    val payloadBytes = (count + 1) / 2
    val out = ByteArray(4 + payloadBytes)

    var predictor = pcm[0].toInt()
    var stepIndex = 0
    // Initial 4-byte state header: predictor (LE 16-bit), stepIndex, flags(hasOddTail)
    out[0] = (predictor and 0xFF).toByte()
    out[1] = ((predictor shr 8) and 0xFF).toByte()
    out[2] = stepIndex.toByte()
    out[3] = if (count % 2 == 1) 1 else 0

    var outByteIdx = 4
    var lowNibble = 0
    for (i in 0 until count) {
      val sample = pcm[i].toInt()
      val step = STEP_TABLE[stepIndex]
      var diff = sample - predictor
      var code = 0
      if (diff < 0) {
        code = 8
        diff = -diff
      }

      var vpDiff = step shr 3
      if (diff >= step) {
        code = code or 4
        diff -= step
        vpDiff += step
      }
      val step2 = step shr 1
      if (diff >= step2) {
        code = code or 2
        diff -= step2
        vpDiff += step2
      }
      val step4 = step shr 2
      if (diff >= step4) {
        code = code or 1
        vpDiff += step4
      }

      if ((code and 8) != 0) {
        predictor -= vpDiff
      } else {
        predictor += vpDiff
      }
      predictor = predictor.coerceIn(-32768, 32767)

      stepIndex = (stepIndex + INDEX_TABLE[code]).coerceIn(0, STEP_TABLE.lastIndex)

      if (i % 2 == 0) {
        lowNibble = code and 0x0F
      } else {
        out[outByteIdx++] = (lowNibble or ((code and 0x0F) shl 4)).toByte()
      }
    }
    if (count % 2 == 1 && outByteIdx < out.size) {
      out[outByteIdx] = lowNibble.toByte()
    }
    return out
  }

  fun decode(encoded: ByteArray): ShortArray {
    if (encoded.size < 4) return ShortArray(0)
    val low = encoded[0].toInt() and 0xFF
    val high = encoded[1].toInt() and 0xFF
    var predictor = (low or (high shl 8)).toShort().toInt()
    var stepIndex = (encoded[2].toInt() and 0xFF).coerceIn(0, STEP_TABLE.lastIndex)
    val hasOddTail = (encoded[3].toInt() and 0x01) == 1

    val payloadLen = encoded.size - 4
    if (payloadLen <= 0) return ShortArray(0)
    val sampleCount = payloadLen * 2 - if (hasOddTail) 1 else 0
    if (sampleCount <= 0) return ShortArray(0)
    val out = ShortArray(sampleCount)

    var sampleIdx = 0
    for (bIdx in 4 until encoded.size) {
      val byteVal = encoded[bIdx].toInt() and 0xFF
      for (shift in 0..1) {
        if (sampleIdx >= sampleCount) break
        val code = if (shift == 0) (byteVal and 0x0F) else ((byteVal shr 4) and 0x0F)
        val step = STEP_TABLE[stepIndex]
        var vpDiff = step shr 3
        if ((code and 4) != 0) vpDiff += step
        if ((code and 2) != 0) vpDiff += step shr 1
        if ((code and 1) != 0) vpDiff += step shr 2

        if ((code and 8) != 0) {
          predictor -= vpDiff
        } else {
          predictor += vpDiff
        }
        predictor = predictor.coerceIn(-32768, 32767)
        stepIndex = (stepIndex + INDEX_TABLE[code]).coerceIn(0, STEP_TABLE.lastIndex)
        out[sampleIdx++] = predictor.toShort()
      }
    }
    return out
  }

  fun normalizedRms(pcm: ShortArray, sampleCount: Int = pcm.size): Float {
    val count = sampleCount.coerceAtMost(pcm.size)
    if (count <= 0) return 0f
    var sumSq = 0.0
    for (i in 0 until count) {
      val v = pcm[i].toDouble() / 32768.0
      sumSq += v * v
    }
    return sqrt(sumSq / count).toFloat().coerceIn(0f, 1f)
  }
}
