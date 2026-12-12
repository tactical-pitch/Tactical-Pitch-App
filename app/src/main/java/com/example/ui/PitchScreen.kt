package com.example.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SportsRugby
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.cast.rememberTvCastController
import com.example.model.ConnectionStatus
import com.example.model.FieldZone
import com.example.model.FormationPresets
import com.example.model.FormationType
import com.example.model.LineoutSize
import com.example.model.PitchMode
import com.example.model.SessionTeamMode
import com.example.ui.components.CastToTvDialog
import com.example.ui.components.OldSchoolPauseOverlay
import com.example.ui.components.RugbyPitchCanvas
import com.example.ui.components.TvBroadcastPitchView
import com.example.ui.components.VirtualThumbstick
import com.example.ui.theme.ActiveTeammateGold
import com.example.ui.theme.AwayJerseyRed
import com.example.ui.theme.Navy600
import com.example.ui.theme.Navy700
import com.example.ui.theme.Navy800
import com.example.ui.theme.Navy900
import com.example.ui.theme.Navy950
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.TurfDark

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PitchScreen(
  state: PitchUiState,
  onSelectJersey: (String) -> Unit,
  onToggleBallTapMode: () -> Unit,
  onBallMoved: (Double, Double) -> Unit,
  onPassBallToPlayer: (String) -> Unit,
  onBlockedBallTap: (String) -> Unit,
  onCoachDragPlayer: (String, Double, Double) -> Unit,
  onJoystickChanged: (Double, Double, Boolean) -> Unit,
  onForceResetStick: () -> Unit,
  onTogglePause: () -> Unit,
  onToggleMuteAll: () -> Unit,
  onToggleRecord: () -> Unit,
  onToggleReplayMode: () -> Unit,
  onToggleReplayPlay: () -> Unit,
  onScrubReplay: (Int) -> Unit,
  onSetFormation: (FormationType, FieldZone, LineoutSize) -> Unit,
  onSetSessionSquadConfig: (SessionTeamMode, Int) -> Unit,
  onSetMicEnabled: (Boolean) -> Unit,
  onToggleSoundEnabled: () -> Unit,
  onMicPermissionDenied: (String) -> Unit,
  onToggleArrowDrawMode: () -> Unit,
  onCoachArrowFieldTap: (Double, Double, String?) -> Unit,
  onCreateCustomArrow: (Double, Double, Double, Double, String?) -> Unit,
  onToggleFreehandDrawMode: () -> Unit,
  onCreateFreehandStroke: (List<Pair<Double, Double>>) -> Unit,
  onUndoDrawing: () -> Unit,
  onClearDrawings: () -> Unit,
  onLeaveRoom: () -> Unit,
) {
  val tvCastController = rememberTvCastController(state)
  var showCastDialog by remember { mutableStateOf(false) }
  var tvMirrorMode by remember { mutableStateOf(false) }
  var showLeaveConfirmDialog by remember { mutableStateOf(false) }

  val latestMicEnabled by rememberUpdatedState(state.micEnabled)
  val latestOnSetMicEnabled by rememberUpdatedState(onSetMicEnabled)

  BackHandler {
    when {
      tvMirrorMode -> tvMirrorMode = false
      showCastDialog -> showCastDialog = false
      showLeaveConfirmDialog -> showLeaveConfirmDialog = false
      else -> showLeaveConfirmDialog = true
    }
  }

  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val deniedMessage = stringResource(R.string.mic_permission_denied)

  val micPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        onSetMicEnabled(true)
      } else {
        onMicPermissionDenied(deniedMessage)
      }
    }

  // Keep screen awake during active tactical walkthrough
  DisposableEffect(context) {
    val window = context.findActivity()?.window
    window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    onDispose {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }

  // Reset thumbstick automatically and pause active mic cleanly on backgrounding
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
        onForceResetStick()
      }
      if (event == Lifecycle.Event.ON_STOP && latestMicEnabled) {
        latestOnSetMicEnabled(false)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  var selectedFormation by remember(state.formation) { mutableStateOf(state.formation) }
  var selectedZone by remember(state.fieldZone) { mutableStateOf(state.fieldZone) }
  var selectedLineoutSize by remember(state.lineoutSize) { mutableStateOf(state.lineoutSize) }

  if (tvMirrorMode) {
    TvBroadcastPitchView(
      state = state,
      isExternalDisplay = false,
      onExitTvMode = { tvMirrorMode = false },
    )
    return
  }

  Column(
    modifier =
      Modifier.fillMaxSize()
        .background(Navy900)
        .statusBarsPadding()
        .displayCutoutPadding()
  ) {
    // Top HUD Control Panel (Navy, Sky Blue & White — wraps cleanly so all controls stay visible)
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(max = 190.dp)
          .verticalScroll(rememberScrollState())
          .background(Navy800)
          .border(width = 0.5.dp, color = Navy700)
          .padding(horizontal = 10.dp, vertical = 6.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        HudBadge(
          text = "PIN: ${state.roomPin}",
          textColor = SkyBluePrimary,
        )

        val modeColor =
          when (state.mode) {
            PitchMode.LIVE -> SkyBluePrimary
            PitchMode.PAUSED -> PureWhite
            PitchMode.REPLAY -> SkyBlueLight
          }
        HudBadge(
          text = state.mode.label,
          textColor = modeColor,
        )

        HudBadge(
          text = if (state.isCoach) "COACH" else "PLAYER",
          textColor = if (state.isCoach) SkyBlueLight else PureWhite,
        )

        if (state.muteAll) {
          HudBadge(
            text = stringResource(R.string.muted_by_coach_badge),
            textColor = AwayJerseyRed,
          )
        }

        JerseyDropdown(
          myJerseyId = state.myJerseyId,
          players = state.players,
          teamMode = state.teamMode,
          playersPerTeam = state.playersPerTeam,
          onSelectJersey = onSelectJersey,
        )

        val dotColor =
          when (state.connectionStatus) {
            ConnectionStatus.ONLINE -> SkyBluePrimary
            ConnectionStatus.RECONNECTING -> PureWhite
            ConnectionStatus.OFFLINE -> Navy600
          }
        Box(
          modifier =
            Modifier.size(10.dp)
              .align(Alignment.CenterVertically)
              .clip(CircleShape)
              .background(dotColor)
              .testTag("connection_status_dot")
        )

        if (
          state.mode == PitchMode.LIVE &&
            state.myJerseyId != FormationPresets.OBSERVER_JERSEY &&
            state.myJerseyId == state.ballCarrierJerseyId
        ) {
          HudBadge(
            text = "Carrying • Tap receiver",
            textColor = SkyBluePrimary,
          )
        }

        // Ball Tap Mode Toggle
        HudButton(
          label =
            if (state.ballTapMode) stringResource(R.string.ball_tap_on)
            else stringResource(R.string.ball_tap_off),
          icon = Icons.Filled.SportsRugby,
          containerColor = if (state.ballTapMode) SkyBluePrimary else Navy900,
          contentColor = if (state.ballTapMode) Navy950 else PureWhite,
          borderColor = if (state.ballTapMode) SkyBluePrimary else Navy600,
          onClick = onToggleBallTapMode,
          testTag = "ball_tap_toggle_button",
        )

        // Squad Mic Accessibility Toggle
        val micDesc = stringResource(R.string.mic_accessibility_desc)
        val isPlayerMutedByCoach = !state.isCoach && state.muteAll
        val micLabel =
          when {
            isPlayerMutedByCoach -> stringResource(R.string.mic_muted_by_coach)
            state.micEnabled -> stringResource(R.string.mic_on)
            else -> stringResource(R.string.mic_off)
          }
        HudButton(
          label = micLabel,
          icon = if (state.micEnabled && !isPlayerMutedByCoach) Icons.Filled.Mic else Icons.Filled.MicOff,
          containerColor =
            when {
              isPlayerMutedByCoach -> AwayJerseyRed.copy(alpha = 0.20f)
              state.micEnabled -> SkyBluePrimary
              else -> Navy900
            },
          contentColor =
            when {
              isPlayerMutedByCoach -> AwayJerseyRed
              state.micEnabled -> Navy950
              else -> PureWhite
            },
          borderColor =
            when {
              isPlayerMutedByCoach -> AwayJerseyRed
              state.micEnabled -> SkyBluePrimary
              else -> Navy600
            },
          onClick = {
            if (isPlayerMutedByCoach) {
              onSetMicEnabled(true)
            } else if (state.micEnabled) {
              onSetMicEnabled(false)
            } else if (
              ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            ) {
              onSetMicEnabled(true)
            } else {
              micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
          },
          modifier =
            Modifier.semantics {
              contentDescription = micDesc
              stateDescription = micLabel
            },
          testTag = "mic_toggle_button",
        )

        // Squad Speaker / Sound Accessibility Toggle
        val soundDesc = stringResource(R.string.sound_accessibility_desc)
        val soundLabel =
          if (state.soundEnabled) stringResource(R.string.sound_on)
          else stringResource(R.string.sound_off)
        HudButton(
          label = soundLabel,
          icon =
            if (state.soundEnabled) Icons.AutoMirrored.Filled.VolumeUp
            else Icons.AutoMirrored.Filled.VolumeOff,
          containerColor = if (state.soundEnabled) Navy900 else Navy950,
          contentColor = if (state.soundEnabled) SkyBluePrimary else PureWhite.copy(alpha = 0.7f),
          borderColor = if (state.soundEnabled) SkyBluePrimary else Navy600,
          onClick = onToggleSoundEnabled,
          modifier =
            Modifier.semantics {
              contentDescription = soundDesc
              stateDescription = soundLabel
            },
          testTag = "sound_toggle_button",
        )

        if (state.activeSpeakers.isNotEmpty()) {
          Surface(
            color = Navy900,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, SkyBluePrimary),
            modifier = Modifier.testTag("active_speakers_badge"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = Icons.Filled.GraphicEq,
                contentDescription = "Active speakers",
                tint = SkyBluePrimary,
                modifier = Modifier.size(14.dp),
              )
              Text(
                text = state.activeSpeakers.joinToString(", "),
                style = MaterialTheme.typography.labelMedium,
                color = PureWhite,
              )
            }
          }
        }

        // Cast to Smart TV
        val isAnyCastActive = tvCastController.isExternalCastActive || tvMirrorMode
        HudButton(
          label =
            if (isAnyCastActive) stringResource(R.string.cast_tv_active)
            else stringResource(R.string.cast_to_tv),
          icon = if (isAnyCastActive) Icons.Filled.CastConnected else Icons.Filled.Cast,
          containerColor = if (isAnyCastActive) SkyBluePrimary else Navy900,
          contentColor = if (isAnyCastActive) Navy950 else PureWhite,
          borderColor = if (isAnyCastActive) SkyBluePrimary else Navy600,
          onClick = {
            tvCastController.refreshDisplays()
            showCastDialog = true
          },
          testTag = "cast_tv_button",
        )

        // Leave Room (opens quick confirmation to guard against accidental edge taps)
        IconButton(
          onClick = { showLeaveConfirmDialog = true },
          modifier = Modifier.size(48.dp).testTag("leave_room_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.ExitToApp,
            contentDescription = stringResource(R.string.leave_room),
            tint = PureWhite,
          )
        }
      }

      // Coach-Only Playback & Tactical Setup Row (Always visible without horizontal scrolling)
      if (state.isCoach) {
        FlowRow(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          HudButton(
            label = if (state.mode == PitchMode.PAUSED) "Resume" else "Pause",
            icon = if (state.mode == PitchMode.PAUSED) Icons.Filled.PlayArrow else Icons.Filled.Pause,
            enabled = state.mode != PitchMode.REPLAY,
            containerColor = if (state.mode == PitchMode.PAUSED) ActiveTeammateGold else Navy900,
            contentColor = if (state.mode == PitchMode.PAUSED) Navy950 else PureWhite,
            borderColor = if (state.mode == PitchMode.PAUSED) ActiveTeammateGold else Navy600,
            onClick = onTogglePause,
            testTag = "coach_pause_button",
          )

          HudButton(
            label =
              if (state.muteAll) stringResource(R.string.mute_all_on)
              else stringResource(R.string.mute_all_off),
            icon = if (state.muteAll) Icons.Filled.MicOff else Icons.Filled.Mic,
            containerColor = if (state.muteAll) AwayJerseyRed else Navy900,
            contentColor = PureWhite,
            borderColor = if (state.muteAll) AwayJerseyRed else Navy600,
            onClick = onToggleMuteAll,
            testTag = "coach_mute_all_button",
          )

          HudButton(
            label = if (state.recording) "Stop Rec" else "Record",
            icon = if (state.recording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
            containerColor = if (state.recording) PureWhite else Navy900,
            contentColor = if (state.recording) Navy950 else PureWhite,
            borderColor = if (state.recording) SkyBluePrimary else Navy600,
            onClick = onToggleRecord,
            testTag = "coach_record_button",
          )

          HudButton(
            label = if (state.mode == PitchMode.REPLAY) "Exit Replay" else "Replay",
            icon = Icons.Filled.Replay,
            enabled = state.replayLength > 0 || state.mode == PitchMode.REPLAY,
            containerColor = if (state.mode == PitchMode.REPLAY) SkyBluePrimary else Navy900,
            contentColor = if (state.mode == PitchMode.REPLAY) Navy950 else PureWhite,
            borderColor = if (state.mode == PitchMode.REPLAY) SkyBluePrimary else Navy600,
            onClick = onToggleReplayMode,
            testTag = "coach_replay_button",
          )

          if (state.mode == PitchMode.REPLAY) {
            HudButton(
              label = if (state.replayPlaying) "Pause Replay" else "Play Replay",
              icon = if (state.replayPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
              onClick = onToggleReplayPlay,
              testTag = "coach_replay_play_button",
            )
          }

          if (state.replayLength > 1) {
            val maxIdx = (state.replayLength - 1).coerceAtLeast(1)
            Slider(
              value = state.replayIndex.coerceIn(0, maxIdx).toFloat(),
              onValueChange = { onScrubReplay(it.toInt()) },
              valueRange = 0f..maxIdx.toFloat(),
              colors =
                SliderDefaults.colors(
                  thumbColor = SkyBluePrimary,
                  activeTrackColor = SkyBluePrimary,
                  inactiveTrackColor = Navy700,
                ),
              modifier = Modifier.width(120.dp).height(32.dp).testTag("replay_scrubber"),
            )
          }

          FormationDropdown(
            selectedFormation = selectedFormation,
            onSelect = { chosen ->
              selectedFormation = chosen
              onSetFormation(chosen, selectedZone, selectedLineoutSize)
            },
          )

          LineoutSizeDropdown(
            selectedLineoutSize = selectedLineoutSize,
            isLineoutActive = selectedFormation.isLineout,
            onSelect = { chosenSize ->
              val targetFormation =
                if (selectedFormation.isLineout) selectedFormation else FormationType.LEFT_LINEOUT
              selectedFormation = targetFormation
              selectedLineoutSize = chosenSize
              onSetFormation(targetFormation, selectedZone, chosenSize)
            },
          )

          FieldZoneDropdown(
            selectedZone = selectedZone,
            onSelect = { chosenZone ->
              selectedZone = chosenZone
              onSetFormation(selectedFormation, chosenZone, selectedLineoutSize)
            },
          )

          HudButton(
            label = state.teamMode.shortLabel,
            icon =
              if (state.teamMode == SessionTeamMode.ONE_TEAM) Icons.Filled.Group
              else Icons.Filled.Groups,
            containerColor =
              if (state.teamMode == SessionTeamMode.ONE_TEAM) SkyBluePrimary else Navy900,
            contentColor =
              if (state.teamMode == SessionTeamMode.ONE_TEAM) Navy950 else PureWhite,
            borderColor =
              if (state.teamMode == SessionTeamMode.ONE_TEAM) SkyBluePrimary else Navy600,
            onClick = {
              val nextMode =
                if (state.teamMode == SessionTeamMode.TWO_TEAMS) SessionTeamMode.ONE_TEAM
                else SessionTeamMode.TWO_TEAMS
              onSetSessionSquadConfig(nextMode, state.playersPerTeam)
            },
            testTag = "coach_team_mode_button",
          )

          PlayersPerTeamDropdown(
            playersPerTeam = state.playersPerTeam,
            teamMode = state.teamMode,
            onSelectCount = { count ->
              onSetSessionSquadConfig(state.teamMode, count)
            },
          )

          HudButton(
            label = "Reset",
            icon = Icons.Filled.RestartAlt,
            onClick = { onSetFormation(selectedFormation, selectedZone, selectedLineoutSize) },
            testTag = "coach_reset_button",
          )

          HudButton(
            label =
              if (state.freehandDrawMode) stringResource(R.string.freehand_pen_on)
              else stringResource(R.string.freehand_pen_off),
            icon = Icons.Filled.Edit,
            enabled = state.mode != PitchMode.REPLAY,
            containerColor = if (state.freehandDrawMode) ActiveTeammateGold else Navy900,
            contentColor = if (state.freehandDrawMode) Navy950 else PureWhite,
            borderColor = if (state.freehandDrawMode) ActiveTeammateGold else Navy600,
            onClick = onToggleFreehandDrawMode,
            testTag = "coach_freehand_draw_button",
          )

          HudButton(
            label =
              if (state.arrowDrawMode) stringResource(R.string.draw_arrows_on)
              else stringResource(R.string.draw_arrows_off),
            icon = Icons.Filled.Draw,
            enabled = state.mode != PitchMode.REPLAY,
            containerColor = if (state.arrowDrawMode) SkyBluePrimary else Navy900,
            contentColor = if (state.arrowDrawMode) Navy950 else PureWhite,
            borderColor = if (state.arrowDrawMode) SkyBluePrimary else Navy600,
            onClick = onToggleArrowDrawMode,
            testTag = "coach_draw_arrows_button",
          )

          if (state.arrows.isNotEmpty() || state.freehandStrokes.isNotEmpty()) {
            HudButton(
              label = stringResource(R.string.undo_arrow),
              icon = Icons.AutoMirrored.Filled.Undo,
              onClick = onUndoDrawing,
              testTag = "coach_undo_arrow_button",
            )

            HudButton(
              label = stringResource(R.string.clear_arrows),
              icon = Icons.Filled.DeleteSweep,
              onClick = onClearDrawings,
              testTag = "coach_clear_arrows_button",
            )
          }
        }

        // Direct 1-tap 3-Man..7-Man toggle strip whenever a lineout is active
        if (selectedFormation.isLineout) {
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = "Lineout:",
              style = MaterialTheme.typography.labelMedium,
              color = SkyBlueMuted,
              modifier = Modifier.align(Alignment.CenterVertically),
            )
            LineoutSize.entries.forEach { size ->
              val isSelected = size == selectedLineoutSize
              OutlinedButton(
                onClick = {
                  selectedLineoutSize = size
                  onSetFormation(selectedFormation, selectedZone, size)
                },
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, if (isSelected) SkyBluePrimary else Navy600),
                colors =
                  ButtonDefaults.outlinedButtonColors(
                    containerColor = if (isSelected) SkyBluePrimary else Navy900,
                    contentColor = if (isSelected) Navy950 else PureWhite,
                  ),
                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 2.dp),
                modifier = Modifier.height(32.dp).testTag("lineout_chip_${size.count}"),
              ) {
                Text(
                  text = size.shortLabel,
                  fontSize = 12.sp,
                  fontWeight = FontWeight.Bold,
                )
              }
            }
          }
        }
      }
    }

    // Pitch Viewport + Overlays
    Box(
      modifier = Modifier.weight(1f).fillMaxWidth().background(TurfDark)
    ) {
      RugbyPitchCanvas(
        players = state.players,
        ballX = state.ballX,
        ballY = state.ballY,
        ballCarrierJerseyId = state.ballCarrierJerseyId,
        myJerseyId = state.myJerseyId,
        isCoach = state.isCoach,
        mode = state.mode,
        ballTapMode = state.ballTapMode,
        teamMode = state.teamMode,
        playersPerTeam = state.playersPerTeam,
        arrows = state.arrows,
        arrowDrawMode = state.arrowDrawMode,
        arrowAnchorJerseyId = state.arrowAnchorJerseyId,
        freehandStrokes = state.freehandStrokes,
        freehandDrawMode = state.freehandDrawMode,
        localOverride = state.localOverride,
        onBallMoved = onBallMoved,
        onPassBallToPlayer = onPassBallToPlayer,
        onBlockedBallTap = onBlockedBallTap,
        onCoachDragPlayer = onCoachDragPlayer,
        onCoachArrowTap = onCoachArrowFieldTap,
        onCreateCustomArrow = onCreateCustomArrow,
        onCreateFreehandStroke = onCreateFreehandStroke,
        modifier = Modifier.fillMaxSize(),
      )

      // Old-School Flashing PAUSE Overlay (touch-passthrough so Coach can draw anywhere underneath)
      if (state.mode == PitchMode.PAUSED) {
        OldSchoolPauseOverlay(
          muteAll = state.muteAll,
          isCoach = state.isCoach,
          modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
        )
      }

      // Toast Banner
      androidx.compose.animation.AnimatedVisibility(
        visible = !state.toastMessage.isNullOrBlank(),
        enter = fadeIn(),
        exit = fadeOut(),
        modifier =
          Modifier.align(Alignment.TopCenter)
            .padding(top = if (state.mode == PitchMode.PAUSED) 84.dp else 12.dp),
      ) {
        Surface(
          color = Navy900.copy(alpha = 0.96f),
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, SkyBluePrimary),
        ) {
          Text(
            text = state.toastMessage.orEmpty(),
            style = MaterialTheme.typography.labelLarge,
            color = PureWhite,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
          )
        }
      }

      // Floating Semi-Transparent Virtual Thumbstick
      if (state.myJerseyId != FormationPresets.OBSERVER_JERSEY) {
        VirtualThumbstick(
          enabled = state.mode == PitchMode.LIVE,
          onVectorChanged = onJoystickChanged,
          modifier =
            Modifier.align(Alignment.BottomEnd)
              .navigationBarsPadding()
              .padding(end = 14.dp, bottom = 14.dp),
        )
      }
    }

    if (showCastDialog) {
      CastToTvDialog(
        externalDisplays = tvCastController.externalDisplays,
        selectedDisplayId = tvCastController.activeDisplayId,
        isExternalCastActive = tvCastController.isExternalCastActive,
        isTvMirrorMode = tvMirrorMode,
        onSelectExternalDisplay = { displayId ->
          tvCastController.startCasting(displayId)
          showCastDialog = false
        },
        onStopExternalCast = {
          tvCastController.stopCasting()
        },
        onToggleTvMirrorMode = { enabled ->
          tvMirrorMode = enabled
          if (enabled) showCastDialog = false
        },
        onOpenSystemCastSettings = {
          tvCastController.openSystemCastSettings()
        },
        onDismiss = { showCastDialog = false },
      )
    }

    if (showLeaveConfirmDialog) {
      AlertDialog(
        onDismissRequest = { showLeaveConfirmDialog = false },
        containerColor = Navy800,
        titleContentColor = PureWhite,
        textContentColor = SkyBlueMuted,
        title = { Text(text = stringResource(R.string.leave_room_confirm_title)) },
        text = { Text(text = stringResource(R.string.leave_room_confirm_body)) },
        confirmButton = {
          Button(
            onClick = {
              showLeaveConfirmDialog = false
              onLeaveRoom()
            },
            colors = ButtonDefaults.buttonColors(containerColor = AwayJerseyRed, contentColor = PureWhite),
            modifier = Modifier.testTag("confirm_leave_room_button"),
          ) {
            Text(stringResource(R.string.leave_room_confirm_exit))
          }
        },
        dismissButton = {
          TextButton(
            onClick = { showLeaveConfirmDialog = false },
            modifier = Modifier.testTag("cancel_leave_room_button"),
          ) {
            Text(stringResource(R.string.leave_room_confirm_stay), color = SkyBluePrimary)
          }
        },
      )
    }
  }
}

@Composable
private fun HudBadge(text: String, textColor: Color) {
  Surface(
    color = Navy900,
    shape = RoundedCornerShape(6.dp),
    border = BorderStroke(1.dp, Navy700),
  ) {
    Text(
      text = text,
      style = MaterialTheme.typography.labelMedium,
      color = textColor,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
    )
  }
}

@Composable
private fun HudButton(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  onClick: () -> Unit,
  enabled: Boolean = true,
  containerColor: Color = Navy900,
  contentColor: Color = PureWhite,
  borderColor: Color = Navy600,
  modifier: Modifier = Modifier,
  testTag: String,
) {
  Button(
    onClick = onClick,
    enabled = enabled,
    shape = RoundedCornerShape(8.dp),
    border = BorderStroke(1.dp, borderColor),
    colors =
      ButtonDefaults.buttonColors(
        containerColor = containerColor,
        contentColor = contentColor,
        disabledContainerColor = Navy900.copy(alpha = 0.5f),
        disabledContentColor = PureWhite.copy(alpha = 0.4f),
      ),
    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
    modifier = modifier.minimumInteractiveComponentSize().height(38.dp).testTag(testTag),
  ) {
    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(16.dp))
    Spacer(modifier = Modifier.width(5.dp))
    Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Bold)
  }
}

@Composable
private fun JerseyDropdown(
  myJerseyId: String,
  players: Map<String, com.example.model.RoomPlayer>,
  teamMode: SessionTeamMode,
  playersPerTeam: Int,
  onSelectJersey: (String) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }

  val currentLabel =
    if (myJerseyId == FormationPresets.OBSERVER_JERSEY) {
      "Observer"
    } else {
      "${FormationPresets.teamLabelForJersey(myJerseyId)} #${myJerseyId.drop(1)}"
    }
  val activeJerseys = FormationPresets.activeJerseyIds(teamMode, playersPerTeam)

  Box {
    OutlinedButton(
      onClick = { expanded = true },
      shape = RoundedCornerShape(8.dp),
      border = BorderStroke(1.dp, Navy600),
      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
      modifier = Modifier.minimumInteractiveComponentSize().height(36.dp).testTag("jersey_dropdown_button"),
    ) {
      Text(text = currentLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PureWhite)
      Icon(
        imageVector = Icons.Filled.ArrowDropDown,
        contentDescription = "Select jersey",
        tint = PureWhite,
        modifier = Modifier.size(18.dp),
      )
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      modifier = Modifier.background(Navy800),
    ) {
      DropdownMenuItem(
        text = { Text(stringResource(R.string.observer_label), color = PureWhite) },
        onClick = {
          expanded = false
          onSelectJersey(FormationPresets.OBSERVER_JERSEY)
        },
      )
      activeJerseys.forEach { id ->
        val p = players[id]
        val base = "${FormationPresets.teamLabelForJersey(id)} #${id.drop(1)}"
        val label =
          when {
            id == myJerseyId -> "$base (You)"
            p?.isConnected == true -> "$base (${p.ownerName.ifBlank { "Taken" }})"
            else -> base
          }
        DropdownMenuItem(
          text = {
            Text(
              text = label,
              color =
                when {
                  id == myJerseyId -> SkyBluePrimary
                  p?.isConnected == true -> SkyBlueMuted
                  else -> PureWhite
                },
            )
          },
          onClick = {
            expanded = false
            onSelectJersey(id)
          },
        )
      }
    }
  }
}

@Composable
private fun PlayersPerTeamDropdown(
  playersPerTeam: Int,
  teamMode: SessionTeamMode,
  onSelectCount: (Int) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  val buttonLabel =
    if (teamMode == SessionTeamMode.ONE_TEAM) "Players: $playersPerTeam"
    else "Players: ${playersPerTeam}v${playersPerTeam}"

  Box {
    OutlinedButton(
      onClick = { expanded = true },
      shape = RoundedCornerShape(8.dp),
      border = BorderStroke(1.dp, Navy600),
      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
      modifier =
        Modifier.minimumInteractiveComponentSize()
          .height(36.dp)
          .testTag("coach_players_count_dropdown_button"),
    ) {
      Text(text = buttonLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = SkyBluePrimary)
      Icon(
        imageVector = Icons.Filled.ArrowDropDown,
        contentDescription = "Select players per team",
        tint = SkyBluePrimary,
        modifier = Modifier.size(18.dp),
      )
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      modifier = Modifier.background(Navy800),
    ) {
      (FormationPresets.MAX_PLAYERS_PER_TEAM downTo FormationPresets.MIN_PLAYERS_PER_TEAM).forEach { count ->
        val suffix =
          when (count) {
            15 -> " (Full XV)"
            10 -> " (10s)"
            7 -> " (7s)"
            else -> ""
          }
        val itemLabel =
          if (teamMode == SessionTeamMode.ONE_TEAM) "$count Players$suffix"
          else "$count per side (${count}v${count})$suffix"
        DropdownMenuItem(
          text = {
            Text(
              text = itemLabel,
              color = if (count == playersPerTeam) SkyBluePrimary else PureWhite,
            )
          },
          onClick = {
            expanded = false
            onSelectCount(count)
          },
        )
      }
    }
  }
}

@Composable
private fun FormationDropdown(
  selectedFormation: FormationType,
  onSelect: (FormationType) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }

  Box {
    OutlinedButton(
      onClick = { expanded = true },
      shape = RoundedCornerShape(8.dp),
      border = BorderStroke(1.dp, Navy600),
      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
      modifier = Modifier.height(36.dp).testTag("formation_dropdown_button"),
    ) {
      Text(
        text = selectedFormation.displayName,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = PureWhite,
      )
      Icon(
        imageVector = Icons.Filled.ArrowDropDown,
        contentDescription = "Select formation",
        tint = PureWhite,
        modifier = Modifier.size(18.dp),
      )
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      modifier = Modifier.background(Navy800),
    ) {
      FormationType.entries.forEach { preset ->
        DropdownMenuItem(
          text = {
            Text(
              text = preset.displayName,
              color = if (preset == selectedFormation) SkyBluePrimary else PureWhite,
            )
          },
          onClick = {
            expanded = false
            onSelect(preset)
          },
        )
      }
    }
  }
}

@Composable
private fun LineoutSizeDropdown(
  selectedLineoutSize: LineoutSize,
  isLineoutActive: Boolean,
  onSelect: (LineoutSize) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  val accentColor = if (isLineoutActive) SkyBluePrimary else PureWhite

  Box {
    OutlinedButton(
      onClick = { expanded = true },
      shape = RoundedCornerShape(8.dp),
      border = BorderStroke(1.dp, if (isLineoutActive) SkyBluePrimary else Navy600),
      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
      modifier = Modifier.height(36.dp).testTag("lineout_size_dropdown_button"),
    ) {
      Text(
        text = "Lineout: ${selectedLineoutSize.shortLabel}",
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = accentColor,
      )
      Icon(
        imageVector = Icons.Filled.ArrowDropDown,
        contentDescription = "Select lineout size",
        tint = accentColor,
        modifier = Modifier.size(18.dp),
      )
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      modifier = Modifier.background(Navy800),
    ) {
      LineoutSize.entries.forEach { size ->
        DropdownMenuItem(
          text = {
            Text(
              text = size.displayName,
              color = if (size == selectedLineoutSize) SkyBluePrimary else PureWhite,
            )
          },
          onClick = {
            expanded = false
            onSelect(size)
          },
        )
      }
    }
  }
}

@Composable
private fun FieldZoneDropdown(
  selectedZone: FieldZone,
  onSelect: (FieldZone) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }

  Box {
    OutlinedButton(
      onClick = { expanded = true },
      shape = RoundedCornerShape(8.dp),
      border = BorderStroke(1.dp, Navy600),
      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
      modifier = Modifier.height(36.dp).testTag("field_zone_dropdown_button"),
    ) {
      Text(
        text = selectedZone.displayName,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = SkyBluePrimary,
      )
      Icon(
        imageVector = Icons.Filled.ArrowDropDown,
        contentDescription = "Select field zone",
        tint = SkyBluePrimary,
        modifier = Modifier.size(18.dp),
      )
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      modifier = Modifier.background(Navy800),
    ) {
      FieldZone.entries.forEach { zone ->
        DropdownMenuItem(
          text = {
            Text(
              text = zone.displayName,
              color = if (zone == selectedZone) SkyBluePrimary else PureWhite,
            )
          },
          onClick = {
            expanded = false
            onSelect(zone)
          },
        )
      }
    }
  }
}

private tailrec fun Context.findActivity(): Activity? =
  when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }
