package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.deleteAccount
import com.example.auth.signOut
import com.example.data.TacticalRoomRepository
import com.example.ui.AuthScreen
import com.example.ui.LobbyScreen
import com.example.ui.PitchScreen
import com.example.ui.TacticalViewModel
import com.example.ui.theme.TacticalPitchTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      TacticalPitchTheme {
        AppNavigation()
      }
    }
  }
}

@Composable
fun AppNavigation() {
  var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

  DisposableEffect(Unit) {
    val listener = FirebaseAuth.AuthStateListener { auth -> currentUser = auth.currentUser }
    Firebase.auth.addAuthStateListener(listener)
    onDispose { Firebase.auth.removeAuthStateListener(listener) }
  }

  val user = currentUser
  if (user == null) {
    AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
  } else {
    key(user.uid) {
      AuthenticatedTacticalShell(user = user)
    }
  }
}

@Composable
private fun AuthenticatedTacticalShell(user: FirebaseUser) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val credentialManager =
    remember(context) { runCatching { CredentialManager.create(context) }.getOrNull() }

  val viewModel: TacticalViewModel =
    viewModel(
      key = user.uid,
      factory =
        viewModelFactory {
          initializer {
            val app = checkNotNull(this[APPLICATION_KEY]) {
              "APPLICATION_KEY missing from CreationExtras"
            }
            val databaseId = app.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(databaseId)
            TacticalViewModel(
              repository = TacticalRoomRepository(db),
              currentUserId = user.uid,
              initialDisplayName = user.displayName ?: "",
              appContext = app.applicationContext,
            )
          }
        },
    )

  val lobbyState by viewModel.lobbyState.collectAsStateWithLifecycle()
  val pitchState by viewModel.pitchUiState.collectAsStateWithLifecycle()

  if (!pitchState.inRoom) {
    LobbyScreen(
      userDisplayName = user.displayName ?: "",
      userEmail = user.email ?: "",
      lobbyState = lobbyState,
      onPinChange = viewModel::updatePin,
      onGenerateNewPin = viewModel::generateNewPin,
      onNameChange = viewModel::updatePlayerName,
      onRoleSelect = viewModel::selectRole,
      onCoachPasscodeChange = viewModel::updateCoachPasscode,
      onBackendSelect = viewModel::selectBackend,
      onWsUrlChange = viewModel::updateWsUrl,
      onEnterPitch = viewModel::enterRoom,
      onSignOutClick = {
        signOut(
          credentialManager = credentialManager,
          scope = scope,
          beforeSignOut = { viewModel.cleanupBeforeSignOut() },
        )
      },
      onDeleteAccountConfirm = { onSuccess, onError ->
        deleteAccount(
          credentialManager = credentialManager,
          scope = scope,
          beforeDelete = { viewModel.cleanupBeforeDeleteAccount() },
          onSuccess = onSuccess,
          onError = onError,
        )
      },
    )
  } else {
    PitchScreen(
      state = pitchState,
      onSelectJersey = viewModel::selectJersey,
      onToggleBallTapMode = viewModel::toggleBallTapMode,
      onBallMoved = viewModel::moveBall,
      onPassBallToPlayer = viewModel::passBallToPlayer,
      onBlockedBallTap = viewModel::onBlockedBallTap,
      onCoachDragPlayer = viewModel::coachDragPlayer,
      onJoystickChanged = viewModel::updateJoystick,
      onForceResetStick = viewModel::forceResetStick,
      onTogglePause = viewModel::togglePause,
      onToggleMuteAll = viewModel::toggleMuteAll,
      onToggleRecord = viewModel::toggleRecord,
      onToggleReplayMode = viewModel::toggleReplayMode,
      onToggleReplayPlay = viewModel::toggleReplayPlay,
      onScrubReplay = viewModel::scrubReplay,
      onSetFormation = viewModel::setFormation,
      onSetSessionSquadConfig = viewModel::setSessionSquadConfig,
      onSetMicEnabled = viewModel::setMicEnabled,
      onToggleSoundEnabled = viewModel::toggleSoundEnabled,
      onMicPermissionDenied = viewModel::notifyMicPermissionDenied,
      onToggleArrowDrawMode = viewModel::toggleArrowDrawMode,
      onCoachArrowFieldTap = viewModel::onCoachArrowFieldTap,
      onCreateCustomArrow = viewModel::createCustomArrow,
      onToggleFreehandDrawMode = viewModel::toggleFreehandDrawMode,
      onCreateFreehandStroke = viewModel::addFreehandStroke,
      onUndoDrawing = viewModel::undoLastDrawing,
      onClearDrawings = viewModel::clearDrawings,
      onLeaveRoom = viewModel::leaveRoom,
    )
  }
}
