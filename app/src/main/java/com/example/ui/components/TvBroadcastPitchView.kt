package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.FormationPresets
import com.example.model.PitchMode
import com.example.model.SessionTeamMode
import com.example.ui.PitchUiState
import com.example.ui.theme.ActiveTeammateGold
import com.example.ui.theme.AwayJerseyRed
import com.example.ui.theme.HomeJerseyLightBlue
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

@Composable
fun TvBroadcastPitchView(
  state: PitchUiState,
  isExternalDisplay: Boolean,
  onExitTvMode: (() -> Unit)?,
  modifier: Modifier = Modifier,
) {
  val modeColor =
    when (state.mode) {
      PitchMode.LIVE -> SkyBluePrimary
      PitchMode.PAUSED -> PureWhite
      PitchMode.REPLAY -> SkyBlueLight
    }
  val setupSummary =
    FormationPresets.formatTacticalSetupSummary(
      formation = state.formation,
      zone = state.fieldZone,
      lineoutSize = state.lineoutSize,
      teamMode = state.teamMode,
      playersPerTeam = state.playersPerTeam,
    )

  Column(
    modifier =
      modifier
        .fillMaxSize()
        .background(TurfDark)
        .then(if (!isExternalDisplay) Modifier.safeDrawingPadding() else Modifier)
  ) {
    // Sleek Navy, Sky Blue & White TV Scoreboard Header
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .background(Navy950.copy(alpha = 0.96f))
          .border(width = 0.5.dp, color = Navy700)
          .padding(horizontal = 16.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Filled.Tv,
          contentDescription = null,
          tint = SkyBluePrimary,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = "ROOM ${state.roomPin}",
          style = MaterialTheme.typography.labelLarge,
          color = SkyBluePrimary,
        )
        Surface(
          color = Navy800,
          shape = RoundedCornerShape(6.dp),
          border = BorderStroke(1.dp, modeColor.copy(alpha = 0.75f)),
        ) {
          Text(
            text = state.mode.label,
            style = MaterialTheme.typography.labelMedium,
            color = modeColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
          )
        }
        if (state.muteAll) {
          Surface(
            color = Navy800,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, AwayJerseyRed),
          ) {
            Text(
              text = stringResource(R.string.tv_players_muted),
              style = MaterialTheme.typography.labelMedium,
              color = AwayJerseyRed,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
          }
        }
        Text(
          text = setupSummary,
          style = MaterialTheme.typography.labelLarge,
          color = PureWhite,
        )
      }

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // Field Team Legend
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(HomeJerseyLightBlue))
          Text(
            text = "Light Blue",
            style = MaterialTheme.typography.labelMedium,
            color = PureWhite,
          )
          if (state.teamMode == SessionTeamMode.TWO_TEAMS) {
            Spacer(modifier = Modifier.width(6.dp))
            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(AwayJerseyRed))
            Text(
              text = "Red",
              style = MaterialTheme.typography.labelMedium,
              color = PureWhite,
            )
          }
        }

        if (!isExternalDisplay && onExitTvMode != null) {
          OutlinedButton(
            onClick = onExitTvMode,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, SkyBluePrimary),
            modifier = Modifier.height(40.dp).testTag("exit_tv_view_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.Close,
              contentDescription = null,
              tint = PureWhite,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text = stringResource(R.string.cast_exit_tv_view),
              style = MaterialTheme.typography.labelMedium,
              color = PureWhite,
            )
          }
        }
      }
    }

    // Full-Screen Field & All Players + Ball + Drawings
    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      RugbyPitchCanvas(
        players = state.players,
        ballX = state.ballX,
        ballY = state.ballY,
        ballCarrierJerseyId = state.ballCarrierJerseyId,
        myJerseyId = state.myJerseyId,
        isCoach = false,
        mode = state.mode,
        ballTapMode = false,
        teamMode = state.teamMode,
        playersPerTeam = state.playersPerTeam,
        arrows = state.arrows,
        freehandStrokes = state.freehandStrokes,
        localOverride = state.localOverride,
        onBallMoved = { _, _ -> },
        onCoachDragPlayer = { _, _, _ -> },
        modifier = Modifier.fillMaxSize(),
      )

      if (state.mode == PitchMode.PAUSED) {
        OldSchoolPauseOverlay(
          muteAll = state.muteAll,
          isCoach = state.isCoach,
          modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp),
        )
      }
    }
  }
}

@Composable
fun OldSchoolPauseOverlay(
  muteAll: Boolean,
  isCoach: Boolean,
  modifier: Modifier = Modifier,
) {
  val infiniteTransition = rememberInfiniteTransition(label = "old_school_pause")
  val flashAlpha by
    infiniteTransition.animateFloat(
      initialValue = 1f,
      targetValue = 0.22f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(durationMillis = 550),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "pause_flash_alpha",
    )

  Surface(
    color = Navy950.copy(alpha = 0.90f),
    shape = RoundedCornerShape(10.dp),
    border = BorderStroke(2.dp, ActiveTeammateGold.copy(alpha = flashAlpha)),
    modifier = modifier.testTag("old_school_pause_overlay"),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.alpha(flashAlpha),
      ) {
        Icon(
          imageVector = Icons.Filled.Pause,
          contentDescription = null,
          tint = ActiveTeammateGold,
          modifier = Modifier.size(22.dp),
        )
        Text(
          text = stringResource(R.string.pause_banner_title),
          color = ActiveTeammateGold,
          fontSize = 20.sp,
          fontWeight = FontWeight.Black,
          letterSpacing = 4.sp,
        )
      }
      if (muteAll || isCoach) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
          if (muteAll) {
            Icon(
              imageVector = Icons.Filled.MicOff,
              contentDescription = null,
              tint = AwayJerseyRed,
              modifier = Modifier.size(13.dp),
            )
          }
          Text(
            text =
              when {
                muteAll && isCoach -> stringResource(R.string.pause_banner_coach_muted_hint)
                muteAll -> stringResource(R.string.pause_banner_muted_sub)
                else -> stringResource(R.string.pause_banner_coach_draw_hint)
              },
            style = MaterialTheme.typography.labelSmall,
            color = PureWhite,
            fontWeight = FontWeight.Bold,
          )
        }
      }
    }
  }
}

@Composable
fun CastToTvDialog(
  externalDisplays: List<Pair<Int, String>>,
  selectedDisplayId: Int?,
  isExternalCastActive: Boolean,
  isTvMirrorMode: Boolean,
  onSelectExternalDisplay: (Int) -> Unit,
  onStopExternalCast: () -> Unit,
  onToggleTvMirrorMode: (Boolean) -> Unit,
  onOpenSystemCastSettings: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = Navy800,
    titleContentColor = PureWhite,
    textContentColor = SkyBlueMuted,
    icon = {
      Icon(
        imageVector = if (isExternalCastActive || isTvMirrorMode) Icons.Filled.CastConnected else Icons.Filled.Cast,
        contentDescription = null,
        tint = SkyBluePrimary,
        modifier = Modifier.size(28.dp),
      )
    },
    title = {
      Text(
        text = stringResource(R.string.cast_dialog_title),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Section 1: Connected External / Wireless TV Displays
        Surface(
          color = Navy900,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, if (isExternalCastActive) SkyBluePrimary else Navy700),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text =
                if (externalDisplays.isEmpty()) "No Smart TV Display Connected Yet"
                else "Connected Smart TV / External Displays",
              style = MaterialTheme.typography.labelLarge,
              color = if (externalDisplays.isEmpty()) PureWhite else SkyBluePrimary,
            )

            if (externalDisplays.isEmpty()) {
              Text(
                text =
                  "Connect to your Smart TV via Android Cast / Wireless Display (or HDMI) to render the clean rugby pitch on your TV while keeping controls on your phone.",
                style = MaterialTheme.typography.bodySmall,
                color = SkyBlueMuted,
              )
            } else {
              externalDisplays.forEach { (displayId, displayName) ->
                val isSelected = isExternalCastActive && selectedDisplayId == displayId
                Button(
                  onClick = {
                    if (isSelected) onStopExternalCast() else onSelectExternalDisplay(displayId)
                  },
                  shape = RoundedCornerShape(10.dp),
                  colors =
                    ButtonDefaults.buttonColors(
                      containerColor = if (isSelected) PureWhite else SkyBluePrimary,
                      contentColor = Navy950,
                    ),
                  modifier = Modifier.fillMaxWidth().height(48.dp).testTag("cast_display_$displayId"),
                ) {
                  Icon(
                    imageVector = Icons.Filled.Tv,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(8.dp))
                  Text(
                    text = if (isSelected) "Stop Casting ($displayName)" else "Cast to $displayName",
                    style = MaterialTheme.typography.labelLarge,
                  )
                }
              }
            }

            OutlinedButton(
              onClick = onOpenSystemCastSettings,
              shape = RoundedCornerShape(10.dp),
              border = BorderStroke(1.dp, SkyBluePrimary),
              modifier = Modifier.fillMaxWidth().height(48.dp).testTag("open_cast_settings_button"),
            ) {
              Icon(
                imageVector = Icons.Filled.Cast,
                contentDescription = null,
                tint = SkyBluePrimary,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(8.dp))
              Text(
                text = stringResource(R.string.cast_open_settings),
                color = SkyBluePrimary,
                style = MaterialTheme.typography.labelLarge,
              )
            }
          }
        }

        // Section 2: Clean TV Mirror Mode for Whole-Screen Mirroring
        Surface(
          color = Navy900,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, if (isTvMirrorMode) SkyBluePrimary else Navy700),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = stringResource(R.string.cast_mirror_mode_title),
                style = MaterialTheme.typography.labelLarge,
                color = PureWhite,
              )
              Text(
                text = stringResource(R.string.cast_mirror_mode_desc),
                style = MaterialTheme.typography.bodySmall,
                color = SkyBlueMuted,
              )
            }
            Switch(
              checked = isTvMirrorMode,
              onCheckedChange = onToggleTvMirrorMode,
              colors =
                SwitchDefaults.colors(
                  checkedThumbColor = Navy950,
                  checkedTrackColor = SkyBluePrimary,
                  uncheckedThumbColor = PureWhite,
                  uncheckedTrackColor = Navy700,
                  uncheckedBorderColor = Navy600,
                ),
              modifier = Modifier.testTag("tv_mirror_mode_switch"),
            )
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.height(48.dp).testTag("cast_dialog_close_button"),
      ) {
        Text("Done", color = SkyBluePrimary)
      }
    },
  )
}
