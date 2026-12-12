package com.example

import com.example.audio.ImaAdpcmCodec
import com.example.model.FieldZone
import com.example.model.FormationPresets
import com.example.model.FormationType
import com.example.model.LineoutSize
import com.example.model.RoomPlayer
import com.example.model.SessionTeamMode
import com.example.model.TacticalArrow
import com.example.model.TacticalStroke
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
  @Test
  fun allSetupsAndFieldZones_stayWithinBoundsAndMatchTopToBottomMarks() {
    for (setup in FormationType.entries) {
      for (zone in FieldZone.entries) {
        val snapshot = FormationPresets.create(setup, zone)
        assertEquals(30, snapshot.players.size)
        assertEquals(zone.markY, snapshot.ballY, 0.0001)
        assertTrue(snapshot.ballX in 0.04..0.96)

        for ((id, pos) in snapshot.players) {
          assertTrue("$id X out of bounds for $setup @ $zone: ${pos.first}", pos.first in 0.04..0.96)
          assertTrue("$id Y out of bounds for $setup @ $zone: ${pos.second}", pos.second in 0.04..0.96)
          if (id.startsWith("H")) {
            assertTrue("Home $id should be at/above mark $zone for $setup", pos.second <= zone.markY + 0.001)
          } else {
            assertTrue("Away $id should be at/below mark $zone for $setup", pos.second >= zone.markY - 0.001)
          }
        }
      }
    }
  }

  @Test
  fun leftAndRightScrumsAndLineouts_haveCorrectLeftRightTouchlineOrientation() {
    val leftScrum = FormationPresets.create(FormationType.LEFT_SCRUM, FieldZone.OWN_22)
    val rightScrum = FormationPresets.create(FormationType.RIGHT_SCRUM, FieldZone.OPP_22)
    assertTrue(leftScrum.ballX < 0.35)
    assertTrue(rightScrum.ballX > 0.65)
    assertTrue(leftScrum.players.getValue("H11").first < leftScrum.players.getValue("H14").first)
    assertTrue(rightScrum.players.getValue("H14").first > rightScrum.players.getValue("H11").first)

    val leftLineout = FormationPresets.create(FormationType.LEFT_LINEOUT, FieldZone.OWN_10)
    val rightLineout = FormationPresets.create(FormationType.RIGHT_LINEOUT, FieldZone.OPP_10)
    assertTrue(leftLineout.ballX < 0.12)
    assertTrue(rightLineout.ballX > 0.88)
    assertTrue(leftLineout.players.getValue("H2").first < 0.10)
    assertTrue(rightLineout.players.getValue("H2").first > 0.90)
  }

  @Test
  fun lineoutSetupSizes_placeExactInvolvedPlayersAcrossChannelAndMoveOthersBack() {
    val expectedLineups =
      mapOf(
        LineoutSize.THREE_MAN to listOf(4, 5, 7),
        LineoutSize.FOUR_MAN to listOf(1, 4, 5, 3),
        LineoutSize.FIVE_MAN to listOf(1, 4, 5, 7, 3),
        LineoutSize.SIX_MAN to listOf(1, 4, 5, 6, 7, 3),
        LineoutSize.SEVEN_MAN to listOf(1, 4, 5, 6, 8, 7, 3),
      )

    for ((size, involved) in expectedLineups) {
      assertEquals(involved, size.involvedNumbers)
      for (zone in FieldZone.entries) {
        val left = FormationPresets.create(FormationType.LEFT_LINEOUT, zone, size)
        val right = FormationPresets.create(FormationType.RIGHT_LINEOUT, zone, size)
        assertEquals(30, left.players.size)
        assertEquals(30, right.players.size)

        // Involved forwards stand ordered from touchline inward across X
        for (i in 0 until involved.lastIndex) {
          val frontXLeft = left.players.getValue("H${involved[i]}").first
          val nextXLeft = left.players.getValue("H${involved[i + 1]}").first
          assertTrue("Left $size order broken", frontXLeft < nextXLeft)

          val frontXRight = right.players.getValue("H${involved[i]}").first
          val nextXRight = right.players.getValue("H${involved[i + 1]}").first
          assertTrue("Right $size order broken", frontXRight > nextXRight)
        }

        // Non-involved forwards stand behind lineout 10m line (above lineout in Y for Home)
        val lineY = left.players.getValue("H${involved.first()}").second
        val nonInvolved = listOf(1, 3, 4, 5, 6, 7, 8).filter { it !in involved }
        for (num in nonInvolved) {
          assertTrue(
            "Extra forward H$num should be back in midfield for $size @ $zone",
            left.players.getValue("H$num").second < lineY - 0.03,
          )
        }
      }
    }
  }

  @Test
  fun formatTacticalSetupSummary_formatsLineoutAndNonLineoutSetups() {
    assertEquals(
      "Left Lineout (3-Man) • Own 22m",
      FormationPresets.formatTacticalSetupSummary(
        FormationType.LEFT_LINEOUT,
        FieldZone.OWN_22,
        LineoutSize.THREE_MAN,
      ),
    )
    assertEquals(
      "Center Scrum • Halfway",
      FormationPresets.formatTacticalSetupSummary(
        FormationType.CENTER_SCRUM,
        FieldZone.HALFWAY,
        LineoutSize.FIVE_MAN,
      ),
    )
  }

  @Test
  fun carriedBallOffset_placesBallBesideCarrierTopToBottomAndStaysWithinBounds() {
    val homePos = FormationPresets.carriedBallOffset("H10", 0.50, 0.50)
    assertTrue(homePos.first > 0.50)
    assertTrue(homePos.second > 0.50)

    val awayPos = FormationPresets.carriedBallOffset("A10", 0.50, 0.50)
    assertTrue(awayPos.first > 0.50)
    assertTrue(awayPos.second < 0.50)

    val cornerPos = FormationPresets.carriedBallOffset("H14", 0.96, 0.96)
    assertTrue(cornerPos.first in 0.04..0.96)
    assertTrue(cornerPos.second in 0.04..0.96)
  }

  @Test
  fun playerSpeed_runsLengthOfFieldIn15Seconds_andPrivatePinIsValid() {
    val fullFieldTimeSeconds = FormationPresets.FIELD_LENGTH_SPAN / FormationPresets.PLAYER_SPEED_Y
    assertEquals(15.0, fullFieldTimeSeconds, 0.0001)
    assertEquals(
      FormationPresets.PLAYER_SPEED_Y * FormationPresets.PITCH_ASPECT_HEIGHT_OVER_WIDTH,
      FormationPresets.PLAYER_SPEED_X,
      0.0001,
    )

    val pin = FormationPresets.generatePrivatePin()
    assertEquals(6, pin.length)
    assertEquals(pin, FormationPresets.sanitizePin(pin))
  }

  @Test
  fun imaAdpcmCodec_roundTripsVoiceWaveAndMeasuresRms() {
    val freqHz = 440.0
    val samples = ShortArray(1920) { i ->
      (sin(2.0 * Math.PI * freqHz * i / ImaAdpcmCodec.SAMPLE_RATE) * 12000.0).toInt().toShort()
    }
    val encoded = ImaAdpcmCodec.encode(samples)
    assertTrue("ADPCM output should compress ~4x", encoded.size < samples.size)
    val decoded = ImaAdpcmCodec.decode(encoded)
    assertEquals(samples.size, decoded.size)

    var totalErr = 0L
    for (i in samples.indices) {
      totalErr += abs(samples[i] - decoded[i])
    }
    val avgErr = totalErr.toDouble() / samples.size
    assertTrue("Decoded voice wave error too high: $avgErr", avgErr < 1500.0)

    val oddSamples = ShortArray(15) { ((it - 7) * 800).toShort() }
    val oddDecoded = ImaAdpcmCodec.decode(ImaAdpcmCodec.encode(oddSamples))
    assertEquals(oddSamples.size, oddDecoded.size)

    assertEquals(0f, ImaAdpcmCodec.normalizedRms(ShortArray(64)), 0.0001f)
    assertTrue(ImaAdpcmCodec.normalizedRms(samples) > 0.2f)
  }

  @Test
  fun tacticalArrows_findNearestPlayerAndSanitizeCoords() {
    val players = mapOf(
      "H9" to RoomPlayer(jerseyId = "H9", team = "home", number = 9, x = 0.45, y = 0.48),
      "H10" to RoomPlayer(jerseyId = "H10", team = "home", number = 10, x = 0.62, y = 0.40),
      "A12" to RoomPlayer(jerseyId = "A12", team = "away", number = 12, x = 0.55, y = 0.72),
    )
    val nearest = FormationPresets.findNearestPlayer(players, 0.63, 0.39)
    assertEquals("H10", nearest?.jerseyId)

    val dirty = TacticalArrow(
      id = "",
      startX = -0.5,
      startY = 1.4,
      endX = 0.8,
      endY = 0.2,
      team = "invalid_team",
      jerseyId = "BAD_ID",
    )
    val clean = FormationPresets.sanitizeArrow(dirty)
    assertEquals(0.04, clean.startX, 0.0001)
    assertEquals(0.96, clean.startY, 0.0001)
    assertEquals("coach", clean.team)
    assertEquals("", clean.jerseyId)
  }

  @Test
  fun sessionSquadConfig_filtersActiveJerseysAndFormatsSummaryAndTeamLabels() {
    assertEquals("Light Blue", FormationPresets.teamLabelForJersey("H10"))
    assertEquals("Red", FormationPresets.teamLabelForJersey("A10"))

    assertEquals(1, FormationPresets.sanitizePlayersPerTeam(-3))
    assertEquals(15, FormationPresets.sanitizePlayersPerTeam(22))
    assertEquals(7, FormationPresets.sanitizePlayersPerTeam(7))

    val sevenAside = FormationPresets.activeJerseyIds(SessionTeamMode.TWO_TEAMS, 7)
    assertEquals(14, sevenAside.size)
    assertTrue(FormationPresets.isJerseyActive("H7", SessionTeamMode.TWO_TEAMS, 7))
    assertTrue(FormationPresets.isJerseyActive("A7", SessionTeamMode.TWO_TEAMS, 7))
    assertFalse(FormationPresets.isJerseyActive("H8", SessionTeamMode.TWO_TEAMS, 7))
    assertFalse(FormationPresets.isJerseyActive("A15", SessionTeamMode.TWO_TEAMS, 7))

    val oneTeamTen = FormationPresets.activeJerseyIds(SessionTeamMode.ONE_TEAM, 10)
    assertEquals(10, oneTeamTen.size)
    assertTrue(oneTeamTen.all { it.startsWith("H") })
    assertFalse(FormationPresets.isJerseyActive("A1", SessionTeamMode.ONE_TEAM, 10))
    assertFalse(FormationPresets.isJerseyActive("H11", SessionTeamMode.ONE_TEAM, 10))

    assertEquals(
      "Kickoff / Open • Halfway • 7v7",
      FormationPresets.formatTacticalSetupSummary(
        FormationType.KICKOFF,
        FieldZone.HALFWAY,
        LineoutSize.SEVEN_MAN,
        SessionTeamMode.TWO_TEAMS,
        7,
      ),
    )
    assertEquals(
      "Left Lineout (5-Man) • Opp 22m • 1 Team (10)",
      FormationPresets.formatTacticalSetupSummary(
        FormationType.LEFT_LINEOUT,
        FieldZone.OPP_22,
        LineoutSize.FIVE_MAN,
        SessionTeamMode.ONE_TEAM,
        10,
      ),
    )
  }

  @Test
  fun stabilityGuards_handleNaNCoordsAndTruncatedAudioSafely() {
    assertEquals(0.5, FormationPresets.clampX(Double.NaN), 0.0001)
    assertEquals(0.5, FormationPresets.clampY(Double.POSITIVE_INFINITY), 0.0001)
    assertEquals(0.5, FormationPresets.clampX(Double.NEGATIVE_INFINITY), 0.0001)

    assertEquals(0, ImaAdpcmCodec.decode(ByteArray(0)).size)
    assertEquals(0, ImaAdpcmCodec.decode(ByteArray(4)).size)
    assertEquals(0f, ImaAdpcmCodec.normalizedRms(ShortArray(4), -1), 0.0001f)
  }

  @Test
  fun freehandStrokes_sanitizePointsColorAndMinimumLength() {
    val singlePoint =
      TacticalStroke(
        id = "S1",
        pointsX = listOf(0.5),
        pointsY = listOf(0.5),
        colorKey = "yellow",
      )
    assertNull(FormationPresets.sanitizeStroke(singlePoint))

    val dirty =
      TacticalStroke(
        id = "",
        pointsX = List(80) { i -> if (i == 0) Double.NaN else -0.2 + i * 0.02 },
        pointsY = List(80) { i -> if (i == 1) Double.POSITIVE_INFINITY else 1.2 - i * 0.02 },
        colorKey = "neon_green",
      )
    val clean = FormationPresets.sanitizeStroke(dirty)
    assertTrue(clean != null)
    clean!!
    assertEquals("yellow", clean.colorKey)
    assertEquals(FormationPresets.MAX_POINTS_PER_STROKE, clean.pointsX.size)
    assertEquals(FormationPresets.MAX_POINTS_PER_STROKE, clean.pointsY.size)
    assertEquals(0.5, clean.pointsX[0], 0.0001)
    assertEquals(0.5, clean.pointsY[1], 0.0001)
    assertTrue(clean.pointsX.all { it in 0.04..0.96 })
    assertTrue(clean.pointsY.all { it in 0.04..0.96 })
  }
}
