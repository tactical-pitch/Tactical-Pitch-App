package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.ui.theme.Navy700
import com.example.ui.theme.Navy900
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SkyBluePrimary
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun VirtualThumbstick(
  enabled: Boolean,
  onVectorChanged: (vx: Double, vy: Double, active: Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val maxRadiusPx = with(density) { 42.dp.toPx() }
  val latestEnabled by rememberUpdatedState(enabled)
  val latestOnVectorChanged by rememberUpdatedState(onVectorChanged)

  var knobOffsetX by remember { mutableFloatStateOf(0f) }
  var knobOffsetY by remember { mutableFloatStateOf(0f) }

  fun resetKnob() {
    knobOffsetX = 0f
    knobOffsetY = 0f
    latestOnVectorChanged(0.0, 0.0, false)
  }

  Box(
    modifier =
      modifier
        .size(132.dp)
        .testTag("virtual_thumbstick")
        .pointerInput(Unit) {
          detectDragGestures(
            onDragStart = {
              if (!latestEnabled) {
                resetKnob()
              }
            },
            onDrag = { change, dragAmount ->
              if (!latestEnabled || maxRadiusPx <= 0f) {
                resetKnob()
                return@detectDragGestures
              }
              change.consume()
              val rawX = knobOffsetX + dragAmount.x
              val rawY = knobOffsetY + dragAmount.y
              val dist = hypot(rawX, rawY)
              val clamped = min(dist, maxRadiusPx)
              val angle = atan2(rawY, rawX)
              knobOffsetX = cos(angle) * clamped
              knobOffsetY = sin(angle) * clamped
              latestOnVectorChanged(
                (knobOffsetX / maxRadiusPx).toDouble(),
                (knobOffsetY / maxRadiusPx).toDouble(),
                true,
              )
            },
            onDragEnd = { resetKnob() },
            onDragCancel = { resetKnob() },
          )
        },
    contentAlignment = Alignment.Center,
  ) {
    // Outer Base Ring
    Box(
      modifier =
        Modifier.size(116.dp)
          .clip(CircleShape)
          .background(Navy900.copy(alpha = 0.55f))
          .border(2.dp, PureWhite.copy(alpha = 0.7f), CircleShape),
      contentAlignment = Alignment.Center,
    ) {
      // Draggable Knob (48.dp minimum touch target)
      Box(
        modifier =
          Modifier.offset { IntOffset(knobOffsetX.roundToInt(), knobOffsetY.roundToInt()) }
            .size(48.dp)
            .clip(CircleShape)
            .background(
              if (enabled) SkyBluePrimary.copy(alpha = 0.92f)
              else Navy700.copy(alpha = 0.65f)
            )
            .border(2.dp, PureWhite, CircleShape)
      )
    }
  }
}
