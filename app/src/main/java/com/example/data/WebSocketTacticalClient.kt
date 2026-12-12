package com.example.data

import android.util.Log
import com.example.model.ConnectionStatus
import com.example.model.FormationPresets
import com.example.model.FormationType
import com.example.model.PitchMode
import com.example.model.RoomPlayer
import com.example.model.SessionTeamMode
import com.example.model.UserRole
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

data class WebSocketTickState(
  val pin: String = "",
  val isCoach: Boolean = false,
  val claimedJerseyId: String = FormationPresets.OBSERVER_JERSEY,
  val mode: PitchMode = PitchMode.LIVE,
  val teamMode: SessionTeamMode = SessionTeamMode.TWO_TEAMS,
  val playersPerTeam: Int = FormationPresets.MAX_PLAYERS_PER_TEAM,
  val muteAll: Boolean = false,
  val recording: Boolean = false,
  val ballX: Double = 0.5,
  val ballY: Double = 0.5,
  val players: Map<String, RoomPlayer> = emptyMap(),
  val replayLength: Int = 0,
  val replayIndex: Int = 0,
  val replayPlaying: Boolean = false,
)

sealed interface WebSocketEvent {
  data class Joined(val state: WebSocketTickState) : WebSocketEvent

  data class Claimed(val jerseyId: String) : WebSocketEvent

  data class Notice(val message: String) : WebSocketEvent

  data class Error(val message: String) : WebSocketEvent
}

class WebSocketTacticalClient {
  private val client =
    OkHttpClient.Builder()
      .pingInterval(20, TimeUnit.SECONDS)
      .connectTimeout(10, TimeUnit.SECONDS)
      .build()

  private var webSocket: WebSocket? = null

  private val _connectionStatus = MutableStateFlow(ConnectionStatus.OFFLINE)
  val connectionStatus = _connectionStatus.asStateFlow()

  private val _tickState = MutableStateFlow<WebSocketTickState?>(null)
  val tickState = _tickState.asStateFlow()

  private val _events = MutableSharedFlow<WebSocketEvent>(extraBufferCapacity = 16)
  val events = _events.asSharedFlow()

  fun connect(
    serverUrl: String,
    pin: String,
    role: UserRole,
    passcode: String,
    playerName: String,
    preferredJerseyId: String? = null,
  ) {
    disconnect()
    val cleanUrl = serverUrl.trim().let { url ->
      when {
        url.startsWith("https://") -> "wss://" + url.removePrefix("https://")
        url.startsWith("http://") -> "ws://" + url.removePrefix("http://")
        url.startsWith("wss://") || url.startsWith("ws://") -> url
        else -> "wss://$url"
      }
    }

    _connectionStatus.value = ConnectionStatus.RECONNECTING
    val request =
      try {
        Request.Builder().url(cleanUrl).build()
      } catch (e: Exception) {
        _connectionStatus.value = ConnectionStatus.OFFLINE
        _events.tryEmit(WebSocketEvent.Error("Invalid WebSocket URL: ${e.message}"))
        return
      }

    webSocket =
      client.newWebSocket(
        request,
        object : WebSocketListener() {
          override fun onOpen(webSocket: WebSocket, response: Response) {
            _connectionStatus.value = ConnectionStatus.ONLINE
            val joinPayload =
              JSONObject().apply {
                put("type", "JOIN_ROOM")
                put("pin", pin)
                put("role", if (role == UserRole.COACH) "COACH" else "PLAYER")
                put("passcode", passcode)
                put("playerName", playerName)
                if (!preferredJerseyId.isNullOrBlank() && preferredJerseyId != FormationPresets.OBSERVER_JERSEY) {
                  put("preferredPlayerId", preferredJerseyId)
                }
              }
            webSocket.send(joinPayload.toString())
          }

          override fun onMessage(webSocket: WebSocket, text: String) {
            try {
              val msg = JSONObject(text)
              when (msg.optString("type")) {
                "ERROR" -> {
                  _events.tryEmit(WebSocketEvent.Error(msg.optString("message", "Connection error")))
                }
                "NOTICE" -> {
                  _events.tryEmit(WebSocketEvent.Notice(msg.optString("message", "")))
                }
                "CLAIMED" -> {
                  val pid = msg.optString("playerId", FormationPresets.OBSERVER_JERSEY)
                  _tickState.value = _tickState.value?.copy(claimedJerseyId = pid)
                  _events.tryEmit(WebSocketEvent.Claimed(pid))
                }
                "JOINED" -> {
                  val stateObj = msg.optJSONObject("state") ?: return
                  val parsed = parseState(
                    pin = msg.optString("pin", pin),
                    isCoach = msg.optBoolean("isCoach", false),
                    claimed = msg.optString("claimedPlayerId", FormationPresets.OBSERVER_JERSEY),
                    stateObj = stateObj,
                    replayLength = msg.optInt("replayLength", 0),
                    replayIndex = msg.optInt("replayIndex", 0),
                    replayPlaying = msg.optBoolean("replayPlaying", false),
                  )
                  _tickState.value = parsed
                  _events.tryEmit(WebSocketEvent.Joined(parsed))
                }
                "TICK" -> {
                  val prev = _tickState.value ?: return
                  val stateObj = msg.optJSONObject("state") ?: return
                  _tickState.value = parseState(
                    pin = prev.pin,
                    isCoach = prev.isCoach,
                    claimed = prev.claimedJerseyId,
                    stateObj = stateObj,
                    replayLength = msg.optInt("replayLength", 0),
                    replayIndex = msg.optInt("replayIndex", 0),
                    replayPlaying = msg.optBoolean("replayPlaying", false),
                  )
                }
              }
            } catch (e: Exception) {
              Log.w("WebSocketClient", "Failed to parse message", e)
            }
          }

          override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            _connectionStatus.value = ConnectionStatus.OFFLINE
            _events.tryEmit(WebSocketEvent.Error(t.localizedMessage ?: "WebSocket connection failed"))
          }

          override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            _connectionStatus.value = ConnectionStatus.OFFLINE
          }
        },
      )
  }

  private fun parseState(
    pin: String,
    isCoach: Boolean,
    claimed: String,
    stateObj: JSONObject,
    replayLength: Int,
    replayIndex: Int,
    replayPlaying: Boolean,
  ): WebSocketTickState {
    val playersObj = stateObj.optJSONObject("players")
    val playersMap = mutableMapOf<String, RoomPlayer>()
    if (playersObj != null) {
      val keys = playersObj.keys()
      while (keys.hasNext()) {
        val id = keys.next()
        val p = playersObj.optJSONObject(id) ?: continue
        val connected = p.optBoolean("connected", false)
        playersMap[id] =
          RoomPlayer(
            id = id,
            jerseyId = id,
            team = p.optString("team", if (id.startsWith("H")) "home" else "away"),
            number = p.optLong("number", id.drop(1).toLongOrNull() ?: 1L),
            x = p.optDouble("x", 0.5),
            y = p.optDouble("y", 0.5),
            ownerUid = if (connected) "ws_connected" else "",
            ownerName = p.optString("playerName", ""),
          )
      }
    }
    val ballObj = stateObj.optJSONObject("ball")
    return WebSocketTickState(
      pin = pin,
      isCoach = isCoach,
      claimedJerseyId = claimed,
      mode = PitchMode.fromRaw(stateObj.optString("mode", "LIVE")),
      teamMode = SessionTeamMode.fromRaw(stateObj.optString("teamMode", "TWO_TEAMS")),
      playersPerTeam =
        FormationPresets.sanitizePlayersPerTeam(
          stateObj.optInt("playersPerTeam", FormationPresets.MAX_PLAYERS_PER_TEAM)
        ),
      muteAll = stateObj.optBoolean("muteAll", false),
      recording = stateObj.optBoolean("recording", false),
      ballX = ballObj?.optDouble("x", 0.5) ?: 0.5,
      ballY = ballObj?.optDouble("y", 0.5) ?: 0.5,
      players = playersMap,
      replayLength = replayLength,
      replayIndex = replayIndex,
      replayPlaying = replayPlaying,
    )
  }

  fun sendClaimPlayer(jerseyId: String, playerName: String) {
    webSocket?.send(
      JSONObject()
        .apply {
          put("type", "CLAIM_PLAYER")
          put("playerId", jerseyId)
          put("playerName", playerName)
        }
        .toString()
    )
  }

  fun sendInput(vx: Double, vy: Double) {
    webSocket?.send(
      JSONObject()
        .apply {
          put("type", "INPUT")
          put("vx", vx)
          put("vy", vy)
        }
        .toString()
    )
  }

  fun sendMoveBall(x: Double, y: Double) {
    webSocket?.send(
      JSONObject()
        .apply {
          put("type", "MOVE_BALL")
          put("x", x)
          put("y", y)
        }
        .toString()
    )
  }

  fun sendCoachDragPlayer(jerseyId: String, x: Double, y: Double) {
    webSocket?.send(
      JSONObject()
        .apply {
          put("type", "COACH_DRAG_PLAYER")
          put("playerId", jerseyId)
          put("x", x)
          put("y", y)
        }
        .toString()
    )
  }

  fun sendCoachCmd(cmd: String, formation: FormationType? = null, frame: Int? = null) {
    webSocket?.send(
      JSONObject()
        .apply {
          put("type", "COACH_CMD")
          put("cmd", cmd)
          if (formation != null) put("formation", formation.name)
          if (frame != null) put("frame", frame)
        }
        .toString()
    )
  }

  fun disconnect() {
    webSocket?.close(1000, "Leave room")
    webSocket = null
    _tickState.value = null
    _connectionStatus.value = ConnectionStatus.OFFLINE
  }
}
