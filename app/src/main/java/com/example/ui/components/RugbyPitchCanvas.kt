package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.example.model.FormationPresets
import com.example.model.PitchMode
import com.example.model.RoomPlayer
import com.example.model.TacticalArrow
import com.example.ui.theme.ActiveTeammateGold
import com.example.ui.theme.AwayJerseyRed
import com.example.ui.theme.HomeJerseyGreen
import com.example.ui.theme.Navy950
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SelfHighlightCyan
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TurfDark
import com.example.ui.theme.TurfDarkStripe
import com.example.ui.theme.TurfLightStripe
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private sealed interface DragTarget {
  data object Ball : DragTarget

  data class Player(val jerseyId: String) : DragTarget
}

@Composable
fun RugbyPitchCanvas(
  players: Map<String, RoomPlayer>,
  ballX: Double,
  ballY: Double,
  ballCarrierJerseyId: String = "",
  myJerseyId: String,
  isCoach: Boolean,
  mode: PitchMode,
  ballTapMode: Boolean,
  arrows: List<TacticalArrow> = emptyList(),
  arrowDrawMode: Boolean = false,
  arrowAnchorJerseyId: String? = null,
  localOverride: Triple<String, Double, Double>?,
  onBallMoved: (Double, Double) -> Unit,
  onPassBallToPlayer: (String) -> Unit = {},
  onBlockedBallTap: (String) -> Unit = {},
  onCoachDragPlayer: (String, Double, Double) -> Unit,
  onCoachArrowTap: (Double, Double, String?) -> Unit = { _, _, _ -> },
  onCreateCustomArrow: (Double, Double, Double, Double, String?) -> Unit = { _, _, _, _, _ -> },
  modifier: Modifier = Modifier,
) {
  val textMeasurer = rememberTextMeasurer()

  val latestPlayers by rememberUpdatedState(players)
  val latestBallX by rememberUpdatedState(ballX)
  val latestBallY by rememberUpdatedState(ballY)
  val latestBallCarrierId by rememberUpdatedState(ballCarrierJerseyId)
  val latestMyJerseyId by rememberUpdatedState(myJerseyId)
  val latestIsCoach by rememberUpdatedState(isCoach)
  val latestMode by rememberUpdatedState(mode)
  val latestBallTapMode by rememberUpdatedState(ballTapMode)
  val latestArrows by rememberUpdatedState(arrows)
  val latestArrowDrawMode by rememberUpdatedState(arrowDrawMode)
  val latestArrowAnchorId by rememberUpdatedState(arrowAnchorJerseyId)
  val latestLocalOverride by rememberUpdatedState(localOverride)
  val latestOnBallMoved by rememberUpdatedState(onBallMoved)
  val latestOnPassBallToPlayer by rememberUpdatedState(onPassBallToPlayer)
  val latestOnBlockedBallTap by rememberUpdatedState(onBlockedBallTap)
  val latestOnCoachDrag by rememberUpdatedState(onCoachDragPlayer)
  val latestOnCoachArrowTap by rememberUpdatedState(onCoachArrowTap)
  val latestOnCreateCustomArrow by rememberUpdatedState(onCreateCustomArrow)

  // Interpolated render state for smooth 60fps rendering
  val renderPositions = remember { mutableStateMapOf<String, Pair<Double, Double>>() }
  var renderBall by remember { mutableStateOf(ballX to ballY) }
  var frameTrigger by remember { mutableLongStateOf(0L) }

  var pitchRect by remember { mutableStateOf(Rect(0f, 0f, 100f, 60f)) }
  var activeDrag by remember { mutableStateOf<DragTarget?>(null) }
  var localCoachDragPos by remember { mutableStateOf<Pair<Double, Double>?>(null) }
  var lastDragSendMs by remember { mutableLongStateOf(0L) }
  var arrowDragStart by remember { mutableStateOf<Pair<Double, Double>?>(null) }
  var arrowDragCurrent by remember { mutableStateOf<Pair<Double, Double>?>(null) }
  var arrowDragStartJersey by remember { mutableStateOf<String?>(null) }

  // Framerate-independent smoothing loop for local running, remote sync, and ball flight
  LaunchedEffect(Unit) {
    var lastNanos = withFrameNanos { it }
    while (true) {
      withFrameNanos { nowNanos ->
        val dt = ((nowNanos - lastNanos) / 1_000_000_000.0).coerceIn(0.001, 0.05)
        lastNanos = nowNanos
        val localSmooth = 1.0 - exp(-28.0 * dt)
        val remoteSmooth = 1.0 - exp(-11.0 * dt)
        val ballPassSmooth = 1.0 - exp(-16.0 * dt)

        val currentPlayers = latestPlayers
        val ov = latestLocalOverride
        val dragging = activeDrag
        val dragPos = localCoachDragPos

        for ((id, p) in currentPlayers) {
          val isCoachDragging = dragging is DragTarget.Player && dragging.jerseyId == id && dragPos != null
          val isLocalOv = ov != null && ov.first == id
          val targetX: Double
          val targetY: Double
          if (isCoachDragging && dragPos != null) {
            targetX = dragPos.first
            targetY = dragPos.second
          } else if (isLocalOv && ov != null) {
            targetX = ov.second
            targetY = ov.third
          } else {
            targetX = p.x
            targetY = p.y
          }

          val prev = renderPositions[id]
          if (prev == null) {
            renderPositions[id] = targetX to targetY
          } else {
            val dist = hypot(targetX - prev.first, targetY - prev.second)
            if (isCoachDragging || dist > 0.38) {
              renderPositions[id] = targetX to targetY
            } else {
              val alpha = if (isLocalOv) localSmooth else remoteSmooth
              renderPositions[id] =
                (prev.first + (targetX - prev.first) * alpha) to
                  (prev.second + (targetY - prev.second) * alpha)
            }
          }
        }

        val carrierId = latestBallCarrierId
        val carrierPos =
          if (latestMode != PitchMode.REPLAY && carrierId.isNotBlank()) {
            renderPositions[carrierId]
          } else {
            null
          }
        if (dragging is DragTarget.Ball && dragPos != null) {
          renderBall = dragPos
        } else if (carrierPos != null) {
          val targetBall =
            FormationPresets.carriedBallOffset(carrierId, carrierPos.first, carrierPos.second)
          val passDist = hypot(targetBall.first - renderBall.first, targetBall.second - renderBall.second)
          renderBall =
            if (passDist <= 0.028) {
              targetBall
            } else {
              (renderBall.first + (targetBall.first - renderBall.first) * ballPassSmooth) to
                (renderBall.second + (targetBall.second - renderBall.second) * ballPassSmooth)
            }
        } else {
          val targetBx = latestBallX
          val targetBy = latestBallY
          val ballDist = hypot(targetBx - renderBall.first, targetBy - renderBall.second)
          renderBall =
            if (ballDist > 0.45) {
              targetBx to targetBy
            } else {
              (renderBall.first + (targetBx - renderBall.first) * ballPassSmooth) to
                (renderBall.second + (targetBy - renderBall.second) * ballPassSmooth)
            }
        }

        frameTrigger++
      }
    }
  }

  fun offsetToPitch(pos: Offset): Pair<Double, Double> {
    val rect = pitchRect
    val nx = FormationPresets.clampX(((pos.x - rect.left) / rect.width).toDouble())
    val ny = FormationPresets.clampY(((pos.y - rect.top) / rect.height).toDouble())
    return nx to ny
  }

  fun findTappedPlayer(pos: Offset): String? {
    val rect = pitchRect
    val radiusPx = maxOf(18f, min(rect.width, rect.height) * 0.042f) * 1.85f
    var bestId: String? = null
    var bestDist = radiusPx
    for ((id, rp) in renderPositions) {
      val px = rect.left + rp.first.toFloat() * rect.width
      val py = rect.top + rp.second.toFloat() * rect.height
      val d = hypot(pos.x - px, pos.y - py)
      if (d <= bestDist) {
        bestDist = d
        bestId = id
      }
    }
    return bestId
  }

  Canvas(
    modifier =
      modifier
        .fillMaxSize()
        .pointerInput(Unit) {
          detectTapGestures { offset ->
            if (latestMode == PitchMode.REPLAY) return@detectTapGestures
            val tappedId = findTappedPlayer(offset)

            if (latestIsCoach && latestArrowDrawMode) {
              val (nx, ny) = offsetToPitch(offset)
              latestOnCoachArrowTap(nx, ny, tappedId)
              return@detectTapGestures
            }

            val isCarrier =
              latestMyJerseyId != FormationPresets.OBSERVER_JERSEY &&
                latestMyJerseyId == latestBallCarrierId

            if (isCarrier && latestMode == PitchMode.LIVE) {
              if (tappedId != null && tappedId != latestMyJerseyId) {
                latestOnPassBallToPlayer(tappedId)
                return@detectTapGestures
              }
              if (latestBallTapMode) {
                val (nx, ny) = offsetToPitch(offset)
                latestOnBallMoved(nx, ny)
              }
              return@detectTapGestures
            }

            if (!latestBallTapMode) return@detectTapGestures

            val canMoveLooseOrCoach =
              latestIsCoach ||
                (latestMode == PitchMode.LIVE &&
                  latestMyJerseyId != FormationPresets.OBSERVER_JERSEY &&
                  latestBallCarrierId.isBlank())

            if (canMoveLooseOrCoach) {
              if (tappedId != null) {
                latestOnPassBallToPlayer(tappedId)
              } else {
                val (nx, ny) = offsetToPitch(offset)
                latestOnBallMoved(nx, ny)
              }
            } else if (latestBallCarrierId.isNotBlank()) {
              latestOnBlockedBallTap(latestBallCarrierId)
            }
          }
        }
        .pointerInput(Unit) {
          detectDragGestures(
            onDragStart = { startOffset ->
              if (latestMode == PitchMode.REPLAY || !latestIsCoach) return@detectDragGestures

              if (latestArrowDrawMode) {
                val startCoords = offsetToPitch(startOffset)
                arrowDragStart = startCoords
                arrowDragCurrent = startCoords
                arrowDragStartJersey = findTappedPlayer(startOffset)
                return@detectDragGestures
              }

              if (latestBallTapMode) return@detectDragGestures
              val rect = pitchRect
              val radiusPx = maxOf(18f, min(rect.width, rect.height) * 0.042f)

              val bx = rect.left + renderBall.first.toFloat() * rect.width
              val by = rect.top + renderBall.second.toFloat() * rect.height
              if (hypot(startOffset.x - bx, startOffset.y - by) <= radiusPx * 1.55f) {
                activeDrag = DragTarget.Ball
                localCoachDragPos = offsetToPitch(startOffset)
                return@detectDragGestures
              }

              for ((id, pos) in renderPositions) {
                val px = rect.left + pos.first.toFloat() * rect.width
                val py = rect.top + pos.second.toFloat() * rect.height
                if (hypot(startOffset.x - px, startOffset.y - py) <= radiusPx * 1.45f) {
                  activeDrag = DragTarget.Player(id)
                  localCoachDragPos = offsetToPitch(startOffset)
                  return@detectDragGestures
                }
              }
            },
            onDrag = { change, _ ->
              if (arrowDragStart != null) {
                change.consume()
                arrowDragCurrent = offsetToPitch(change.position)
                return@detectDragGestures
              }
              val target = activeDrag ?: return@detectDragGestures
              change.consume()
              val coords = offsetToPitch(change.position)
              localCoachDragPos = coords
              val now = System.currentTimeMillis()
              if (now - lastDragSendMs >= 45L) {
                lastDragSendMs = now
                when (target) {
                  DragTarget.Ball -> latestOnBallMoved(coords.first, coords.second)
                  is DragTarget.Player -> latestOnCoachDrag(target.jerseyId, coords.first, coords.second)
                }
              }
            },
            onDragEnd = {
              val dragStart = arrowDragStart
              val dragEnd = arrowDragCurrent
              if (dragStart != null && dragEnd != null) {
                latestOnCreateCustomArrow(
                  dragStart.first,
                  dragStart.second,
                  dragEnd.first,
                  dragEnd.second,
                  arrowDragStartJersey,
                )
              }
              arrowDragStart = null
              arrowDragCurrent = null
              arrowDragStartJersey = null

              val target = activeDrag
              val coords = localCoachDragPos
              if (target != null && coords != null) {
                when (target) {
                  DragTarget.Ball -> {
                    val dropOffset =
                      Offset(
                        pitchRect.left + coords.first.toFloat() * pitchRect.width,
                        pitchRect.top + coords.second.toFloat() * pitchRect.height,
                      )
                    val dropPlayer = findTappedPlayer(dropOffset)
                    if (dropPlayer != null) {
                      latestOnPassBallToPlayer(dropPlayer)
                    } else {
                      latestOnBallMoved(coords.first, coords.second)
                    }
                  }
                  is DragTarget.Player -> latestOnCoachDrag(target.jerseyId, coords.first, coords.second)
                }
              }
              activeDrag = null
              localCoachDragPos = null
            },
            onDragCancel = {
              arrowDragStart = null
              arrowDragCurrent = null
              arrowDragStartJersey = null
              activeDrag = null
              localCoachDragPos = null
            },
          )
        }
  ) {
    // Consume frameTrigger so Compose redraws smoothly each animation frame
    if (frameTrigger == Long.MIN_VALUE) return@Canvas

    // Surround apron
    drawRect(color = TurfDark, size = size)

    // Aspect-ratio-preserving 1:1.65 vertical (Top-to-Bottom) rugby field box
    val aspect = 1f / 1.65f
    var pw = size.width
    var ph = pw / aspect
    if (ph > size.height) {
      ph = size.height
      pw = ph * aspect
    }
    val ox = (size.width - pw) / 2f
    val oy = (size.height - ph) / 2f
    pitchRect = Rect(ox, oy, ox + pw, oy + ph)

    // Mowed turf horizontal stripes (Top to Bottom)
    drawRect(color = TurfLightStripe, topLeft = Offset(ox, oy), size = Size(pw, ph))
    val stripeH = ph / 10f
    for (i in 0 until 10 step 2) {
      drawRect(
        color = TurfDarkStripe,
        topLeft = Offset(ox, oy + i * stripeH),
        size = Size(pw, stripeH),
      )
    }

    val lineColor = Color.White.copy(alpha = 0.85f)
    val lineStroke = (min(pw, ph) * 0.0045f).coerceIn(1.5f, 3.5f)
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 12f), 0f)

    // Outer perimeter (Touchlines on Left/Right, Dead-ball lines on Top/Bottom)
    val leftX = ox + pw * 0.05f
    val rightX = ox + pw * 0.95f
    drawRect(
      color = lineColor,
      topLeft = Offset(leftX, oy + ph * 0.03f),
      size = Size(pw * 0.90f, ph * 0.94f),
      style = Stroke(width = lineStroke),
    )

    // Solid horizontal lines: Try lines (0.10, 0.90), 22m lines (0.276, 0.724), Halfway (0.50)
    listOf(0.10f, 0.276f, 0.50f, 0.724f, 0.90f).forEach { ly ->
      drawLine(
        color = lineColor,
        start = Offset(leftX, oy + ly * ph),
        end = Offset(rightX, oy + ly * ph),
        strokeWidth = lineStroke,
      )
    }

    // Dashed 5m & 10m horizontal lines
    listOf(0.14f, 0.42f, 0.58f, 0.86f).forEach { ly ->
      drawLine(
        color = lineColor,
        start = Offset(leftX, oy + ly * ph),
        end = Offset(rightX, oy + ly * ph),
        strokeWidth = lineStroke,
        pathEffect = dashEffect,
      )
    }

    // Vertical 5m & 15m tramlines running from Top try line to Bottom try line
    listOf(0.12f, 0.26f, 0.74f, 0.88f).forEach { lx ->
      drawLine(
        color = lineColor,
        start = Offset(ox + lx * pw, oy + ph * 0.10f),
        end = Offset(ox + lx * pw, oy + ph * 0.90f),
        strokeWidth = lineStroke,
        pathEffect = dashEffect,
      )
    }

    // Goalposts on Top & Bottom try lines
    val postRadius = (min(pw, ph) * 0.007f).coerceIn(2.5f, 5f)
    listOf(0.10f, 0.90f).forEach { gy ->
      drawCircle(color = PureWhite, radius = postRadius, center = Offset(ox + 0.45f * pw, oy + gy * ph))
      drawCircle(color = PureWhite, radius = postRadius, center = Offset(ox + 0.55f * pw, oy + gy * ph))
    }

    val radius = maxOf(14f, min(pw, ph) * 0.033f)
    val numSp = (radius * 0.52f).coerceIn(8f, 16f).roundToInt().sp
    val nameSp = (radius * 0.36f).coerceIn(7f, 12f).roundToInt().sp

    // Coach-drawn tactical running arrows (underneath jersey circles for clean readability)
    val arrowStrokePx = (min(pw, ph) * 0.011f).coerceIn(4f, 8f)
    for (arrow in latestArrows) {
      val sx = ox + arrow.startX.toFloat() * pw
      val sy = oy + arrow.startY.toFloat() * ph
      val ex = ox + arrow.endX.toFloat() * pw
      val ey = oy + arrow.endY.toFloat() * ph
      val arrowColor =
        when (arrow.team) {
          "away" -> ActiveTeammateGold
          "home" -> SkyBlueLight
          else -> SkyBluePrimary
        }
      drawTacticalArrow(
        start = Offset(sx, sy),
        end = Offset(ex, ey),
        color = arrowColor,
        strokePx = arrowStrokePx,
        dashed = false,
      )
    }

    // Live drag preview arrow when Coach drags on pitch
    val previewStart = arrowDragStart
    val previewEnd = arrowDragCurrent
    if (previewStart != null && previewEnd != null) {
      val sx = ox + previewStart.first.toFloat() * pw
      val sy = oy + previewStart.second.toFloat() * ph
      val ex = ox + previewEnd.first.toFloat() * pw
      val ey = oy + previewEnd.second.toFloat() * ph
      drawTacticalArrow(
        start = Offset(sx, sy),
        end = Offset(ex, ey),
        color = SkyBluePrimary,
        strokePx = arrowStrokePx,
        dashed = true,
      )
    }

    // Draw all 30 players
    for (id in FormationPresets.ALL_JERSEY_IDS) {
      val p = latestPlayers[id] ?: continue
      val pos = renderPositions[id] ?: (p.x to p.y)
      val px = ox + pos.first.toFloat() * pw
      val py = oy + pos.second.toFloat() * ph

      if (latestMode != PitchMode.REPLAY && id == latestArrowAnchorId) {
        drawCircle(
          color = SkyBluePrimary.copy(alpha = 0.45f),
          radius = radius * 1.48f,
          center = Offset(px, py),
        )
        drawCircle(
          color = SkyBluePrimary,
          radius = radius * 1.48f,
          center = Offset(px, py),
          style = Stroke(width = 3.5f),
        )
      }

      if (latestMode != PitchMode.REPLAY && id == latestBallCarrierId) {
        drawCircle(
          color = ActiveTeammateGold.copy(alpha = 0.35f),
          radius = radius * 1.38f,
          center = Offset(px, py),
        )
      }

      drawCircle(
        color = if (p.team == "home") HomeJerseyGreen else AwayJerseyRed,
        radius = radius,
        center = Offset(px, py),
      )

      val ringColor: Color
      val ringWidth: Float
      if (id == latestMyJerseyId) {
        ringColor = SelfHighlightCyan
        ringWidth = 4.5f
      } else if (p.isConnected) {
        ringColor = ActiveTeammateGold
        ringWidth = 3f
      } else {
        ringColor = Color.White.copy(alpha = 0.75f)
        ringWidth = 1.5f
      }
      drawCircle(
        color = ringColor,
        radius = radius,
        center = Offset(px, py),
        style = Stroke(width = ringWidth),
      )

      val numLayout =
        textMeasurer.measure(
          text = p.number.toString(),
          style = TextStyle(color = PureWhite, fontSize = numSp, fontWeight = FontWeight.Bold),
        )
      drawText(
        textLayoutResult = numLayout,
        topLeft = Offset(px - numLayout.size.width / 2f, py - numLayout.size.height / 2f),
      )

      if (p.ownerName.isNotBlank()) {
        val nameLayout =
          textMeasurer.measure(
            text = p.ownerName,
            style = TextStyle(color = PureWhite, fontSize = nameSp, fontWeight = FontWeight.SemiBold),
          )
        drawText(
          textLayoutResult = nameLayout,
          topLeft = Offset(px - nameLayout.size.width / 2f, py + radius + 3f),
        )
      }
    }

    // Rugby Ball (tilted white oval with dark navy border)
    val bx = ox + renderBall.first.toFloat() * pw
    val by = oy + renderBall.second.toFloat() * ph
    val ballW = radius * 1.44f
    val ballH = radius * 0.90f
    rotate(degrees = -23f, pivot = Offset(bx, by)) {
      drawOval(
        color = PureWhite,
        topLeft = Offset(bx - ballW / 2f, by - ballH / 2f),
        size = Size(ballW, ballH),
      )
      drawOval(
        color = Navy950,
        topLeft = Offset(bx - ballW / 2f, by - ballH / 2f),
        size = Size(ballW, ballH),
        style = Stroke(width = 2.5f),
      )
    }
  }
}

private fun DrawScope.drawTacticalArrow(
  start: Offset,
  end: Offset,
  color: Color,
  strokePx: Float,
  dashed: Boolean,
) {
  val dx = end.x - start.x
  val dy = end.y - start.y
  val length = hypot(dx, dy)
  if (length < 8f) return

  val angle = atan2(dy, dx)
  val headLength = (strokePx * 3.1f).coerceIn(14f, 28f)
  val headHalfAngle = 0.50f // ~29 degrees

  // Stop shaft cleanly just before tip so arrowhead has a razor-sharp point
  val shaftEnd =
    Offset(
      end.x - (headLength * 0.65f) * cos(angle),
      end.y - (headLength * 0.65f) * sin(angle),
    )

  val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(16f, 10f), 0f) else null

  // Dark Navy contrast casing behind shaft
  drawLine(
    color = Navy950.copy(alpha = 0.78f),
    start = start,
    end = shaftEnd,
    strokeWidth = strokePx + 3.5f,
    cap = StrokeCap.Round,
    pathEffect = dash,
  )

  // Main bright vector shaft
  drawLine(
    color = color,
    start = start,
    end = shaftEnd,
    strokeWidth = strokePx,
    cap = StrokeCap.Round,
    pathEffect = dash,
  )

  val wing1 =
    Offset(
      end.x - headLength * cos(angle - headHalfAngle),
      end.y - headLength * sin(angle - headHalfAngle),
    )
  val wing2 =
    Offset(
      end.x - headLength * cos(angle + headHalfAngle),
      end.y - headLength * sin(angle + headHalfAngle),
    )

  val headPath =
    Path().apply {
      moveTo(end.x, end.y)
      lineTo(wing1.x, wing1.y)
      lineTo(wing2.x, wing2.y)
      close()
    }

  drawPath(path = headPath, color = color, style = Fill)
  drawPath(path = headPath, color = Navy950, style = Stroke(width = 2.2f))
}
