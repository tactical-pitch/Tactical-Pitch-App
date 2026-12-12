package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

enum class PitchMode(val label: String) {
  LIVE("LIVE"),
  PAUSED("PAUSED"),
  REPLAY("REPLAY");

  companion object {
    fun fromRaw(raw: String?): PitchMode =
      entries.firstOrNull { it.name == raw } ?: LIVE
  }
}

enum class FormationType(val displayName: String) {
  KICKOFF("Kickoff / Open"),
  CENTER_SCRUM("Center Scrum"),
  LEFT_SCRUM("Left Scrum"),
  RIGHT_SCRUM("Right Scrum"),
  LEFT_LINEOUT("Left Lineout"),
  RIGHT_LINEOUT("Right Lineout");

  val isLineout: Boolean
    get() = this == LEFT_LINEOUT || this == RIGHT_LINEOUT

  companion object {
    fun fromRaw(raw: String?): FormationType =
      when (raw) {
        "SCRUM" -> CENTER_SCRUM
        "LINEOUT" -> LEFT_LINEOUT
        else -> entries.firstOrNull { it.name == raw } ?: KICKOFF
      }
  }
}

enum class LineoutSize(
  val count: Int,
  val shortLabel: String,
  val displayName: String,
  val involvedNumbers: List<Int>,
) {
  THREE_MAN(3, "3-Man", "3-Man (4, 5, 7)", listOf(4, 5, 7)),
  FOUR_MAN(4, "4-Man", "4-Man (1, 4, 5, 3)", listOf(1, 4, 5, 3)),
  FIVE_MAN(5, "5-Man", "5-Man (1, 4, 5, 7, 3)", listOf(1, 4, 5, 7, 3)),
  SIX_MAN(6, "6-Man", "6-Man (1, 4, 5, 6, 7, 3)", listOf(1, 4, 5, 6, 7, 3)),
  SEVEN_MAN(7, "7-Man", "7-Man (1, 4, 5, 6, 8, 7, 3)", listOf(1, 4, 5, 6, 8, 7, 3));

  companion object {
    fun fromRaw(raw: String?): LineoutSize =
      entries.firstOrNull { it.name == raw } ?: SEVEN_MAN
  }
}

enum class FieldZone(val displayName: String, val markY: Double) {
  OWN_22("Own 22m", 0.276),
  OWN_10("Own 10m", 0.42),
  HALFWAY("Halfway", 0.50),
  OPP_10("Opp 10m", 0.58),
  OPP_22("Opp 22m", 0.724);

  companion object {
    fun fromRaw(raw: String?): FieldZone =
      entries.firstOrNull { it.name == raw } ?: HALFWAY
  }
}

enum class UserRole {
  PLAYER,
  COACH,
}

enum class SessionTeamMode(val displayName: String, val shortLabel: String) {
  TWO_TEAMS("2 Teams (Light Blue vs Red)", "2 Teams"),
  ONE_TEAM("1 Team Only (Light Blue)", "1 Team");

  companion object {
    fun fromRaw(raw: String?): SessionTeamMode =
      entries.firstOrNull { it.name == raw } ?: TWO_TEAMS
  }
}

enum class ConnectionBackend {
  FIREBASE_CLOUD,
  CUSTOM_WEBSOCKET,
}

enum class ConnectionStatus {
  ONLINE,
  RECONNECTING,
  OFFLINE,
}

sealed interface UiState<out T> {
  data object Loading : UiState<Nothing>

  data class Success<T>(val data: T) : UiState<T>

  data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class TacticalArrow(
  val id: String = "",
  val startX: Double = 0.5,
  val startY: Double = 0.5,
  val endX: Double = 0.5,
  val endY: Double = 0.5,
  val team: String = "home",
  val jerseyId: String = "",
)

@Keep
@IgnoreExtraProperties
data class TacticalStroke(
  val id: String = "",
  val pointsX: List<Double> = emptyList(),
  val pointsY: List<Double> = emptyList(),
  val colorKey: String = "yellow",
)

@Keep
@IgnoreExtraProperties
data class TacticalRoom(
  @DocumentId val id: String = "",
  val pin: String = "",
  val createdByUid: String = "",
  val coachUids: List<String> = emptyList(),
  val memberUids: List<String> = emptyList(),
  val coachPasscode: String = DEFAULT_COACH_PASSCODE,
  val mode: String = PitchMode.LIVE.name,
  val formation: String = FormationType.KICKOFF.name,
  val fieldZone: String = FieldZone.HALFWAY.name,
  val lineoutSize: String = LineoutSize.SEVEN_MAN.name,
  val teamMode: String = SessionTeamMode.TWO_TEAMS.name,
  val playersPerTeam: Long = 15L,
  val muteAll: Boolean = false,
  val recording: Boolean = false,
  val ballX: Double = 0.5,
  val ballY: Double = 0.5,
  val ballCarrierJerseyId: String = "",
  val arrows: List<TacticalArrow> = emptyList(),
  val freehandStrokes: List<TacticalStroke> = emptyList(),
  val replayCount: Long = 0L,
  val replayIndex: Long = 0L,
  val replayPlaying: Boolean = false,
  val notice: String = "",
  val createdAt: Timestamp? = null,
  val updatedAt: Timestamp? = null,
) {
  companion object {
    const val DEFAULT_COACH_PASSCODE = "BOKKE2027"
  }
}

@Keep
@IgnoreExtraProperties
data class RoomPlayer(
  @DocumentId val id: String = "",
  val jerseyId: String = "",
  val team: String = "home",
  val number: Long = 1L,
  val x: Double = 0.5,
  val y: Double = 0.5,
  val ownerUid: String = "",
  val ownerName: String = "",
  val memberUids: List<String> = emptyList(),
  val coachUids: List<String> = emptyList(),
  val updatedAt: Timestamp? = null,
) {
  val isConnected: Boolean
    get() = ownerUid.isNotBlank()
}

@Keep
@IgnoreExtraProperties
data class ReplaySyncFrame(
  @DocumentId val id: String = "",
  val roomId: String = "",
  val memberUids: List<String> = emptyList(),
  val coachUids: List<String> = emptyList(),
  val frameIndex: Long = 0L,
  val totalFrames: Long = 0L,
  val playing: Boolean = false,
  val ballX: Double = 0.5,
  val ballY: Double = 0.5,
  val xs: List<Double> = emptyList(),
  val ys: List<Double> = emptyList(),
  val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class VoiceStream(
  @DocumentId val id: String = "",
  val speakerUid: String = "",
  val speakerName: String = "",
  val jerseyId: String = FormationPresets.OBSERVER_JERSEY,
  val speaking: Boolean = false,
  val seq: Long = 0L,
  val sampleRate: Long = 8000L,
  val audioB64: String = "",
  val memberUids: List<String> = emptyList(),
  val updatedAt: Timestamp? = null,
)

data class ReplayFrame(
  val xs: List<Double>,
  val ys: List<Double>,
  val ballX: Double,
  val ballY: Double,
)

data class FormationSnapshot(
  val players: Map<String, Pair<Double, Double>>,
  val ballX: Double,
  val ballY: Double,
)

object FormationPresets {
  const val OBSERVER_JERSEY = "NONE"
  const val MAX_REPLAY_FRAMES = 5400

  // Pitch canvas aspect is 1 : 1.65 (height = 1.65 * width).
  // Clampable field length is 0.92 (0.04..0.96), so 0.92 / 15.0 = 0.06133 units/sec runs the full field in 15s.
  const val PITCH_ASPECT_HEIGHT_OVER_WIDTH = 1.65
  const val FIELD_LENGTH_SPAN = 0.92
  const val TARGET_FULL_FIELD_SECONDS = 15.0
  const val PLAYER_SPEED_Y = FIELD_LENGTH_SPAN / TARGET_FULL_FIELD_SECONDS
  const val PLAYER_SPEED_X = PLAYER_SPEED_Y * PITCH_ASPECT_HEIGHT_OVER_WIDTH

  private const val PIN_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

  const val MIN_PLAYERS_PER_TEAM = 1
  const val MAX_PLAYERS_PER_TEAM = 15
  const val MAX_FREEHAND_STROKES = 25
  const val MAX_POINTS_PER_STROKE = 60

  val ALL_JERSEY_IDS: List<String> = buildList {
    for (i in 1..15) add("H$i")
    for (i in 1..15) add("A$i")
  }

  fun sanitizePlayersPerTeam(count: Int): Int =
    count.coerceIn(MIN_PLAYERS_PER_TEAM, MAX_PLAYERS_PER_TEAM)

  fun isJerseyActive(
    jerseyId: String,
    teamMode: SessionTeamMode,
    playersPerTeam: Int,
  ): Boolean {
    if (jerseyId !in ALL_JERSEY_IDS) return false
    if (teamMode == SessionTeamMode.ONE_TEAM && jerseyId.startsWith("A")) return false
    val num = jerseyId.drop(1).toIntOrNull() ?: return false
    return num in 1..sanitizePlayersPerTeam(playersPerTeam)
  }

  fun activeJerseyIds(
    teamMode: SessionTeamMode,
    playersPerTeam: Int,
  ): List<String> =
    ALL_JERSEY_IDS.filter { isJerseyActive(it, teamMode, playersPerTeam) }

  fun teamLabelForJersey(jerseyId: String): String =
    if (jerseyId.startsWith("H")) "Light Blue" else "Red"

  fun generatePrivatePin(length: Int = 6): String =
    buildString(length) {
      repeat(length) {
        append(PIN_CHARS.random())
      }
    }

  fun sanitizePin(raw: String): String =
    raw.trim().uppercase().replace(Regex("[^A-Z0-9]"), "").take(8)

  fun sanitizeName(raw: String): String =
    raw.trim().replace("<", "").replace(">", "").take(14)

  fun formatTacticalSetupSummary(
    formation: FormationType,
    zone: FieldZone,
    lineoutSize: LineoutSize,
    teamMode: SessionTeamMode = SessionTeamMode.TWO_TEAMS,
    playersPerTeam: Int = MAX_PLAYERS_PER_TEAM,
  ): String {
    val setupPart =
      if (formation.isLineout) {
        "${formation.displayName} (${lineoutSize.shortLabel}) • ${zone.displayName}"
      } else {
        "${formation.displayName} • ${zone.displayName}"
      }
    val safeCount = sanitizePlayersPerTeam(playersPerTeam)
    val squadPart =
      when {
        teamMode == SessionTeamMode.ONE_TEAM -> "1 Team ($safeCount)"
        safeCount < MAX_PLAYERS_PER_TEAM -> "${safeCount}v${safeCount}"
        else -> ""
      }
    return if (squadPart.isNotEmpty()) "$setupPart • $squadPart" else setupPart
  }

  fun clampX(x: Double): Double =
    if (x.isNaN() || x.isInfinite()) 0.5 else x.coerceIn(0.04, 0.96)

  fun clampY(y: Double): Double =
    if (y.isNaN() || y.isInfinite()) 0.5 else y.coerceIn(0.04, 0.96)

  fun carriedBallOffset(carrierJerseyId: String, x: Double, y: Double): Pair<Double, Double> {
    val dx = 0.017
    val dy = if (carrierJerseyId.startsWith("H")) 0.014 else -0.014
    return clampX(x + dx) to clampY(y + dy)
  }

  fun findNearestPlayer(
    players: Map<String, RoomPlayer>,
    nx: Double,
    ny: Double,
  ): RoomPlayer? {
    var best: RoomPlayer? = null
    var bestDist = Double.MAX_VALUE
    for (p in players.values) {
      val dx = (p.x - nx)
      val dy = (p.y - ny) * PITCH_ASPECT_HEIGHT_OVER_WIDTH
      val dist = dx * dx + dy * dy
      if (dist < bestDist) {
        bestDist = dist
        best = p
      }
    }
    return best
  }

  fun sanitizeArrow(arrow: TacticalArrow): TacticalArrow {
    val validTeam = if (arrow.team in setOf("home", "away", "coach")) arrow.team else "coach"
    val validJersey = if (arrow.jerseyId in ALL_JERSEY_IDS) arrow.jerseyId else ""
    return TacticalArrow(
      id = arrow.id.ifBlank { "A${System.currentTimeMillis()}" }.take(40),
      startX = clampX(arrow.startX),
      startY = clampY(arrow.startY),
      endX = clampX(arrow.endX),
      endY = clampY(arrow.endY),
      team = validTeam,
      jerseyId = validJersey,
    )
  }

  fun sanitizeStroke(stroke: TacticalStroke): TacticalStroke? {
    val pairCount = minOf(stroke.pointsX.size, stroke.pointsY.size, MAX_POINTS_PER_STROKE)
    if (pairCount < 2) return null
    val validColor =
      if (stroke.colorKey in setOf("yellow", "light_blue", "red", "white")) stroke.colorKey
      else "yellow"
    return TacticalStroke(
      id = stroke.id.ifBlank { "S${System.currentTimeMillis()}" }.take(40),
      pointsX = stroke.pointsX.take(pairCount).map { clampX(it) },
      pointsY = stroke.pointsY.take(pairCount).map { clampY(it) },
      colorKey = validColor,
    )
  }

  private fun placeAtZone(
    markY: Double,
    dy: Double,
    packThreshold: Double,
    maxBaseDepth: Double,
  ): Double {
    val raw = markY + dy
    return if (dy < 0) {
      if (-dy <= packThreshold) {
        clampY(raw)
      } else {
        val minBound = 0.07
        val avail = (markY - packThreshold - minBound).coerceAtLeast(0.04)
        val baseTail = (maxBaseDepth - packThreshold).coerceAtLeast(0.05)
        val scale = (avail / baseTail).coerceAtMost(1.0)
        clampY(markY - packThreshold + (dy + packThreshold) * scale)
      }
    } else {
      if (dy <= packThreshold) {
        clampY(raw)
      } else {
        val maxBound = 0.93
        val avail = (maxBound - (markY + packThreshold)).coerceAtLeast(0.04)
        val baseTail = (maxBaseDepth - packThreshold).coerceAtLeast(0.05)
        val scale = (avail / baseTail).coerceAtMost(1.0)
        clampY(markY + packThreshold + (dy - packThreshold) * scale)
      }
    }
  }

  private fun mirrorHorizontally(
    homeOffsets: Map<Int, Pair<Double, Double>>,
    swapWings: Boolean = false,
  ): Map<Int, Pair<Double, Double>> {
    val away = mutableMapOf<Int, Pair<Double, Double>>()
    for (i in 1..15) {
      val (dx, y) = homeOffsets.getValue(i)
      away[i] = -dx to (1.0 - y)
    }
    if (swapWings) {
      val w11 = away.getValue(11)
      val w14 = away.getValue(14)
      away[11] = w14
      away[14] = w11
    }
    return away
  }

  fun create(
    type: FormationType,
    zone: FieldZone = FieldZone.HALFWAY,
    lineoutSize: LineoutSize = LineoutSize.SEVEN_MAN,
  ): FormationSnapshot {
    val markY = zone.markY
    // Maps hold (lengthDy from markY, widthX across 0..1 touchline-to-touchline)
    val homeOffsets: Map<Int, Pair<Double, Double>>
    val awayOffsets: Map<Int, Pair<Double, Double>>
    val ballXWidth: Double
    val packThreshold: Double
    val maxBaseDepth: Double

    when (type) {
      FormationType.KICKOFF -> {
        packThreshold = 0.07
        maxBaseDepth = 0.32
        homeOffsets = mapOf(
          1 to (-0.06 to 0.14),
          2 to (-0.06 to 0.24),
          3 to (-0.06 to 0.34),
          4 to (-0.06 to 0.44),
          5 to (-0.06 to 0.56),
          6 to (-0.06 to 0.66),
          7 to (-0.06 to 0.76),
          8 to (-0.06 to 0.86),
          9 to (-0.12 to 0.50),
          10 to (-0.17 to 0.42),
          11 to (-0.24 to 0.14),
          12 to (-0.20 to 0.56),
          13 to (-0.22 to 0.68),
          14 to (-0.24 to 0.86),
          15 to (-0.32 to 0.50),
        )
        awayOffsets = mirrorHorizontally(homeOffsets)
        ballXWidth = 0.50
      }

      FormationType.CENTER_SCRUM -> {
        packThreshold = 0.085
        maxBaseDepth = 0.30
        homeOffsets = mapOf(
          1 to (-0.02 to 0.45),
          2 to (-0.02 to 0.50),
          3 to (-0.02 to 0.55),
          4 to (-0.045 to 0.475),
          5 to (-0.045 to 0.525),
          6 to (-0.045 to 0.42),
          7 to (-0.045 to 0.58),
          8 to (-0.07 to 0.50),
          9 to (-0.08 to 0.56),
          10 to (-0.13 to 0.63),
          11 to (-0.18 to 0.16),
          12 to (-0.16 to 0.71),
          13 to (-0.19 to 0.79),
          14 to (-0.22 to 0.88),
          15 to (-0.30 to 0.50),
        )
        awayOffsets = mirrorHorizontally(homeOffsets)
        ballXWidth = 0.50
      }

      FormationType.LEFT_SCRUM -> {
        // Left 15m channel on Top-to-Bottom pitch
        packThreshold = 0.085
        maxBaseDepth = 0.30
        homeOffsets = mapOf(
          1 to (-0.02 to 0.22),
          2 to (-0.02 to 0.26),
          3 to (-0.02 to 0.30),
          4 to (-0.045 to 0.24),
          5 to (-0.045 to 0.28),
          6 to (-0.045 to 0.19),
          7 to (-0.045 to 0.33),
          8 to (-0.07 to 0.26),
          9 to (-0.08 to 0.32),
          11 to (-0.12 to 0.10), // Blindside left wing on left touchline
          10 to (-0.13 to 0.44),
          12 to (-0.16 to 0.57),
          13 to (-0.19 to 0.70),
          14 to (-0.22 to 0.86), // Openside right wing
          15 to (-0.30 to 0.54),
        )
        awayOffsets = mapOf(
          3 to (0.02 to 0.22),
          2 to (0.02 to 0.26),
          1 to (0.02 to 0.30),
          5 to (0.045 to 0.24),
          4 to (0.045 to 0.28),
          7 to (0.045 to 0.19),
          6 to (0.045 to 0.33),
          8 to (0.07 to 0.26),
          9 to (0.08 to 0.32),
          14 to (0.12 to 0.10), // Away blindside wing on left touchline
          10 to (0.13 to 0.44),
          12 to (0.16 to 0.57),
          13 to (0.19 to 0.70),
          11 to (0.22 to 0.86), // Away openside wing
          15 to (0.30 to 0.54),
        )
        ballXWidth = 0.26
      }

      FormationType.RIGHT_SCRUM -> {
        // Right 15m channel on Top-to-Bottom pitch
        packThreshold = 0.085
        maxBaseDepth = 0.30
        val leftBase = create(FormationType.LEFT_SCRUM, FieldZone.HALFWAY)
        val homeMap = mutableMapOf<Int, Pair<Double, Double>>()
        val awayMap = mutableMapOf<Int, Pair<Double, Double>>()
        for (i in 1..15) {
          val (hx, hy) = leftBase.players.getValue("H$i")
          val (ax, ay) = leftBase.players.getValue("A$i")
          homeMap[i] = (hy - 0.50) to (1.0 - hx)
          awayMap[i] = (ay - 0.50) to (1.0 - ax)
        }
        val hw11 = homeMap.getValue(11)
        homeMap[11] = homeMap.getValue(14)
        homeMap[14] = hw11
        val aw11 = awayMap.getValue(11)
        awayMap[11] = awayMap.getValue(14)
        awayMap[14] = aw11

        homeOffsets = homeMap
        awayOffsets = awayMap
        ballXWidth = 0.74
      }

      FormationType.LEFT_LINEOUT -> {
        // Left touchline throw-in
        packThreshold = 0.06
        maxBaseDepth = 0.30
        val allLineoutForwards = listOf(1, 3, 4, 5, 6, 7, 8)
        val involved = lineoutSize.involvedNumbers
        val extraForwards = allLineoutForwards.filter { it !in involved }
        val homeMap = mutableMapOf<Int, Pair<Double, Double>>()
        val awayMap = mutableMapOf<Int, Pair<Double, Double>>()

        // Hooker throwing in at left touchline
        homeMap[2] = 0.00 to 0.055
        awayMap[2] = 0.03 to 0.11

        // Involved forwards aligned between 5m and 15m in user-defined pod order
        involved.forEachIndexed { idx, num ->
          val lineX = 0.14 + idx * 0.04
          homeMap[num] = -0.02 to lineX
          awayMap[num] = 0.02 to lineX
        }

        // Scrum-half receiver positioned near midpoint of active lineout
        val midX = 0.14 + ((involved.size - 1).coerceAtLeast(0) * 0.04) / 2.0
        val receiverX = (midX + 0.03).coerceAtLeast(0.18)
        homeMap[9] = -0.055 to receiverX
        awayMap[9] = 0.055 to receiverX

        // Remaining non-lineout forwards stand >= 10m back in midfield/openside pods
        val extraPodSlots = listOf(
          -0.10 to 0.34,
          -0.105 to 0.41,
          -0.10 to 0.57,
          -0.11 to 0.73,
        )
        extraForwards.forEachIndexed { idx, num ->
          val (dy, podX) = extraPodSlots[idx]
          homeMap[num] = dy to podX
          awayMap[num] = (-dy) to podX
        }

        // Backline across midfield and openside/blindside wings
        homeMap[10] = -0.125 to 0.50
        homeMap[12] = -0.155 to 0.61
        homeMap[13] = -0.185 to 0.72
        homeMap[14] = -0.215 to 0.86
        homeMap[11] = -0.22 to 0.16
        homeMap[15] = -0.30 to 0.52

        awayMap[10] = 0.125 to 0.50
        awayMap[12] = 0.155 to 0.61
        awayMap[13] = 0.185 to 0.72
        awayMap[11] = 0.215 to 0.86
        awayMap[14] = 0.22 to 0.16
        awayMap[15] = 0.30 to 0.52

        homeOffsets = homeMap
        awayOffsets = awayMap
        ballXWidth = 0.075
      }

      FormationType.RIGHT_LINEOUT -> {
        // Right touchline throw-in
        packThreshold = 0.06
        maxBaseDepth = 0.30
        val leftBase = create(FormationType.LEFT_LINEOUT, FieldZone.HALFWAY, lineoutSize)
        val homeMap = mutableMapOf<Int, Pair<Double, Double>>()
        val awayMap = mutableMapOf<Int, Pair<Double, Double>>()
        for (i in 1..15) {
          val (hx, hy) = leftBase.players.getValue("H$i")
          val (ax, ay) = leftBase.players.getValue("A$i")
          homeMap[i] = (hy - 0.50) to (1.0 - hx)
          awayMap[i] = (ay - 0.50) to (1.0 - ax)
        }
        val hw11 = homeMap.getValue(11)
        homeMap[11] = homeMap.getValue(14)
        homeMap[14] = hw11
        val aw11 = awayMap.getValue(11)
        awayMap[11] = awayMap.getValue(14)
        awayMap[14] = aw11

        homeOffsets = homeMap
        awayOffsets = awayMap
        ballXWidth = 0.925
      }
    }

    val players = mutableMapOf<String, Pair<Double, Double>>()
    for (i in 1..15) {
      val (hDy, hWidthX) = homeOffsets.getValue(i)
      val (aDy, aWidthX) = awayOffsets.getValue(i)
      players["H$i"] = clampX(hWidthX) to placeAtZone(markY, hDy, packThreshold, maxBaseDepth)
      players["A$i"] = clampX(aWidthX) to placeAtZone(markY, aDy, packThreshold, maxBaseDepth)
    }
    return FormationSnapshot(
      players = players,
      ballX = clampX(ballXWidth),
      ballY = clampY(markY),
    )
  }
}
