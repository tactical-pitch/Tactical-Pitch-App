package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SportsRugby
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.BorderStroke
import com.example.R
import com.example.model.ConnectionBackend
import com.example.model.FieldZone
import com.example.model.FormationType
import com.example.model.LineoutSize
import com.example.model.TacticalRoom
import com.example.model.UiState
import com.example.model.UserRole
import com.example.ui.components.DeleteAccountConfirmDialog
import com.example.ui.components.LegalPolicyDialog
import com.example.ui.theme.Navy600
import com.example.ui.theme.Navy700
import com.example.ui.theme.Navy800
import com.example.ui.theme.Navy900
import com.example.ui.theme.Navy950
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBlueMuted
import com.example.ui.theme.SkyBluePrimary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LobbyScreen(
  userDisplayName: String,
  userEmail: String,
  lobbyState: LobbyUiState,
  recentRoomsState: UiState<List<TacticalRoom>>,
  onPinChange: (String) -> Unit,
  onGenerateNewPin: () -> Unit,
  onNameChange: (String) -> Unit,
  onRoleSelect: (UserRole) -> Unit,
  onCoachPasscodeChange: (String) -> Unit,
  onBackendSelect: (ConnectionBackend) -> Unit,
  onWsUrlChange: (String) -> Unit,
  onEnterPitch: (String?) -> Unit,
  onSignOutClick: () -> Unit,
  onDeleteAccountConfirm: (onSuccess: () -> Unit, onError: (String) -> Unit) -> Unit = { _, _ -> },
) {
  var showAdvanced by remember { mutableStateOf(false) }
  var showLegalDialog by remember { mutableStateOf(false) }
  var showDeleteDialog by remember { mutableStateOf(false) }
  var isDeletingAccount by remember { mutableStateOf(false) }
  var deleteError by remember { mutableStateOf<String?>(null) }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors = listOf(Navy950, Navy900, Navy800)
          )
        )
        .safeDrawingPadding()
  ) {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp, vertical = 16.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      // Account Header
      Row(
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            color = SkyBluePrimary.copy(alpha = 0.16f),
            shape = RoundedCornerShape(10.dp),
          ) {
            Icon(
              imageVector = Icons.Filled.SportsRugby,
              contentDescription = null,
              tint = SkyBluePrimary,
              modifier = Modifier.padding(8.dp).size(22.dp),
            )
          }
          Column {
            Text(
              text = userDisplayName.ifBlank { "Squad Member" },
              style = MaterialTheme.typography.titleMedium,
              color = PureWhite,
            )
            if (userEmail.isNotBlank()) {
              Text(
                text = userEmail,
                style = MaterialTheme.typography.bodyMedium,
                color = SkyBlueMuted,
              )
            }
          }
        }

        IconButton(
          onClick = onSignOutClick,
          modifier = Modifier.testTag("sign_out_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Filled.Logout,
            contentDescription = stringResource(R.string.sign_out),
            tint = SkyBlueMuted,
          )
        }
      }

      Spacer(modifier = Modifier.height(16.dp))

      // Main Lobby Card
      Card(
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, Navy700),
        colors = CardDefaults.cardColors(containerColor = Navy800),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(22.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = stringResource(R.string.app_name),
              style = MaterialTheme.typography.headlineSmall,
              color = SkyBluePrimary,
            )
            Text(
              text = stringResource(R.string.subtitle_walkthrough),
              style = MaterialTheme.typography.bodyMedium,
              color = SkyBlueMuted,
            )
          }

          val textFieldColors =
            OutlinedTextFieldDefaults.colors(
              focusedContainerColor = Navy900,
              unfocusedContainerColor = Navy900,
              focusedBorderColor = SkyBluePrimary,
              unfocusedBorderColor = Navy600,
              focusedTextColor = PureWhite,
              unfocusedTextColor = PureWhite,
              focusedLabelColor = SkyBluePrimary,
              unfocusedLabelColor = SkyBlueMuted,
            )

          OutlinedTextField(
            value = lobbyState.pinInput,
            onValueChange = onPinChange,
            label = { Text(stringResource(R.string.room_pin_label)) },
            placeholder = { Text(stringResource(R.string.room_pin_hint)) },
            supportingText = {
              Text(
                text = stringResource(R.string.room_pin_privacy_hint),
                color = SkyBlueMuted,
              )
            },
            trailingIcon = {
              IconButton(
                onClick = onGenerateNewPin,
                modifier = Modifier.testTag("generate_pin_button"),
              ) {
                Icon(
                  imageVector = Icons.Filled.Shuffle,
                  contentDescription = stringResource(R.string.generate_private_pin),
                  tint = SkyBluePrimary,
                )
              }
            },
            singleLine = true,
            colors = textFieldColors,
            keyboardOptions =
              KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                imeAction = ImeAction.Next,
              ),
            modifier = Modifier.fillMaxWidth().testTag("room_pin_input"),
          )

          OutlinedTextField(
            value = lobbyState.playerNameInput,
            onValueChange = onNameChange,
            label = { Text(stringResource(R.string.player_name_label)) },
            placeholder = { Text(stringResource(R.string.player_name_hint)) },
            singleLine = true,
            colors = textFieldColors,
            keyboardOptions =
              KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction =
                  if (lobbyState.selectedRole == UserRole.COACH) ImeAction.Next else ImeAction.Done,
              ),
            keyboardActions =
              KeyboardActions(onDone = { if (!lobbyState.isJoining) onEnterPitch(null) }),
            modifier = Modifier.fillMaxWidth().testTag("player_name_input"),
          )

          // Role Toggle
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            RoleToggleButton(
              label = stringResource(R.string.role_player),
              icon = Icons.Filled.Groups,
              selected = lobbyState.selectedRole == UserRole.PLAYER,
              onClick = { onRoleSelect(UserRole.PLAYER) },
              modifier = Modifier.weight(1f).testTag("role_player_button"),
            )
            RoleToggleButton(
              label = stringResource(R.string.role_coach),
              icon = Icons.Filled.VerifiedUser,
              selected = lobbyState.selectedRole == UserRole.COACH,
              onClick = { onRoleSelect(UserRole.COACH) },
              modifier = Modifier.weight(1f).testTag("role_coach_button"),
            )
          }

          AnimatedVisibility(visible = lobbyState.selectedRole == UserRole.COACH) {
            OutlinedTextField(
              value = lobbyState.coachPasscodeInput,
              onValueChange = onCoachPasscodeChange,
              label = { Text(stringResource(R.string.coach_passcode_label)) },
              placeholder = { Text(stringResource(R.string.coach_passcode_hint)) },
              singleLine = true,
              visualTransformation = PasswordVisualTransformation(),
              colors = textFieldColors,
              keyboardOptions =
                KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
              keyboardActions =
                KeyboardActions(onDone = { if (!lobbyState.isJoining) onEnterPitch(null) }),
              modifier = Modifier.fillMaxWidth().testTag("coach_passcode_input"),
            )
          }

          // Optional Connection Mode Toggle (Cloud Room vs Custom WebSocket Server)
          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { showAdvanced = !showAdvanced }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text =
                if (lobbyState.backend == ConnectionBackend.FIREBASE_CLOUD)
                  "Server: Cloud Room (Zero-Config Sync)"
                else
                  "Server: Custom WebSocket",
              style = MaterialTheme.typography.bodyMedium,
              color = SkyBlueMuted,
            )
            Icon(
              imageVector = if (showAdvanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
              contentDescription = "Toggle server connection options",
              tint = SkyBlueMuted,
            )
          }

          AnimatedVisibility(visible = showAdvanced) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                  selected = lobbyState.backend == ConnectionBackend.FIREBASE_CLOUD,
                  onClick = { onBackendSelect(ConnectionBackend.FIREBASE_CLOUD) },
                  label = { Text("Cloud Room") },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = SkyBluePrimary.copy(alpha = 0.22f),
                      selectedLabelColor = SkyBlueLight,
                    ),
                )
                FilterChip(
                  selected = lobbyState.backend == ConnectionBackend.CUSTOM_WEBSOCKET,
                  onClick = { onBackendSelect(ConnectionBackend.CUSTOM_WEBSOCKET) },
                  label = { Text("WebSocket Server") },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = SkyBluePrimary.copy(alpha = 0.22f),
                      selectedLabelColor = SkyBlueLight,
                    ),
                )
              }
              if (lobbyState.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
                OutlinedTextField(
                  value = lobbyState.wsUrlInput,
                  onValueChange = onWsUrlChange,
                  label = { Text("Server URL") },
                  placeholder = { Text("wss://your-app.onrender.com") },
                  singleLine = true,
                  colors = textFieldColors,
                  modifier = Modifier.fillMaxWidth().testTag("ws_url_input"),
                )
              }
            }
          }

          Button(
            onClick = { onEnterPitch(null) },
            enabled = !lobbyState.isJoining,
            shape = RoundedCornerShape(12.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = SkyBluePrimary,
                contentColor = Navy950,
              ),
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("enter_pitch_button"),
          ) {
            if (lobbyState.isJoining) {
              CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                color = Navy950,
                strokeWidth = 2.5.dp,
              )
              Spacer(modifier = Modifier.width(10.dp))
              Text("Connecting...", style = MaterialTheme.typography.labelLarge)
            } else {
              Text(
                text = stringResource(R.string.enter_pitch),
                style = MaterialTheme.typography.labelLarge,
              )
            }
          }

          if (!lobbyState.errorMessage.isNullOrBlank()) {
            Text(
              text = lobbyState.errorMessage,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
      }

      // Recent Cloud Rooms
      if (
        lobbyState.backend == ConnectionBackend.FIREBASE_CLOUD &&
          recentRoomsState is UiState.Success &&
          recentRoomsState.data.isNotEmpty()
      ) {
        Spacer(modifier = Modifier.height(16.dp))
        Column(
          modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            text = "Recent Tactical Rooms",
            style = MaterialTheme.typography.labelLarge,
            color = SkyBlueMuted,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            recentRoomsState.data.forEach { room ->
              val formation = FormationType.fromRaw(room.formation)
              val zoneName = FieldZone.fromRaw(room.fieldZone).displayName
              val detail =
                if (formation.isLineout) {
                  "${LineoutSize.fromRaw(room.lineoutSize).shortLabel}, $zoneName"
                } else {
                  zoneName
                }
              AssistChip(
                onClick = { if (!lobbyState.isJoining) onEnterPitch(room.pin) },
                enabled = !lobbyState.isJoining,
                label = { Text("PIN ${room.pin} • ${formation.displayName} ($detail)") },
                colors =
                  AssistChipDefaults.assistChipColors(
                    containerColor = Navy800,
                    labelColor = PureWhite,
                  ),
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(14.dp))

      // Legal Policies & Account Deletion Footer (Play Store Compliance)
      Row(
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(
          onClick = { showLegalDialog = true },
          modifier = Modifier.height(48.dp).testTag("lobby_privacy_terms_button"),
        ) {
          Icon(
            imageVector = Icons.Filled.Policy,
            contentDescription = null,
            tint = SkyBlueMuted,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = stringResource(R.string.privacy_and_terms),
            color = SkyBlueMuted,
            style = MaterialTheme.typography.labelLarge,
          )
        }

        TextButton(
          onClick = {
            deleteError = null
            showDeleteDialog = true
          },
          modifier = Modifier.height(48.dp).testTag("lobby_delete_account_button"),
        ) {
          Icon(
            imageVector = Icons.Filled.DeleteForever,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = stringResource(R.string.delete_account),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelLarge,
          )
        }
      }
    }

    if (showLegalDialog) {
      LegalPolicyDialog(onDismiss = { showLegalDialog = false })
    }

    if (showDeleteDialog) {
      DeleteAccountConfirmDialog(
        isDeleting = isDeletingAccount,
        errorMessage = deleteError,
        onConfirmDelete = {
          isDeletingAccount = true
          deleteError = null
          onDeleteAccountConfirm(
            {
              isDeletingAccount = false
              showDeleteDialog = false
            },
            { errMsg ->
              isDeletingAccount = false
              deleteError = errMsg
            },
          )
        },
        onDismiss = { showDeleteDialog = false },
      )
    }
  }
}

@Composable
private fun RoleToggleButton(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Button(
    onClick = onClick,
    shape = RoundedCornerShape(10.dp),
    colors =
      ButtonDefaults.buttonColors(
        containerColor = if (selected) SkyBluePrimary else Navy900,
        contentColor = if (selected) Navy950 else SkyBlueMuted,
      ),
    modifier = modifier.height(48.dp),
  ) {
    Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(modifier = Modifier.width(6.dp))
    Text(text = label, style = MaterialTheme.typography.labelLarge)
  }
}
