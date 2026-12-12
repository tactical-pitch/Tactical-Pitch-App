package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.SquadVoiceManager
import com.example.data.TacticalRoomRepository
import com.example.data.WebSocketEvent
import com.example.data.WebSocketTacticalClient
import com.example.model.ConnectionBackend
import com.example.model.ConnectionStatus
import com.example.model.FieldZone
import com.example.model.FormationPresets
import com.example.model.FormationType
import com.example.model.LineoutSize
import com.example.model.PitchMode
import com.example.model.ReplayFrame
import com.example.model.ReplaySyncFrame
import com.example.model.RoomPlayer
import com.example.model.SessionTeamMode
import com.example.model.TacticalArrow
import com.example.model.TacticalRoom
import com.example.model.TacticalStroke
import com.example.model.UserRole
import com.google.firebase.firestore.FirebaseFirestoreException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PitchUiState(
  val inRoom: Boolean = false,
  val roomPin: String = "",
  val backend: ConnectionBackend = ConnectionBackend.FIREBASE_CLOUD,
  val isCoach: Boolean = false,
  val myJerseyId: String = FormationPresets.OBSERVER_JERSEY,
  val mode: PitchMode = PitchMode.LIVE,
  val formation: FormationType = FormationType.KICKOFF,
  val fieldZone: FieldZone = FieldZone.HALFWAY,
  val lineoutSize: LineoutSize = LineoutSize.SEVEN_MAN,
  val teamMode: SessionTeamMode = SessionTeamMode.TWO_TEAMS,
  val playersPerTeam: Int = FormationPresets.MAX_PLAYERS_PER_TEAM,
  val muteAll: Boolean = false,
  val recording: Boolean = false,
  val ballX: Double = 0.5,
  val ballY: Double = 0.5,
  val ballCarrierJerseyId: String = "",
  val players: Map<String, RoomPlayer> = emptyMap(),
  val arrows: List<TacticalArrow> = emptyList(),
  val arrowDrawMode: Boolean = false,
  val arrowAnchorJerseyId: String? = null,
  val freehandStrokes: List<TacticalStroke> = emptyList(),
  val freehandDrawMode: Boolean = false,
  val replayLength: Int = 0,
  val replayIndex: Int = 0,
  val replayPlaying: Boolean = false,
  val ballTapMode: Boolean = false,
  val micEnabled: Boolean = false,
  val soundEnabled: Boolean = true,
  val micLevel: Float = 0f,
  val activeSpeakers: List<String> = emptyList(),
  val connectionStatus: ConnectionStatus = ConnectionStatus.OFFLINE,
  val localOverride: Triple<String, Double, Double>? = null,
  val toastMessage: String? = null,
)

data class LobbyUiState(
  val pinInput: String = FormationPresets.generatePrivatePin(),
  val playerNameInput: String = "",
  val selectedRole: UserRole = UserRole.PLAYER,
  val coachPasscodeInput: String = "",
  val backend: ConnectionBackend = ConnectionBackend.FIREBASE_CLOUD,
  val wsUrlInput: String = "",
  val isJoining: Boolean = false,
  val errorMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class TacticalViewModel(
  private val repository: TacticalRoomRepository,
  private val currentUserId: String,
  private val initialDisplayName: String,
  appContext: Context? = null,
) : ViewModel() {

  private val wsClient = WebSocketTacticalClient()

  private val _lobbyState =
    MutableStateFlow(
      LobbyUiState(
        playerNameInput = FormationPresets.sanitizeName(initialDisplayName.substringBefore(" "))
      )
    )
  val lobbyState: StateFlow<LobbyUiState> = _lobbyState.asStateFlow()

  private val activeSession = MutableStateFlow<Pair<String, ConnectionBackend>?>(null)
  private val isCoachState = MutableStateFlow(false)
  private val myJerseyState = MutableStateFlow(FormationPresets.OBSERVER_JERSEY)
  private val ballTapModeState = MutableStateFlow(false)
  private val arrowDrawModeState = MutableStateFlow(false)
  private val arrowAnchorJerseyState = MutableStateFlow<String?>(null)
  private val freehandDrawModeState = MutableStateFlow(false)
  private val localArrowsOverride = MutableStateFlow<List<TacticalArrow>?>(null)
  private val localFreehandOverride = MutableStateFlow<List<TacticalStroke>?>(null)
  private val localMuteAllOverride = MutableStateFlow<Boolean?>(null)
  private val micEnabledState = MutableStateFlow(false)
  private val soundEnabledState = MutableStateFlow(true)
  private val micLevelState = MutableStateFlow(0f)
  private val activeSpeakersState = MutableStateFlow<List<String>>(emptyList())
  private val toastState = MutableStateFlow<String?>(null)
  private val localPlayerOverride = MutableStateFlow<Triple<String, Double, Double>?>(null)
  private val localBallCarrierOverride = MutableStateFlow<String?>(null)
  private val localSquadConfigOverride = MutableStateFlow<Pair<SessionTeamMode, Int>?>(null)

  @Volatile private var latestMemberUids: List<String> = listOf(currentUserId)
  private val voiceSeq = AtomicLong(0L)
  private var mutedBeforePause: Boolean = false
  private val drawingUndoStack = ArrayDeque<Boolean>()

  private data class VoiceUploadPayload(
    val roomPin: String,
    val speakerName: String,
    val jerseyId: String,
    val speaking: Boolean,
    val seq: Long,
    val audioB64: String,
    val memberUids: List<String>,
  )

  private val voiceUploadChannel = Channel<VoiceUploadPayload>(Channel.CONFLATED)

  private val voiceManager: SquadVoiceManager? =
    appContext?.let { ctx ->
      SquadVoiceManager(
        context = ctx,
        scope = viewModelScope,
        onVoiceChunkCaptured = { audioB64, speaking, rms ->
          micLevelState.value = if (speaking) rms else 0f
          val session = activeSession.value
          val state = pitchUiState.value
          if (
            session != null &&
              session.second == ConnectionBackend.FIREBASE_CLOUD &&
              micEnabledState.value &&
              (state.isCoach || !state.muteAll)
          ) {
            val speakerName =
              _lobbyState.value.playerNameInput.ifBlank {
                initialDisplayName.substringBefore(" ")
              }
            val seq = voiceSeq.incrementAndGet()
            voiceUploadChannel.trySend(
              VoiceUploadPayload(
                roomPin = session.first,
                speakerName = speakerName,
                jerseyId = state.myJerseyId,
                speaking = speaking,
                seq = seq,
                audioB64 = audioB64,
                memberUids = latestMemberUids,
              )
            )
          }
        },
        onMicStatusError = { errorMsg ->
          micEnabledState.value = false
          micLevelState.value = 0f
          showToast(errorMsg)
        },
      )
    }

  // Local 30Hz Coach replay buffer in Firebase Cloud mode
  private val localReplayBuffer = mutableListOf<ReplayFrame>()
  private val localReplayLength = MutableStateFlow(0)
  private var recordingJob: Job? = null
  private var replayPlaybackJob: Job? = null
  private var joystickJob: Job? = null
  private var joystickSyncJob: Job? = null
  private var coachDragJob: Job? = null
  private var toastJob: Job? = null

  private var joyVx: Double = 0.0
  private var joyVy: Double = 0.0
  private var isJoystickActive: Boolean = false
  private var lastSeenNotice: String = ""

  private var pendingSyncX: Double = 0.5
  private var pendingSyncY: Double = 0.5
  private var pendingSyncJerseyId: String = ""
  private var pendingSyncHasBall: Boolean = false
  private var pendingBallPickup: Boolean = false

  private val firestoreRoomFlow =
    activeSession
      .flatMapLatest { session ->
        if (session == null || session.second != ConnectionBackend.FIREBASE_CLOUD) {
          flowOf(null)
        } else {
          repository.observeRoom(session.first).catch { error ->
            val firestoreError =
              generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            showToast(firestoreError?.message ?: "Room sync interrupted")
            emit(null)
          }
        }
      }
      .shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

  private val firestorePlayersFlow =
    activeSession
      .flatMapLatest { session ->
        if (session == null || session.second != ConnectionBackend.FIREBASE_CLOUD) {
          flowOf(emptyList())
        } else {
          repository.observePlayers(session.first, currentUserId).catch { error ->
            val firestoreError =
              generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(emptyList())
          }
        }
      }
      .shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

  private val firestoreReplaySyncFlow =
    activeSession.flatMapLatest { session ->
      if (session == null || session.second != ConnectionBackend.FIREBASE_CLOUD) {
        flowOf(null)
      } else {
        repository.observeReplaySync(session.first).catch { error ->
          val firestoreError =
            generateSequence(error) { it.cause }
              .filterIsInstance<FirebaseFirestoreException>()
              .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          emit(null)
        }
      }
    }

  private data class CoreBundle(
    val session: Pair<String, ConnectionBackend>?,
    val room: TacticalRoom?,
    val players: List<RoomPlayer>,
    val replaySync: ReplaySyncFrame?,
    val wsTick: com.example.data.WebSocketTickState?,
  )

  private data class LocalBundle(
    val isCoach: Boolean,
    val myJerseyId: String,
    val ballTapMode: Boolean,
    val arrowDrawMode: Boolean,
    val arrowAnchorJerseyId: String?,
    val freehandDrawMode: Boolean,
    val localArrows: List<TacticalArrow>?,
    val localFreehand: List<TacticalStroke>?,
    val muteAllOverride: Boolean?,
    val localOverride: Triple<String, Double, Double>?,
    val carrierOverride: String?,
    val squadConfigOverride: Pair<SessionTeamMode, Int>?,
    val toast: String?,
  )

  private data class VoiceBundle(
    val micEnabled: Boolean,
    val soundEnabled: Boolean,
    val micLevel: Float,
    val activeSpeakers: List<String>,
  )

  private data class OverrideBundle(
    val posOv: Triple<String, Double, Double>?,
    val carrierOv: String?,
    val arrowsOv: List<TacticalArrow>?,
    val freehandOv: List<TacticalStroke>?,
    val muteAllOv: Boolean?,
    val squadOv: Pair<SessionTeamMode, Int>?,
  )

  private val localOverridesFlow =
    combine(
      localPlayerOverride,
      localBallCarrierOverride,
      localArrowsOverride,
      localFreehandOverride,
      localMuteAllOverride,
      localSquadConfigOverride,
    ) { values ->
      @Suppress("UNCHECKED_CAST")
      OverrideBundle(
        posOv = values[0] as Triple<String, Double, Double>?,
        carrierOv = values[1] as String?,
        arrowsOv = values[2] as List<TacticalArrow>?,
        freehandOv = values[3] as List<TacticalStroke>?,
        muteAllOv = values[4] as Boolean?,
        squadOv = values[5] as Pair<SessionTeamMode, Int>?,
      )
    }

  private val drawModeFlow =
    combine(arrowDrawModeState, arrowAnchorJerseyState, freehandDrawModeState) {
      arrowMode,
      anchor,
      freehandMode ->
      Triple(arrowMode, anchor, freehandMode)
    }

  private val voiceUiFlow =
    combine(micEnabledState, soundEnabledState, micLevelState, activeSpeakersState) { mic, sound, level, speakers ->
      VoiceBundle(mic, sound, level, speakers)
    }

  private val coreFlow =
    combine(
      activeSession,
      firestoreRoomFlow,
      firestorePlayersFlow,
      firestoreReplaySyncFlow,
      wsClient.tickState,
    ) { session, room, players, replaySync, wsTick ->
      CoreBundle(session, room, players, replaySync, wsTick)
    }

  private val localFlow =
    combine(
      isCoachState,
      myJerseyState,
      ballTapModeState,
      drawModeFlow,
      localOverridesFlow,
      toastState,
    ) { values ->
      @Suppress("UNCHECKED_CAST")
      val coach = values[0] as Boolean
      val jersey = values[1] as String
      val ballTap = values[2] as Boolean
      @Suppress("UNCHECKED_CAST")
      val drawMode = values[3] as Triple<Boolean, String?, Boolean>
      val overrides = values[4] as OverrideBundle
      val toast = values[5] as String?
      LocalBundle(
        isCoach = coach,
        myJerseyId = jersey,
        ballTapMode = ballTap,
        arrowDrawMode = drawMode.first,
        arrowAnchorJerseyId = drawMode.second,
        freehandDrawMode = drawMode.third,
        localArrows = overrides.arrowsOv,
        localFreehand = overrides.freehandOv,
        muteAllOverride = overrides.muteAllOv,
        localOverride = overrides.posOv,
        carrierOverride = overrides.carrierOv,
        squadConfigOverride = overrides.squadOv,
        toast = toast,
      )
    }

  val pitchUiState: StateFlow<PitchUiState> =
    combine(coreFlow, localFlow, voiceUiFlow, wsClient.connectionStatus, localReplayLength) {
      core,
      local,
      voice,
      wsStatus,
      localRecLen ->
      val session = core.session
      if (session == null) {
        PitchUiState(inRoom = false)
      } else if (session.second == ConnectionBackend.CUSTOM_WEBSOCKET) {
        val tick = core.wsTick
        if (tick == null) {
          PitchUiState(
            inRoom = true,
            roomPin = session.first,
            backend = ConnectionBackend.CUSTOM_WEBSOCKET,
            isCoach = local.isCoach,
            myJerseyId = local.myJerseyId,
            connectionStatus = wsStatus,
            toastMessage = local.toast,
          )
        } else {
          val squadOv = local.squadConfigOverride
          PitchUiState(
            inRoom = true,
            roomPin = tick.pin.ifBlank { session.first },
            backend = ConnectionBackend.CUSTOM_WEBSOCKET,
            isCoach = tick.isCoach,
            myJerseyId = tick.claimedJerseyId,
            mode = tick.mode,
            teamMode = squadOv?.first ?: tick.teamMode,
            playersPerTeam = squadOv?.second ?: tick.playersPerTeam,
            muteAll = local.muteAllOverride ?: tick.muteAll,
            recording = tick.recording,
            ballX = tick.ballX,
            ballY = tick.ballY,
            players = tick.players,
            arrows = local.localArrows ?: emptyList(),
            arrowDrawMode = local.arrowDrawMode,
            arrowAnchorJerseyId = local.arrowAnchorJerseyId,
            freehandStrokes = local.localFreehand ?: emptyList(),
            freehandDrawMode = local.freehandDrawMode,
            replayLength = tick.replayLength,
            replayIndex = tick.replayIndex,
            replayPlaying = tick.replayPlaying,
            ballTapMode = local.ballTapMode,
            micEnabled = voice.micEnabled,
            soundEnabled = voice.soundEnabled,
            micLevel = voice.micLevel,
            activeSpeakers = voice.activeSpeakers,
            connectionStatus = wsStatus,
            toastMessage = local.toast,
          )
        }
      } else {
        val room = core.room
        val playersMap = core.players.associateBy { it.jerseyId }
        val mode = PitchMode.fromRaw(room?.mode)
        val sync = core.replaySync
        val resolvedTeamMode =
          local.squadConfigOverride?.first ?: SessionTeamMode.fromRaw(room?.teamMode)
        val resolvedPlayersPerTeam =
          local.squadConfigOverride?.second
            ?: FormationPresets.sanitizePlayersPerTeam(
              room?.playersPerTeam?.toInt() ?: FormationPresets.MAX_PLAYERS_PER_TEAM
            )

        val resolvedPlayers =
          if (mode == PitchMode.REPLAY && sync != null && sync.xs.size == 30 && sync.ys.size == 30) {
            buildMap {
              FormationPresets.ALL_JERSEY_IDS.forEachIndexed { idx, id ->
                val base = playersMap[id] ?: RoomPlayer(
                  id = id,
                  jerseyId = id,
                  team = if (id.startsWith("H")) "home" else "away",
                  number = id.drop(1).toLong(),
                )
                put(id, base.copy(x = sync.xs[idx], y = sync.ys[idx]))
              }
            }
          } else {
            playersMap
          }

        val serverCarrier =
          room?.ballCarrierJerseyId
            ?.takeIf { FormationPresets.isJerseyActive(it, resolvedTeamMode, resolvedPlayersPerTeam) }
            .orEmpty()
        val effectiveCarrier =
          if (mode == PitchMode.REPLAY) {
            ""
          } else {
            (local.carrierOverride ?: serverCarrier)
              .takeIf { it.isBlank() || FormationPresets.isJerseyActive(it, resolvedTeamMode, resolvedPlayersPerTeam) }
              .orEmpty()
          }

        val resolvedBallX =
          if (mode == PitchMode.REPLAY && sync != null) sync.ballX else (room?.ballX ?: 0.5)
        val resolvedBallY =
          if (mode == PitchMode.REPLAY && sync != null) sync.ballY else (room?.ballY ?: 0.5)

        val effectiveReplayLen =
          if (local.isCoach && localRecLen > 0) localRecLen
          else (room?.replayCount?.toInt() ?: 0)

        val resolvedArrows = local.localArrows ?: (room?.arrows ?: emptyList())
        val resolvedStrokes = local.localFreehand ?: (room?.freehandStrokes ?: emptyList())
        val resolvedMuteAll = local.muteAllOverride ?: (room?.muteAll ?: false)

        PitchUiState(
          inRoom = true,
          roomPin = session.first,
          backend = ConnectionBackend.FIREBASE_CLOUD,
          isCoach = local.isCoach || (room?.coachUids?.contains(currentUserId) == true),
          myJerseyId = local.myJerseyId,
          mode = mode,
          formation = FormationType.fromRaw(room?.formation),
          fieldZone = FieldZone.fromRaw(room?.fieldZone),
          lineoutSize = LineoutSize.fromRaw(room?.lineoutSize),
          teamMode = resolvedTeamMode,
          playersPerTeam = resolvedPlayersPerTeam,
          muteAll = resolvedMuteAll,
          recording = room?.recording ?: false,
          ballX = resolvedBallX,
          ballY = resolvedBallY,
          ballCarrierJerseyId = effectiveCarrier,
          players = resolvedPlayers,
          arrows = resolvedArrows,
          arrowDrawMode = local.arrowDrawMode,
          arrowAnchorJerseyId = local.arrowAnchorJerseyId,
          freehandStrokes = resolvedStrokes,
          freehandDrawMode = local.freehandDrawMode,
          replayLength = effectiveReplayLen,
          replayIndex = room?.replayIndex?.toInt() ?: 0,
          replayPlaying = room?.replayPlaying ?: false,
          ballTapMode = local.ballTapMode,
          micEnabled = voice.micEnabled,
          soundEnabled = voice.soundEnabled,
          micLevel = voice.micLevel,
          activeSpeakers = voice.activeSpeakers,
          connectionStatus = if (room != null) ConnectionStatus.ONLINE else ConnectionStatus.RECONNECTING,
          localOverride = if (mode == PitchMode.LIVE) local.localOverride else null,
          toastMessage = local.toast,
        )
      }
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.Eagerly,
      initialValue = PitchUiState(),
    )

  init {
    viewModelScope.launch {
      for (payload in voiceUploadChannel) {
        runCatching {
          repository.publishVoiceChunk(
            roomPin = payload.roomPin,
            speakerName = payload.speakerName,
            jerseyId = payload.jerseyId,
            speaking = payload.speaking,
            seq = payload.seq,
            audioB64 = payload.audioB64,
            memberUids = payload.memberUids,
          )
        }
      }
    }

    viewModelScope.launch {
      wsClient.events.collect { event ->
        when (event) {
          is WebSocketEvent.Error -> {
            _lobbyState.update { it.copy(isJoining = false, errorMessage = event.message) }
            showToast(event.message)
          }
          is WebSocketEvent.Notice -> {
            showToast(event.message)
          }
          is WebSocketEvent.Claimed -> {
            myJerseyState.value = event.jerseyId
            if (event.jerseyId == FormationPresets.OBSERVER_JERSEY) forceResetStick()
          }
          is WebSocketEvent.Joined -> {
            _lobbyState.update { it.copy(isJoining = false, errorMessage = null) }
            isCoachState.value = event.state.isCoach
            myJerseyState.value = event.state.claimedJerseyId
            activeSession.value = event.state.pin to ConnectionBackend.CUSTOM_WEBSOCKET
          }
        }
      }
    }

    // Side-effect-free room notice, member list, and jersey ownership sync
    viewModelScope.launch {
      combine(activeSession, firestoreRoomFlow, firestorePlayersFlow) { session, room, players ->
        Triple(session, room, players)
      }.collect { (session, room, players) ->
        if (session == null || session.second != ConnectionBackend.FIREBASE_CLOUD || room == null) {
          return@collect
        }
        if (room.memberUids.isNotEmpty()) {
          latestMemberUids = room.memberUids
        }
        if (room.notice.isNotBlank() && room.notice != lastSeenNotice) {
          lastSeenNotice = room.notice
          showToast(room.notice)
        }
        val resolvedCoach = isCoachState.value || (currentUserId in room.coachUids)
        if (!resolvedCoach && room.muteAll && micEnabledState.value) {
          setMicEnabled(false)
          showToast("Coach muted all players")
        }
        val playersMap = players.associateBy { it.jerseyId }
        val teamMode = SessionTeamMode.fromRaw(room.teamMode)
        val playersPerTeam = FormationPresets.sanitizePlayersPerTeam(room.playersPerTeam.toInt())
        val currentJersey = myJerseyState.value
        if (currentJersey != FormationPresets.OBSERVER_JERSEY) {
          if (!FormationPresets.isJerseyActive(currentJersey, teamMode, playersPerTeam)) {
            myJerseyState.value = FormationPresets.OBSERVER_JERSEY
            forceResetStick()
            localPlayerOverride.value = null
            showToast("Your jersey is hidden for this session (${teamMode.shortLabel}, $playersPerTeam per side)")
            viewModelScope.launch {
              repository.releaseJerseyOnLeave(session.first, currentJersey)
            }
          } else if (playersMap.isNotEmpty()) {
            val currentOwnedDoc = playersMap[currentJersey]
            if (currentOwnedDoc != null && currentOwnedDoc.ownerUid != currentUserId) {
              val ownedOnServer = playersMap.values.firstOrNull {
                it.ownerUid == currentUserId &&
                  FormationPresets.isJerseyActive(it.jerseyId, teamMode, playersPerTeam)
              }?.jerseyId
              myJerseyState.value = ownedOnServer ?: FormationPresets.OBSERVER_JERSEY
              forceResetStick()
            }
          }
        }
      }
    }

    // Observe real-time Firestore squad voice streams whenever user is inside a cloud room
    viewModelScope.launch {
      activeSession
        .flatMapLatest { session ->
          if (session == null || session.second != ConnectionBackend.FIREBASE_CLOUD) {
            flowOf(emptyList())
          } else {
            repository.observeVoiceStreams(session.first, currentUserId).catch { error ->
              val firestoreError =
                generateSequence(error) { it.cause }
                  .filterIsInstance<FirebaseFirestoreException>()
                  .firstOrNull()
              if (firestoreError == null && error is CancellationException) throw error
              emit(emptyList())
            }
          }
        }
        .collect { streams ->
          runCatching { voiceManager?.onRemoteStreamsUpdated(streams, currentUserId) }
          activeSpeakersState.value =
            streams
              .filter { it.speaking }
              .map { stream ->
                val namePart = stream.speakerName.ifBlank {
                  if (stream.jerseyId != FormationPresets.OBSERVER_JERSEY && stream.jerseyId.length >= 2) {
                    val team = FormationPresets.teamLabelForJersey(stream.jerseyId)
                    "$team #${stream.jerseyId.drop(1)}"
                  } else {
                    "Coach"
                  }
                }
                if (stream.speakerUid == currentUserId) "$namePart (You)" else namePart
              }
        }
    }
  }

  fun updatePin(pin: String) {
    _lobbyState.update { it.copy(pinInput = pin, errorMessage = null) }
  }

  fun generateNewPin() {
    _lobbyState.update {
      it.copy(pinInput = FormationPresets.generatePrivatePin(), errorMessage = null)
    }
  }

  fun updatePlayerName(name: String) {
    _lobbyState.update { it.copy(playerNameInput = name.take(14)) }
  }

  fun selectRole(role: UserRole) {
    _lobbyState.update { it.copy(selectedRole = role, errorMessage = null) }
  }

  fun updateCoachPasscode(passcode: String) {
    _lobbyState.update { it.copy(coachPasscodeInput = passcode, errorMessage = null) }
  }

  fun selectBackend(backend: ConnectionBackend) {
    _lobbyState.update { it.copy(backend = backend, errorMessage = null) }
  }

  fun updateWsUrl(url: String) {
    _lobbyState.update { it.copy(wsUrlInput = url, errorMessage = null) }
  }

  fun enterRoom(overridePin: String? = null) {
    val current = _lobbyState.value
    if (current.isJoining) return
    val rawPin = overridePin ?: current.pinInput
    val pin = FormationPresets.sanitizePin(rawPin)
    if (pin.isEmpty()) {
      _lobbyState.update { it.copy(errorMessage = "Please enter an alphanumeric Room PIN.") }
      return
    }
    if (overridePin != null) {
      _lobbyState.update { it.copy(pinInput = pin) }
    }

    if (current.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      if (current.wsUrlInput.isBlank()) {
        _lobbyState.update { it.copy(errorMessage = "Enter the server WebSocket URL (wss://...).") }
        return
      }
      _lobbyState.update { it.copy(isJoining = true, errorMessage = null) }
      wsClient.connect(
        serverUrl = current.wsUrlInput,
        pin = pin,
        role = current.selectedRole,
        passcode = current.coachPasscodeInput,
        playerName = current.playerNameInput,
      )
      return
    }

    _lobbyState.update { it.copy(isJoining = true, errorMessage = null) }
    viewModelScope.launch {
      val res =
        repository.joinOrCreateRoom(
          rawPin = pin,
          role = current.selectedRole,
          coachPasscode = current.coachPasscodeInput,
          rawPlayerName = current.playerNameInput,
        )
      res.fold(
        onSuccess = { joined ->
          localReplayBuffer.clear()
          localReplayLength.value = 0
          localPlayerOverride.value = null
          localBallCarrierOverride.value = null
          localFreehandOverride.value = null
          localMuteAllOverride.value = null
          localSquadConfigOverride.value = null
          freehandDrawModeState.value = false
          mutedBeforePause = false
          drawingUndoStack.clear()
          lastSeenNotice = ""
          isCoachState.value = joined.isCoach
          myJerseyState.value = joined.claimedJerseyId
          activeSession.value = joined.pin to ConnectionBackend.FIREBASE_CLOUD
          _lobbyState.update { it.copy(isJoining = false, errorMessage = null) }
        },
        onFailure = { err ->
          _lobbyState.update {
            it.copy(isJoining = false, errorMessage = err.message ?: "Unable to join room.")
          }
        },
      )
    }
  }

  fun leaveRoom() {
    val session = activeSession.value ?: return
    val jerseyToRelease = myJerseyState.value
    forceResetStick()
    stopRecordingLoop()
    stopReplayLoop()
    voiceManager?.stopAll()
    micEnabledState.value = false
    micLevelState.value = 0f
    activeSpeakersState.value = emptyList()
    localPlayerOverride.value = null
    localBallCarrierOverride.value = null
    localArrowsOverride.value = null
    localFreehandOverride.value = null
    localMuteAllOverride.value = null
    localSquadConfigOverride.value = null
    arrowDrawModeState.value = false
    arrowAnchorJerseyState.value = null
    freehandDrawModeState.value = false
    ballTapModeState.value = false
    mutedBeforePause = false
    drawingUndoStack.clear()
    if (session.second == ConnectionBackend.CUSTOM_WEBSOCKET) {
      wsClient.disconnect()
      activeSession.value = null
    } else {
      activeSession.value = null
      myJerseyState.value = FormationPresets.OBSERVER_JERSEY
      isCoachState.value = false
      viewModelScope.launch {
        withContext(NonCancellable) {
          repository.deleteVoiceStream(session.first)
          repository.releaseJerseyOnLeave(session.first, jerseyToRelease)
        }
      }
    }
  }

  suspend fun cleanupBeforeSignOut() {
    val session = activeSession.value
    val jersey = myJerseyState.value
    forceResetStick()
    stopRecordingLoop()
    stopReplayLoop()
    voiceManager?.stopAll()
    micEnabledState.value = false
    micLevelState.value = 0f
    activeSpeakersState.value = emptyList()
    localArrowsOverride.value = null
    localFreehandOverride.value = null
    localMuteAllOverride.value = null
    arrowDrawModeState.value = false
    arrowAnchorJerseyState.value = null
    freehandDrawModeState.value = false
    mutedBeforePause = false
    drawingUndoStack.clear()
    wsClient.disconnect()
    activeSession.value = null
    if (session != null && session.second == ConnectionBackend.FIREBASE_CLOUD) {
      repository.deleteVoiceStream(session.first)
      repository.releaseJerseyOnLeave(session.first, jersey)
    }
  }

  suspend fun cleanupBeforeDeleteAccount() {
    cleanupBeforeSignOut()
    repository.deleteAllUserData()
  }

  fun selectJersey(targetJerseyId: String) {
    val state = pitchUiState.value
    if (!state.inRoom) return
    val name = _lobbyState.value.playerNameInput

    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      wsClient.sendClaimPlayer(targetJerseyId, name)
      return
    }

    viewModelScope.launch {
      val res =
        repository.claimJersey(
          roomPin = state.roomPin,
          currentJerseyId = state.myJerseyId,
          targetJerseyId = targetJerseyId,
          rawPlayerName = name,
          isCoach = state.isCoach,
        )
      res.fold(
        onSuccess = { claimed ->
          forceResetStick()
          localPlayerOverride.value = null
          myJerseyState.value = claimed
        },
        onFailure = { err ->
          showToast(err.message ?: "Could not switch jersey")
        },
      )
    }
  }

  fun toggleBallTapMode() {
    ballTapModeState.update { next ->
      val turnedOn = !next
      if (turnedOn) {
        arrowDrawModeState.value = false
        arrowAnchorJerseyState.value = null
        freehandDrawModeState.value = false
      }
      turnedOn
    }
  }

  // --- Squad Voice Controls ---

  fun setMicEnabled(enabled: Boolean) {
    val state = pitchUiState.value
    if (!state.inRoom) return
    if (enabled) {
      if (!state.isCoach && state.muteAll) {
        micEnabledState.value = false
        micLevelState.value = 0f
        voiceManager?.stopCapture()
        showToast("Coach muted all players")
        return
      }
      val started = voiceManager?.startCapture() ?: false
      micEnabledState.value = started
      if (started) {
        showToast("Mic ON — squad can hear you")
      }
    } else {
      micEnabledState.value = false
      micLevelState.value = 0f
      voiceManager?.stopCapture()
      if (state.backend == ConnectionBackend.FIREBASE_CLOUD) {
        val speakerName =
          _lobbyState.value.playerNameInput.ifBlank { initialDisplayName.substringBefore(" ") }
        val seq = voiceSeq.incrementAndGet()
        viewModelScope.launch {
          repository.publishVoiceChunk(
            roomPin = state.roomPin,
            speakerName = speakerName,
            jerseyId = state.myJerseyId,
            speaking = false,
            seq = seq,
            audioB64 = "",
            memberUids = latestMemberUids,
          )
        }
      }
    }
  }

  fun toggleSoundEnabled() {
    val next = !soundEnabledState.value
    soundEnabledState.value = next
    voiceManager?.setSoundEnabled(next)
    showToast(if (next) "Squad Sound ON" else "Squad Sound Muted")
  }

  fun notifyMicPermissionDenied(message: String) {
    micEnabledState.value = false
    micLevelState.value = 0f
    showToast(message)
  }

  // --- Coach Tap-to-Draw Tactical Arrows & Freehand Pen ---

  fun toggleArrowDrawMode() {
    val state = pitchUiState.value
    if (!state.isCoach) return
    val next = !arrowDrawModeState.value
    arrowDrawModeState.value = next
    arrowAnchorJerseyState.value = null
    if (next) {
      freehandDrawModeState.value = false
      ballTapModeState.value = false
      showToast("Arrows ON — tap or drag on the field to draw running lines")
    }
  }

  fun toggleFreehandDrawMode() {
    val state = pitchUiState.value
    if (!state.isCoach || state.mode == PitchMode.REPLAY) return
    val next = !freehandDrawModeState.value
    freehandDrawModeState.value = next
    if (next) {
      arrowDrawModeState.value = false
      arrowAnchorJerseyState.value = null
      ballTapModeState.value = false
      showToast("Freehand Pen ON — draw directly on the field")
    }
  }

  fun onCoachArrowFieldTap(nx: Double, ny: Double, tappedJerseyId: String?) {
    val state = pitchUiState.value
    if (!state.isCoach || !arrowDrawModeState.value || state.mode == PitchMode.REPLAY) return

    val currentAnchor = arrowAnchorJerseyState.value
    if (tappedJerseyId != null &&
      FormationPresets.isJerseyActive(tappedJerseyId, state.teamMode, state.playersPerTeam)
    ) {
      if (currentAnchor == null) {
        arrowAnchorJerseyState.value = tappedJerseyId
        val label =
          "${FormationPresets.teamLabelForJersey(tappedJerseyId)} #${tappedJerseyId.drop(1)}"
        showToast("$label selected — tap destination on field")
        return
      } else if (currentAnchor == tappedJerseyId) {
        arrowAnchorJerseyState.value = null
        return
      }
    }

    val activePlayers =
      state.players.filterKeys {
        FormationPresets.isJerseyActive(it, state.teamMode, state.playersPerTeam)
      }
    val anchorId = currentAnchor
    val originPlayer =
      if (anchorId != null) {
        activePlayers[anchorId]
      } else {
        FormationPresets.findNearestPlayer(activePlayers, nx, ny)
      } ?: return

    arrowAnchorJerseyState.value = null
    val dist = kotlin.math.hypot(nx - originPlayer.x, ny - originPlayer.y)
    if (dist < 0.015) return

    appendAndSaveArrow(
      TacticalArrow(
        id = "AR${System.currentTimeMillis()}_${state.arrows.size}",
        startX = originPlayer.x,
        startY = originPlayer.y,
        endX = nx,
        endY = ny,
        team = originPlayer.team,
        jerseyId = originPlayer.jerseyId,
      )
    )
  }

  fun createCustomArrow(
    startX: Double,
    startY: Double,
    endX: Double,
    endY: Double,
    startJerseyId: String?,
  ) {
    val state = pitchUiState.value
    if (!state.isCoach || state.mode == PitchMode.REPLAY) return
    arrowAnchorJerseyState.value = null
    if (kotlin.math.hypot(endX - startX, endY - startY) < 0.015) return
    val originPlayer = startJerseyId?.let { state.players[it] }
    val sx = originPlayer?.x ?: startX
    val sy = originPlayer?.y ?: startY
    val team =
      when {
        originPlayer != null -> originPlayer.team
        startJerseyId?.startsWith("H") == true -> "home"
        startJerseyId?.startsWith("A") == true -> "away"
        else -> "coach"
      }
    appendAndSaveArrow(
      TacticalArrow(
        id = "AR${System.currentTimeMillis()}_${state.arrows.size}",
        startX = sx,
        startY = sy,
        endX = endX,
        endY = endY,
        team = team,
        jerseyId = originPlayer?.jerseyId ?: "",
      )
    )
  }

  private fun appendAndSaveArrow(newArrow: TacticalArrow) {
    val state = pitchUiState.value
    val updated = (state.arrows + FormationPresets.sanitizeArrow(newArrow)).takeLast(30)
    drawingUndoStack.addLast(false)
    localArrowsOverride.value = updated
    if (state.backend == ConnectionBackend.FIREBASE_CLOUD) {
      viewModelScope.launch {
        repository
          .saveArrows(state.roomPin, updated)
          .onSuccess { localArrowsOverride.value = null }
          .onFailure { err ->
            localArrowsOverride.value = null
            showToast(err.message ?: "Could not save tactical arrow")
          }
      }
    }
  }

  fun addFreehandStroke(points: List<Pair<Double, Double>>, colorKey: String = "yellow") {
    val state = pitchUiState.value
    if (!state.isCoach || state.mode == PitchMode.REPLAY) return
    val raw =
      TacticalStroke(
        id = "ST${System.currentTimeMillis()}_${state.freehandStrokes.size}",
        pointsX = points.map { it.first },
        pointsY = points.map { it.second },
        colorKey = colorKey,
      )
    val clean = FormationPresets.sanitizeStroke(raw) ?: return
    drawingUndoStack.addLast(true)
    val updated =
      (state.freehandStrokes + clean).takeLast(FormationPresets.MAX_FREEHAND_STROKES)
    localFreehandOverride.value = updated
    if (state.backend == ConnectionBackend.FIREBASE_CLOUD) {
      viewModelScope.launch {
        repository
          .saveFreehandStrokes(state.roomPin, updated)
          .onSuccess { localFreehandOverride.value = null }
          .onFailure { err ->
            localFreehandOverride.value = null
            showToast(err.message ?: "Could not save freehand drawing")
          }
      }
    }
  }

  fun undoLastDrawing() {
    val state = pitchUiState.value
    if (!state.isCoach) return
    val undoStroke =
      if (drawingUndoStack.isNotEmpty()) {
        val lastIsStroke = drawingUndoStack.removeLast()
        if (lastIsStroke && state.freehandStrokes.isNotEmpty()) true
        else if (!lastIsStroke && state.arrows.isNotEmpty()) false
        else state.freehandStrokes.isNotEmpty()
      } else {
        state.freehandStrokes.isNotEmpty() &&
          (state.freehandDrawMode || state.arrows.isEmpty())
      }

    if (undoStroke && state.freehandStrokes.isNotEmpty()) {
      val updated = state.freehandStrokes.dropLast(1)
      localFreehandOverride.value = updated
      if (state.backend == ConnectionBackend.FIREBASE_CLOUD) {
        viewModelScope.launch {
          repository.saveFreehandStrokes(state.roomPin, updated).also {
            localFreehandOverride.value = null
          }
        }
      }
    } else if (state.arrows.isNotEmpty()) {
      val updated = state.arrows.dropLast(1)
      localArrowsOverride.value = updated
      if (state.backend == ConnectionBackend.FIREBASE_CLOUD) {
        viewModelScope.launch {
          repository.saveArrows(state.roomPin, updated).also {
            localArrowsOverride.value = null
          }
        }
      }
    }
  }

  fun clearDrawings() {
    val state = pitchUiState.value
    if (!state.isCoach) return
    drawingUndoStack.clear()
    arrowAnchorJerseyState.value = null
    localArrowsOverride.value = emptyList()
    localFreehandOverride.value = emptyList()
    if (state.backend == ConnectionBackend.FIREBASE_CLOUD) {
      viewModelScope.launch {
        repository.clearDrawings(state.roomPin).also {
          localArrowsOverride.value = null
          localFreehandOverride.value = null
        }
      }
    }
  }

  fun moveBall(nx: Double, ny: Double) {
    val state = pitchUiState.value
    if (!state.inRoom || state.mode == PitchMode.REPLAY) return
    val isCurrentCarrier =
      state.myJerseyId != FormationPresets.OBSERVER_JERSEY &&
        state.myJerseyId == state.ballCarrierJerseyId
    if (!state.isCoach) {
      if (state.myJerseyId == FormationPresets.OBSERVER_JERSEY || state.mode != PitchMode.LIVE) return
      if (state.ballCarrierJerseyId.isNotBlank() && !isCurrentCarrier) {
        onBlockedBallTap(state.ballCarrierJerseyId)
        return
      }
    }
    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      wsClient.sendMoveBall(nx, ny)
      return
    }
    localBallCarrierOverride.value = ""
    viewModelScope.launch {
      repository.moveBall(state.roomPin, nx, ny, carrierJerseyId = "")
      localBallCarrierOverride.value = null
    }
  }

  fun passBallToPlayer(targetJerseyId: String) {
    val state = pitchUiState.value
    if (!state.inRoom || state.mode == PitchMode.REPLAY) return
    if (!FormationPresets.isJerseyActive(targetJerseyId, state.teamMode, state.playersPerTeam)) return
    val isCurrentCarrier =
      state.myJerseyId != FormationPresets.OBSERVER_JERSEY &&
        state.myJerseyId == state.ballCarrierJerseyId
    if (!state.isCoach) {
      if (state.myJerseyId == FormationPresets.OBSERVER_JERSEY || state.mode != PitchMode.LIVE) return
      if (state.ballCarrierJerseyId.isNotBlank() && !isCurrentCarrier) {
        onBlockedBallTap(state.ballCarrierJerseyId)
        return
      }
    }

    val ov = state.localOverride
    val targetPlayer = state.players[targetJerseyId]
    val px = if (ov != null && ov.first == targetJerseyId) ov.second else (targetPlayer?.x ?: 0.5)
    val py = if (ov != null && ov.first == targetJerseyId) ov.third else (targetPlayer?.y ?: 0.5)
    val (bx, by) = FormationPresets.carriedBallOffset(targetJerseyId, px, py)

    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      wsClient.sendMoveBall(bx, by)
      return
    }
    localBallCarrierOverride.value = targetJerseyId
    viewModelScope.launch {
      repository.moveBall(state.roomPin, bx, by, carrierJerseyId = targetJerseyId)
      localBallCarrierOverride.value = null
    }
  }

  fun onBlockedBallTap(carrierJerseyId: String) {
    val team = FormationPresets.teamLabelForJersey(carrierJerseyId)
    showToast("$team #${carrierJerseyId.drop(1)} currently has the ball")
  }

  fun coachDragPlayer(jerseyId: String, nx: Double, ny: Double) {
    val state = pitchUiState.value
    if (!state.inRoom || !state.isCoach || state.mode == PitchMode.REPLAY) return
    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      wsClient.sendCoachDragPlayer(jerseyId, nx, ny)
      if (jerseyId == state.ballCarrierJerseyId) {
        val (bx, by) = FormationPresets.carriedBallOffset(jerseyId, nx, ny)
        wsClient.sendMoveBall(bx, by)
      }
      return
    }
    val isCarrier = jerseyId == state.ballCarrierJerseyId
    coachDragJob?.cancel()
    coachDragJob =
      viewModelScope.launch {
        repository.updatePlayerPositionWithBall(
          roomPin = state.roomPin,
          jerseyId = jerseyId,
          x = nx,
          y = ny,
          updateBall = isCarrier,
          carrierJerseyId = null,
        )
      }
  }

  fun updateJoystick(vx: Double, vy: Double, active: Boolean) {
    val state = pitchUiState.value
    if (!state.inRoom || state.myJerseyId == FormationPresets.OBSERVER_JERSEY || state.mode != PitchMode.LIVE) {
      if (isJoystickActive) forceResetStick()
      return
    }
    val mag = kotlin.math.hypot(vx, vy)
    val scale = if (mag > 1.0) 1.0 / mag else 1.0
    joyVx = vx * scale
    joyVy = vy * scale
    isJoystickActive = active

    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      if (active) {
        startWebSocketJoystickLoop()
      } else {
        joystickJob?.cancel()
        joystickJob = null
        wsClient.sendInput(0.0, 0.0)
      }
      return
    }

    if (active) {
      startCloudJoystickLoop(state.roomPin, state.myJerseyId)
    } else {
      joystickJob?.cancel()
      joystickJob = null
      joystickSyncJob?.cancel()
      joystickSyncJob = null
      val finalOverride = localPlayerOverride.value
      val isCarrier = state.ballCarrierJerseyId == state.myJerseyId
      if (finalOverride != null && finalOverride.first == state.myJerseyId) {
        viewModelScope.launch {
          repository.updatePlayerPositionWithBall(
            roomPin = state.roomPin,
            jerseyId = finalOverride.first,
            x = finalOverride.second,
            y = finalOverride.third,
            updateBall = isCarrier,
            carrierJerseyId = if (isCarrier) state.myJerseyId else null,
          )
          if (!isJoystickActive && localPlayerOverride.value == finalOverride) {
            localPlayerOverride.value = null
            localBallCarrierOverride.value = null
          }
        }
      }
    }
  }

  fun forceResetStick() {
    val wasActive = isJoystickActive || joyVx != 0.0 || joyVy != 0.0
    isJoystickActive = false
    joyVx = 0.0
    joyVy = 0.0
    joystickJob?.cancel()
    joystickJob = null
    joystickSyncJob?.cancel()
    joystickSyncJob = null

    val state = pitchUiState.value
    if (wasActive && state.inRoom) {
      if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
        wsClient.sendInput(0.0, 0.0)
      } else {
        val ov = localPlayerOverride.value
        val isCarrier = state.ballCarrierJerseyId == state.myJerseyId
        if (ov != null) {
          viewModelScope.launch {
            repository.updatePlayerPositionWithBall(
              roomPin = state.roomPin,
              jerseyId = ov.first,
              x = ov.second,
              y = ov.third,
              updateBall = isCarrier,
              carrierJerseyId = if (isCarrier) state.myJerseyId else null,
            )
            if (!isJoystickActive && localPlayerOverride.value == ov) {
              localPlayerOverride.value = null
              localBallCarrierOverride.value = null
            }
          }
        }
      }
    }
  }

  private fun startWebSocketJoystickLoop() {
    if (joystickJob?.isActive == true) return
    joystickJob =
      viewModelScope.launch {
        while (isJoystickActive) {
          wsClient.sendInput(joyVx, joyVy)
          delay(33L)
        }
      }
  }

  private fun startCloudJoystickLoop(pin: String, jerseyId: String) {
    if (joystickJob?.isActive != true) {
      joystickJob =
        viewModelScope.launch {
          val startPlayer = pitchUiState.value.players[jerseyId]
          var curX =
            localPlayerOverride.value?.takeIf { it.first == jerseyId }?.second
              ?: (startPlayer?.x ?: 0.5)
          var curY =
            localPlayerOverride.value?.takeIf { it.first == jerseyId }?.third
              ?: (startPlayer?.y ?: 0.5)
          var lastNanos = System.nanoTime()

          while (isJoystickActive) {
            delay(16L)
            if (!isJoystickActive) break
            val liveState = pitchUiState.value
            if (liveState.mode != PitchMode.LIVE) {
              forceResetStick()
              break
            }
            val nowNanos = System.nanoTime()
            val dt = ((nowNanos - lastNanos) / 1_000_000_000.0).coerceIn(0.001, 0.05)
            lastNanos = nowNanos

            curX = FormationPresets.clampX(curX + joyVx * FormationPresets.PLAYER_SPEED_X * dt)
            curY = FormationPresets.clampY(curY + joyVy * FormationPresets.PLAYER_SPEED_Y * dt)
            localPlayerOverride.value = Triple(jerseyId, curX, curY)

            val alreadyCarrier = liveState.ballCarrierJerseyId == jerseyId
            val pickedUpLoose =
              liveState.ballCarrierJerseyId.isBlank() &&
                kotlin.math.hypot(curX - liveState.ballX, curY - liveState.ballY) <= 0.032
            if (pickedUpLoose) {
              localBallCarrierOverride.value = jerseyId
              pendingBallPickup = true
            }
            pendingSyncX = curX
            pendingSyncY = curY
            pendingSyncJerseyId = jerseyId
            pendingSyncHasBall = alreadyCarrier || pickedUpLoose
          }
        }
    }

    if (joystickSyncJob?.isActive != true) {
      joystickSyncJob =
        viewModelScope.launch {
          var elapsedMs = 0L
          while (isJoystickActive) {
            if (pendingBallPickup || elapsedMs >= 85L) {
              val sx = pendingSyncX
              val sy = pendingSyncY
              val sj = pendingSyncJerseyId
              val pickup = pendingBallPickup
              val withBall = pendingSyncHasBall || pickup
              pendingBallPickup = false
              elapsedMs = 0L
              if (sj in FormationPresets.ALL_JERSEY_IDS) {
                repository.updatePlayerPositionWithBall(
                  roomPin = pin,
                  jerseyId = sj,
                  x = sx,
                  y = sy,
                  updateBall = withBall,
                  carrierJerseyId = if (pickup) sj else null,
                )
                if (pickup) {
                  localBallCarrierOverride.value = null
                }
              }
            }
            delay(20L)
            elapsedMs += 20L
          }
        }
    }
  }

  // --- Coach Controls ---

  fun togglePause() {
    val state = pitchUiState.value
    if (!state.isCoach || state.mode == PitchMode.REPLAY) return
    val pausing = state.mode == PitchMode.LIVE
    if (pausing) {
      mutedBeforePause = state.muteAll
      freehandDrawModeState.value = true
      arrowDrawModeState.value = false
      arrowAnchorJerseyState.value = null
      ballTapModeState.value = false
      localMuteAllOverride.value = true
      showToast("PAUSED — Players muted • Draw on field to point out issues")
      if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
        wsClient.sendCoachCmd("TOGGLE_PAUSE")
        return
      }
      viewModelScope.launch {
        repository
          .updateCoachRoomState(
            state.roomPin,
            mapOf(
              "mode" to PitchMode.PAUSED.name,
              "muteAll" to true,
              "notice" to "Coach paused play • All players muted",
            ),
          )
          .also { localMuteAllOverride.value = null }
      }
    } else {
      val restoreMute = mutedBeforePause
      mutedBeforePause = false
      freehandDrawModeState.value = false
      localMuteAllOverride.value = restoreMute
      if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
        wsClient.sendCoachCmd("TOGGLE_PAUSE")
        return
      }
      viewModelScope.launch {
        repository
          .updateCoachRoomState(
            state.roomPin,
            mapOf(
              "mode" to PitchMode.LIVE.name,
              "muteAll" to restoreMute,
              "notice" to
                if (restoreMute) "Play resumed (Players muted)"
                else "Play resumed • Players unmuted",
            ),
          )
          .also { localMuteAllOverride.value = null }
      }
    }
  }

  fun toggleMuteAll() {
    val state = pitchUiState.value
    if (!state.isCoach || !state.inRoom) return
    val nextMute = !state.muteAll
    mutedBeforePause = nextMute
    localMuteAllOverride.value = nextMute
    showToast(
      if (nextMute) "All players muted — only Coach can talk"
      else "Players unmuted"
    )
    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      return
    }
    viewModelScope.launch {
      repository
        .updateCoachRoomState(
          state.roomPin,
          mapOf(
            "muteAll" to nextMute,
            "notice" to
              if (nextMute) "Coach muted all players"
              else "Coach unmuted players",
          ),
        )
        .also { localMuteAllOverride.value = null }
        .onFailure { err ->
          showToast(err.message ?: "Unable to update Mute All")
        }
    }
  }

  fun toggleRecord() {
    val state = pitchUiState.value
    if (!state.isCoach) return
    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      wsClient.sendCoachCmd("TOGGLE_RECORD")
      return
    }
    val nextRec = !state.recording
    viewModelScope.launch {
      if (nextRec) {
        stopReplayLoop()
        localReplayBuffer.clear()
        localReplayLength.value = 0
        repository.updateCoachRoomState(
          state.roomPin,
          mapOf(
            "recording" to true,
            "mode" to PitchMode.LIVE.name,
            "replayCount" to 0L,
            "replayIndex" to 0L,
            "replayPlaying" to false,
          ),
        )
        startRecordingLoop(state.roomPin)
      } else {
        stopRecordingLoop()
        repository.updateCoachRoomState(
          state.roomPin,
          mapOf("recording" to false, "replayCount" to localReplayBuffer.size.toLong()),
        )
      }
    }
  }

  fun toggleReplayMode() {
    val state = pitchUiState.value
    if (!state.isCoach) return
    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      wsClient.sendCoachCmd("TOGGLE_REPLAY")
      return
    }
    if (state.mode == PitchMode.REPLAY) {
      stopReplayLoop()
      viewModelScope.launch {
        repository.updateCoachRoomState(
          state.roomPin,
          mapOf("mode" to PitchMode.LIVE.name, "replayPlaying" to false),
        )
      }
    } else if (localReplayBuffer.isNotEmpty()) {
      stopRecordingLoop()
      val lastIdx = localReplayBuffer.lastIndex
      val frame = localReplayBuffer[lastIdx]
      viewModelScope.launch {
        repository.pushReplayFrame(
          roomPin = state.roomPin,
          frameIndex = lastIdx,
          totalFrames = localReplayBuffer.size,
          playing = false,
          frame = frame,
        )
      }
    } else {
      showToast("Record a play first before entering Replay.")
    }
  }

  fun toggleReplayPlay() {
    val state = pitchUiState.value
    if (!state.isCoach || state.mode != PitchMode.REPLAY) return
    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      wsClient.sendCoachCmd("TOGGLE_REPLAY_PLAY")
      return
    }
    if (localReplayBuffer.isEmpty()) return
    if (state.replayPlaying) {
      stopReplayLoop()
      val frame = localReplayBuffer.getOrNull(state.replayIndex.coerceIn(0, localReplayBuffer.lastIndex)) ?: return
      val idx = state.replayIndex.coerceIn(0, localReplayBuffer.lastIndex)
      viewModelScope.launch {
        repository.pushReplayFrame(
          roomPin = state.roomPin,
          frameIndex = idx,
          totalFrames = localReplayBuffer.size,
          playing = false,
          frame = frame,
        )
      }
    } else {
      val startIdx =
        if (state.replayIndex >= localReplayBuffer.lastIndex) 0 else state.replayIndex.coerceAtLeast(0)
      startReplayPlaybackLoop(state.roomPin, startIdx)
    }
  }

  fun scrubReplay(frame: Int) {
    val state = pitchUiState.value
    if (!state.isCoach) return
    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      wsClient.sendCoachCmd("SCRUB_REPLAY", frame = frame)
      return
    }
    if (localReplayBuffer.isEmpty()) return
    stopRecordingLoop()
    stopReplayLoop()
    val idx = frame.coerceIn(0, localReplayBuffer.lastIndex)
    val target = localReplayBuffer.getOrNull(idx) ?: return
    viewModelScope.launch {
      repository.pushReplayFrame(
        roomPin = state.roomPin,
        frameIndex = idx,
        totalFrames = localReplayBuffer.size,
        playing = false,
        frame = target,
      )
    }
  }

  fun setSessionSquadConfig(teamMode: SessionTeamMode, playersPerTeam: Int) {
    val state = pitchUiState.value
    if (!state.isCoach || !state.inRoom) return
    val safeCount = FormationPresets.sanitizePlayersPerTeam(playersPerTeam)
    arrowAnchorJerseyState.value = null
    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      localSquadConfigOverride.value = teamMode to safeCount
      showToast(
        if (teamMode == SessionTeamMode.ONE_TEAM) "1 Team Only • $safeCount Light Blue players"
        else "2 Teams • ${safeCount}v${safeCount}"
      )
      return
    }
    localSquadConfigOverride.value = teamMode to safeCount
    viewModelScope.launch {
      repository
        .setSessionSquadConfig(
          roomPin = state.roomPin,
          teamMode = teamMode,
          playersPerTeam = safeCount,
          currentBallCarrierJerseyId = state.ballCarrierJerseyId,
        )
        .also { localSquadConfigOverride.value = null }
        .onFailure { err ->
          showToast(err.message ?: "Unable to update team setup")
        }
    }
  }

  fun setFormation(
    formation: FormationType,
    zone: FieldZone,
    lineoutSize: LineoutSize = LineoutSize.SEVEN_MAN,
  ) {
    val state = pitchUiState.value
    if (!state.isCoach) return
    if (state.backend == ConnectionBackend.CUSTOM_WEBSOCKET) {
      val wsMapped =
        when (formation) {
          FormationType.KICKOFF -> FormationType.KICKOFF
          FormationType.CENTER_SCRUM, FormationType.LEFT_SCRUM, FormationType.RIGHT_SCRUM ->
            FormationType.CENTER_SCRUM
          FormationType.LEFT_LINEOUT, FormationType.RIGHT_LINEOUT -> FormationType.LEFT_LINEOUT
        }
      wsClient.sendCoachCmd("SET_FORMATION", formation = wsMapped)
      return
    }
    stopRecordingLoop()
    stopReplayLoop()
    localReplayBuffer.clear()
    localReplayLength.value = 0
    localPlayerOverride.value = null
    localBallCarrierOverride.value = null
    localArrowsOverride.value = emptyList()
    localFreehandOverride.value = emptyList()
    arrowAnchorJerseyState.value = null
    drawingUndoStack.clear()
    viewModelScope.launch {
      repository.setFormation(state.roomPin, formation, zone, lineoutSize).also {
        localArrowsOverride.value = null
        localFreehandOverride.value = null
      }.onFailure { err ->
        showToast(err.message ?: "Unable to update tactical setup")
      }
    }
  }

  private fun startRecordingLoop(pin: String) {
    recordingJob?.cancel()
    recordingJob =
      viewModelScope.launch {
        while (true) {
          val state = pitchUiState.value
          if (!state.inRoom || state.roomPin != pin) break
          if (state.mode == PitchMode.LIVE) {
            if (localReplayBuffer.size >= FormationPresets.MAX_REPLAY_FRAMES) {
              repository.updateCoachRoomState(
                pin,
                mapOf("recording" to false, "replayCount" to localReplayBuffer.size.toLong()),
              )
              showToast("Max 3-minute replay buffer reached.")
              break
            }
            val xs = ArrayList<Double>(30)
            val ys = ArrayList<Double>(30)
            val ov = state.localOverride
            for (id in FormationPresets.ALL_JERSEY_IDS) {
              val p = state.players[id]
              if (ov != null && ov.first == id) {
                xs.add(ov.second)
                ys.add(ov.third)
              } else {
                xs.add(p?.x ?: 0.5)
                ys.add(p?.y ?: 0.5)
              }
            }
            val carrierId = state.ballCarrierJerseyId
            val (recBx, recBy) =
              if (carrierId.isNotBlank()) {
                val idx = FormationPresets.ALL_JERSEY_IDS.indexOf(carrierId)
                if (idx >= 0) {
                  FormationPresets.carriedBallOffset(carrierId, xs[idx], ys[idx])
                } else {
                  state.ballX to state.ballY
                }
              } else {
                state.ballX to state.ballY
              }
            localReplayBuffer.add(ReplayFrame(xs = xs, ys = ys, ballX = recBx, ballY = recBy))
            localReplayLength.value = localReplayBuffer.size
          }
          delay(33L)
        }
      }
  }

  private fun stopRecordingLoop() {
    recordingJob?.cancel()
    recordingJob = null
  }

  private fun startReplayPlaybackLoop(pin: String, startIndex: Int) {
    replayPlaybackJob?.cancel()
    val snapshot = localReplayBuffer.toList()
    if (snapshot.isEmpty()) return
    replayPlaybackJob =
      viewModelScope.launch {
        var idx = startIndex.coerceIn(0, snapshot.lastIndex)
        while (idx <= snapshot.lastIndex) {
          val frame = snapshot.getOrNull(idx) ?: break
          val isLast = idx >= snapshot.lastIndex
          repository.pushReplayFrame(
            roomPin = pin,
            frameIndex = idx,
            totalFrames = snapshot.size,
            playing = !isLast,
            frame = frame,
          )
          if (isLast) break
          idx = (idx + 3).coerceAtMost(snapshot.lastIndex)
          delay(100L)
        }
      }
  }

  private fun stopReplayLoop() {
    replayPlaybackJob?.cancel()
    replayPlaybackJob = null
  }

  private fun showToast(message: String) {
    toastState.value = message
    toastJob?.cancel()
    toastJob =
      viewModelScope.launch {
        delay(2800L)
        toastState.value = null
      }
  }

  override fun onCleared() {
    super.onCleared()
    stopRecordingLoop()
    stopReplayLoop()
    joystickJob?.cancel()
    joystickSyncJob?.cancel()
    coachDragJob?.cancel()
    voiceUploadChannel.close()
    voiceManager?.shutdown()
    wsClient.disconnect()
  }

  private companion object {
    const val TAG = "TacticalViewModel"
  }
}
