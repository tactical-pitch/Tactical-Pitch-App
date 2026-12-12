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
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.example.model.FormationPresets
import com.example.model.PitchMode
import com.example.model.RoomPlayer
import com.example.model.SessionTeamMode
import com.example.model.TacticalArrow
import com.example.model.TacticalStroke
import com.example.ui.theme.ActiveTeammateGold
import com.example.ui.theme.AwayJerseyRed
import com.example.ui.theme.ErrorCoral
import com.example.ui.theme.HomeJerseyLightBlue
import com.example.ui.theme.Navy950
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SelfHighlightRing
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TurfDark
import com.example.ui.theme.TurfDarkStripe
import com.example.ui.theme.TurfLightStripe
import kotlin.math.abs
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
  teamMode: SessionTeamMode = SessionTeamMode.TWO_TEAMS,
  playersPerTeam: Int = FormationPresets.MAX_PLAYERS_PER_TEAM,
  arrows: List<TacticalArrow> = emptyList(),
  arrowDrawMode: Boolean = false,
  arrowAnchorJerseyId: String? = null,
  freehandStrokes: List<TacticalStroke> = emptyList(),
  freehandDrawMode: Boolean = false,
  localOverride: Triple<String, Double, Double>?,
  onBallMoved: (Double, Double) -> Unit,
  onPassBallToPlayer: (String) -> Unit = {},
  onBlockedBallTap: (String) -> Unit = {},
  onCoachDragPlayer: (String, Double, Double) -> Unit,
  onCoachArrowTap: (Double, Double, String?) -> Unit = { _, _, _ -> },
  onCreateCustomArrow: (Double, Double, Double, Double, String?) -> Unit = { _, _, _, _, _ -> },
  onCreateFreehandStroke: (List<Pair<Double, Double>>) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val textMeasurer = rememberTextMeasurer(cacheSize = 64)
  val fieldDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 12f), 0f) }
  val previewDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(16f, 10f), 0f) }
  val numberLayoutCache = remember { mutableMapOf<String, TextLayoutResult>() }
  val nameLayoutCache = remember { mutableMapOf<String, TextLayoutResult>() }
  val arrowHeadPath = remember { Path() }
  val freehandPath = remember { Path() }
  var cachedNumSpValue by remember { mutableStateOf(-1) }
  var cachedNameSpValue by remember { mutableStateOf(-1) }

  val latestPlayers by rememberUpdatedState(players)
  val latestBallX by rememberUpdatedState(ballX)
  val latestBallY by rememberUpdatedState(ballY)
  val latestBallCarrierId by rememberUpdatedState(ballCarrierJerseyId)
  val latestMyJerseyId by rememberUpdatedState(myJerseyId)
  val latestIsCoach by rememberUpdatedState(isCoach)
  val latestMode by rememberUpdatedState(mode)
  val latestBallTapMode by rememberUpdatedState(ballTapMode)
  val latestTeamMode by rememberUpdatedState(teamMode)
  val latestPlayersPerTeam by rememberUpdatedState(playersPerTeam)
  val latestArrows by rememberUpdatedState(arrows)
  val latestArrowDrawMode by rememberUpdatedState(arrowDrawMode)
  val latestArrowAnchorId by rememberUpdatedState(arrowAnchorJerseyId)
  val latestFreehandStrokes by rememberUpdatedState(freehandStrokes)
  val latestFreehandDrawMode by rememberUpdatedState(freehandDrawMode)
  val latestLocalOverride by rememberUpdatedState(localOverride)
  val latestOnBallMoved by rememberUpdatedState(onBallMoved)
  val latestOnPassBallToPlayer by rememberUpdatedState(onPassBallToPlayer)
  val latestOnBlockedBallTap by rememberUpdatedState(onBlockedBallTap)
  val latestOnCoachDrag by rememberUpdatedState(onCoachDragPlayer)
  val latestOnCoachArrowTap by rememberUpdatedState(onCoachArrowTap)
  val latestOnCreateCustomArrow by rememberUpdatedState(onCreateCustomArrow)
  val latestOnCreateFreehandStroke by rememberUpdatedState(onCreateFreehandStroke)

  // Interpolated render state for smooth rendering (only triggers redraws when positions actually change)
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
  var liveFreehandPoints by remember { mutableStateOf<List<Pair<Double, Double>>>(emptyList()) }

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
        val currentTeamMode = latestTeamMode
        val currentPlayersPerTeam = latestPlayersPerTeam
        val ov = latestLocalOverride
        val dragging = activeDrag
        val dragPos = localCoachDragPos
        var didChange = frameTrigger == 0L

        for (id in FormationPresets.ALL_JERSEY_IDS) {
          if (!FormationPresets.isJerseyActive(id, currentTeamMode, currentPlayersPerTeam)) {
            if (renderPositions.remove(id) != null) didChange = true
            continue
          }
          val p = currentPlayers[id] ?: continue
          val isCoachDragging = dragging is DragTarget.Player && dragging.jerseyId == id && dragPos != null
          val isLocalOv = ov != null && ov.first == id
          val targetX: Double
          val targetY: Double
          if (dragging is DragTarget.Player && dragging.jerseyId == id && dragPos != null) {
            targetX = dragPos.first
            targetY = dragPos.second
          } else if (ov != null && ov.first == id) {
            targetX = ov.second
            targetY = ov.third
          } else {
            targetX = p.x
            targetY = p.y
          }

          val prev = renderPositions[id]
          if (prev == null) {
            renderPositions[id] = targetX to targetY
            didChange = true
          } else {
            val dist = hypot(targetX - prev.first, targetY - prev.second)
            val nextX: Double
            val nextY: Double
            if (isCoachDragging || dist > 0.38 || dist <= 0.00025) {
              nextX = targetX
              nextY = targetY
            } else {
              val alpha = if (isLocalOv) localSmooth else remoteSmooth
              nextX = prev.first + (targetX - prev.first) * alpha
              nextY = prev.second + (targetY - prev.second) * alpha
            }
            if (abs(nextX - prev.first) > 0.00002 || abs(nextY - prev.second) > 0.00002) {
              renderPositions[id] = nextX to nextY
              didChange = true
            }
          }
        }

        val carrierId = latestBallCarrierId
        val carrierPos =
          if (
            latestMode != PitchMode.REPLAY &&
              carrierId.isNotBlank() &&
              FormationPresets.isJerseyActive(carrierId, currentTeamMode, currentPlayersPerTeam)
          ) {
            renderPositions[carrierId]
          } else {
            null
          }
        val nextBall: Pair<Double, Double> =
          if (dragging is DragTarget.Ball && dragPos != null) {
            dragPos
          } else if (carrierPos != null) {
            val targetBall =
              FormationPresets.carriedBallOffset(carrierId, carrierPos.first, carrierPos.second)
            val passDist = hypot(targetBall.first - renderBall.first, targetBall.second - renderBall.second)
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
            if (ballDist > 0.45 || ballDist <= 0.00025) {
              targetBx to targetBy
            } else {
              (renderBall.first + (targetBx - renderBall.first) * ballPassSmooth) to
                (renderBall.second + (targetBy - renderBall.second) * ballPassSmooth)
            }
          }

        if (abs(nextBall.first - renderBall.first) > 0.00002 || abs(nextBall.second - renderBall.second) > 0.00002) {
          renderBall = nextBall
          didChange = true
        }

        if (didChange) {
          frameTrigger++
        }
      }
    }
  }

  fun offsetToPitch(pos: Offset): Pair<Double, Double> {
    val rect = pitchRect
    if (rect.width <= 1f || rect.height <= 1f) return 0.5 to 0.5
    val nx = FormationPresets.clampX(((pos.x - rect.left) / rect.width).toDouble())
    val ny = FormationPresets.clampY(((pos.y - rect.top) / rect.height).toDouble())
    return nx to ny
  }

  fun findTappedPlayer(pos: Offset): String? {
    val rect = pitchRect
    if (rect.width <= 1f || rect.height <= 1f) return null
    val radiusPx = maxOf(18f, min(rect.width, rect.height) * 0.042f) * 1.85f
    var bestId: String? = null
    var bestDist = radiusPx
    for ((id, rp) in renderPositions) {
      if (!FormationPresets.isJerseyActive(id, latestTeamMode, latestPlayersPerTeam)) continue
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
        .onSizeChanged { canvasSize ->
          val w = canvasSize.width.toFloat()
          val h = canvasSize.height.toFloat()
          if (w > 1f && h > 1f) {
            val aspect = 1f / 1.65f
            var pw = w
            var ph = pw / aspect
            if (ph > h) {
              ph = h
              pw = ph * aspect
            }
            val ox = (w - pw) / 2f
            val oy = (h - ph) / 2f
            val newRect = Rect(ox, oy, ox + pw, oy + ph)
            if (newRect != pitchRect) {
              pitchRect = newRect
            }
          }
        }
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

              if (latestIsCoach && latestFreehandDrawMode) {
                liveFreehandPoints = listOf(offsetToPitch(startOffset))
                return@detectDragGestures
              }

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
                if (!FormationPresets.isJerseyActive(id, latestTeamMode, latestPlayersPerTeam)) continue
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
              if (liveFreehandPoints.isNotEmpty()) {
                change.consume()
                val pt = offsetToPitch(change.position)
                val last = liveFreehandPoints.last()
                if (hypot(pt.first - last.first, pt.second - last.second) >= 0.008 &&
                  liveFreehandPoints.size < 200
                ) {
                  liveFreehandPoints = liveFreehandPoints + pt
                }
                return@detectDragGestures
              }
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
              if (liveFreehandPoints.isNotEmpty()) {
                val captured = downsampleStrokePoints(liveFreehandPoints, FormationPresets.MAX_POINTS_PER_STROKE)
                liveFreehandPoints = emptyList()
                if (captured.size >= 2) {
                  latestOnCreateFreehandStroke(captured)
                }
                return@detectDragGestures
              }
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
              liveFreehandPoints = emptyList()
              arrowDragStart = null
              arrowDragCurrent = null
              arrowDragStartJersey = null
              activeDrag = null
              localCoachDragPos = null
            },
          )
        }
  ) {
    // Consume frameTrigger so Compose redraws when smoothed positions change
    if (frameTrigger == Long.MIN_VALUE) return@Canvas

    // Surround apron
    drawRect(color = TurfDark, size = size)
    if (size.width <= 1f || size.height <= 1f) return@Canvas

    // Aspect-ratio-preserving 1:1.65 vertical (Top-to-Bottom) rugby field box
    val aspect = 1f / 1.65f
    var pw = size.width
    var ph = pw / aspect
    if (ph > size.height) {
      ph = size.height
      pw = ph * aspect
    }
    if (pw <= 1f || ph <= 1f) return@Canvas
    val ox = (size.width - pw) / 2f
    val oy = (size.height - ph) / 2f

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
        pathEffect = fieldDashEffect,
      )
    }

    // Vertical 5m & 15m tramlines running from Top try line to Bottom try line
    listOf(0.12f, 0.26f, 0.74f, 0.88f).forEach { lx ->
      drawLine(
        color = lineColor,
        start = Offset(ox + lx * pw, oy + ph * 0.10f),
        end = Offset(ox + lx * pw, oy + ph * 0.90f),
        strokeWidth = lineStroke,
        pathEffect = fieldDashEffect,
      )
    }

    // Goalposts on Top & Bottom try lines
    val postRadius = (min(pw, ph) * 0.007f).coerceIn(2.5f, 5f)
    listOf(0.10f, 0.90f).forEach { gy ->
      drawCircle(color = PureWhite, radius = postRadius, center = Offset(ox + 0.45f * pw, oy + gy * ph))
      drawCircle(color = PureWhite, radius = postRadius, center = Offset(ox + 0.55f * pw, oy + gy * ph))
    }

    val radius = maxOf(14f, min(pw, ph) * 0.033f)
    val numSpInt = (radius * 0.52f).coerceIn(8f, 16f).roundToInt()
    if (cachedNumSpValue != numSpInt) {
      numberLayoutCache.clear()
      cachedNumSpValue = numSpInt
    }
    val numSp = numSpInt.sp
    val nameSpInt = (radius * 0.36f).coerceIn(7f, 12f).roundToInt()
    if (cachedNameSpValue != nameSpInt) {
      nameLayoutCache.clear()
      cachedNameSpValue = nameSpInt
    } else if (nameLayoutCache.size > 48) {
      nameLayoutCache.clear()
    }
    val nameSp = nameSpInt.sp

    // Coach-drawn tactical running arrows (underneath jersey circles for clean readability)
    val arrowStrokePx = (min(pw, ph) * 0.011f).coerceIn(4f, 8f)
    for (arrow in latestArrows) {
      val sx = ox + arrow.startX.toFloat() * pw
      val sy = oy + arrow.startY.toFloat() * ph
      val ex = ox + arrow.endX.toFloat() * pw
      val ey = oy + arrow.endY.toFloat() * ph
      val arrowColor =
        when (arrow.team) {
          "away" -> ErrorCoral
          "home" -> HomeJerseyLightBlue
          else -> SkyBluePrimary
        }
      drawTacticalArrow(
        start = Offset(sx, sy),
        end = Offset(ex, ey),
        color = arrowColor,
        strokePx = arrowStrokePx,
        dashEffect = null,
        headPath = arrowHeadPath,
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
        dashEffect = previewDashEffect,
        headPath = arrowHeadPath,
      )
    }

    // Coach freehand telestrator lines
    val freehandStrokePx = (min(pw, ph) * 0.010f).coerceIn(3.5f, 7.5f)
    for (stroke in latestFreehandStrokes) {
      val strokeColor =
        when (stroke.colorKey) {
          "light_blue" -> HomeJerseyLightBlue
          "red" -> ErrorCoral
          "white" -> PureWhite
          else -> ActiveTeammateGold
        }
      drawFreehandStroke(
        xs = stroke.pointsX,
        ys = stroke.pointsY,
        ox = ox,
        oy = oy,
        pw = pw,
        ph = ph,
        color = strokeColor,
        strokePx = freehandStrokePx,
        path = freehandPath,
      )
    }
    if (liveFreehandPoints.size >= 2) {
      drawFreehandStrokePairs(
        points = liveFreehandPoints,
        ox = ox,
        oy = oy,
        pw = pw,
        ph = ph,
        color = ActiveTeammateGold,
        strokePx = freehandStrokePx,
        path = freehandPath,
      )
    }

    val currentTeamMode = latestTeamMode
    val currentPlayersPerTeam = latestPlayersPerTeam

    // Draw active session players (1..playersPerTeam for Light Blue, optionally Red)
    for (id in FormationPresets.ALL_JERSEY_IDS) {
      if (!FormationPresets.isJerseyActive(id, currentTeamMode, currentPlayersPerTeam)) continue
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

      val isHome = p.team == "home"
      drawCircle(
        color = if (isHome) HomeJerseyLightBlue else AwayJerseyRed,
        radius = radius,
        center = Offset(px, py),
      )

      if (id == latestMyJerseyId) {
        // Dark contrast halo + crisp white ring so "You" stands out on Light Blue and Red jerseys
        drawCircle(
          color = Navy950,
          radius = radius + 2f,
          center = Offset(px, py),
          style = Stroke(width = 3.5f),
        )
        drawCircle(
          color = SelfHighlightRing,
          radius = radius,
          center = Offset(px, py),
          style = Stroke(width = 4.5f),
        )
      } else if (p.isConnected) {
        drawCircle(
          color = ActiveTeammateGold,
          radius = radius,
          center = Offset(px, py),
          style = Stroke(width = 3f),
        )
      } else {
        drawCircle(
          color = if (isHome) Navy950.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.78f),
          radius = radius,
          center = Offset(px, py),
          style = Stroke(width = 1.6f),
        )
      }

      val numColor = if (isHome) Navy950 else PureWhite
      val cacheKey = "${p.number}_${p.team}"
      val numLayout =
        numberLayoutCache.getOrPut(cacheKey) {
          textMeasurer.measure(
            text = p.number.toString(),
            style = TextStyle(color = numColor, fontSize = numSp, fontWeight = FontWeight.Bold),
          )
        }
      drawText(
        textLayoutResult = numLayout,
        topLeft = Offset(px - numLayout.size.width / 2f, py - numLayout.size.height / 2f),
      )

      if (p.ownerName.isNotBlank()) {
        val nameLayout =
          nameLayoutCache.getOrPut(p.ownerName) {
            textMeasurer.measure(
              text = p.ownerName,
              style = TextStyle(color = PureWhite, fontSize = nameSp, fontWeight = FontWeight.SemiBold),
            )
          }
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
  dashEffect: PathEffect?,
  headPath: Path,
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

  // Dark Navy contrast casing behind shaft
  drawLine(
    color = Navy950.copy(alpha = 0.78f),
    start = start,
    end = shaftEnd,
    strokeWidth = strokePx + 3.5f,
    cap = StrokeCap.Round,
    pathEffect = dashEffect,
  )

  // Main bright vector shaft
  drawLine(
    color = color,
    start = start,
    end = shaftEnd,
    strokeWidth = strokePx,
    cap = StrokeCap.Round,
    pathEffect = dashEffect,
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

  headPath.reset()
  headPath.moveTo(end.x, end.y)
  headPath.lineTo(wing1.x, wing1.y)
  headPath.lineTo(wing2.x, wing2.y)
  headPath.close()

  drawPath(path = headPath, color = color, style = Fill)
  drawPath(path = headPath, color = Navy950, style = Stroke(width = 2.2f))
}

private fun DrawScope.drawFreehandStroke(
  xs: List<Double>,
  ys: List<Double>,
  ox: Float,
  oy: Float,
  pw: Float,
  ph: Float,
  color: Color,
  strokePx: Float,
  path: Path,
) {
  val count = minOf(xs.size, ys.size)
  if (count < 2) return
  path.reset()
  var prevX = ox + xs[0].toFloat() * pw
  var prevY = oy + ys[0].toFloat() * ph
  path.moveTo(prevX, prevY)
  for (i in 1 until count) {
    val curX = ox + xs[i].toFloat() * pw
    val curY = oy + ys[i].toFloat() * ph
    if (i == count - 1) {
      path.lineTo(curX, curY)
    } else {
      val midX = (prevX + curX) / 2f
      val midY = (prevY + curY) / 2f
      path.quadraticTo(prevX, prevY, midX, midY)
    }
    prevX = curX
    prevY = curY
  }
  drawPath(
    path = path,
    color = Navy950.copy(alpha = 0.78f),
    style = Stroke(width = strokePx + 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
  )
  drawPath(
    path = path,
    color = color,
    style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
  )
}

private fun DrawScope.drawFreehandStrokePairs(
  points: List<Pair<Double, Double>>,
  ox: Float,
  oy: Float,
  pw: Float,
  ph: Float,
  color: Color,
  strokePx: Float,
  path: Path,
) {
  if (points.size < 2) return
  path.reset()
  var prevX = ox + points[0].first.toFloat() * pw
  var prevY = oy + points[0].second.toFloat() * ph
  path.moveTo(prevX, prevY)
  for (i in 1 until points.size) {
    val curX = ox + points[i].first.toFloat() * pw
    val curY = oy + points[i].second.toFloat() * ph
    if (i == points.lastIndex) {
      path.lineTo(curX, curY)
    } else {
      val midX = (prevX + curX) / 2f
      val midY = (prevY + curY) / 2f
      path.quadraticTo(prevX, prevY, midX, midY)
    }
    prevX = curX
    prevY = curY
  }
  drawPath(
    path = path,
    color = Navy950.copy(alpha = 0.78f),
    style = Stroke(width = strokePx + 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
  )
  drawPath(
    path = path,
    color = color,
    style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
  )
}

private fun downsampleStrokePoints(
  points: List<Pair<Double, Double>>,
  maxPoints: Int,
): List<Pair<Double, Double>> {
  if (points.size <= maxPoints) return points
  val result = ArrayList<Pair<Double, Double>>(maxPoints)
  val step = (points.size - 1).toDouble() / (maxPoints - 1).coerceAtLeast(1)
  for (i in 0 until maxPoints) {
    val idx = (i * step).roundToInt().coerceIn(0, points.lastIndex)
    result.add(points[idx])
  }
  return result
}
