package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.audio.ImaAdpcmCodec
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
import com.example.model.VoiceStream
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.tasks.await

data class JoinRoomResult(
  val pin: String,
  val isCoach: Boolean,
  val claimedJerseyId: String,
)

class TacticalRoomRepository(
  private val db: FirebaseFirestore,
  private val auth: FirebaseAuth = Firebase.auth,
) {
  constructor(context: Context) : this(
    FirebaseFirestore.getInstance(
      context.applicationContext.getString(R.string.firestore_database_id)
    )
  )

  private fun requireUserId(): String =
    auth.currentUser?.uid
      ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

  private fun isTransientRetryable(error: Throwable, expectedUid: String): Boolean {
    if (error is CancellationException) return false
    if (auth.currentUser?.uid != expectedUid) return false
    val firestoreCode =
      generateSequence(error) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()
        ?.code
    return firestoreCode != FirebaseFirestoreException.Code.PERMISSION_DENIED
  }

  fun observeRoom(roomPin: String): Flow<TacticalRoom?> = flow {
    val uid = requireUserId()
    val pin = FormationPresets.sanitizePin(roomPin)
    val path = "rooms/$pin"
    emitAll(
      db.collection("rooms")
        .document(pin)
        .snapshots()
        .map { snapshot ->
          if (!snapshot.exists()) null
          else {
            runCatching {
              snapshot.toObject(TacticalRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.onFailure { err ->
              Log.w(TAG, "Skipping malformed room snapshot $pin", err)
            }.getOrNull()
          }
        }
        .catch { error ->
          val firestoreError =
            generateSequence(error) { it.cause }
              .filterIsInstance<FirebaseFirestoreException>()
              .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val toLog = firestoreError ?: (error as? Exception)
          if (toLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(toLog, OperationType.GET, path)
          }
          throw error
        }
    )
  }.retryWhen { error, attempt ->
    val uid = auth.currentUser?.uid
    if (uid != null && isTransientRetryable(error, uid)) {
      delay((1000L * (attempt + 1)).coerceAtMost(5000L))
      true
    } else {
      false
    }
  }

  fun observePlayers(roomPin: String, uid: String): Flow<List<RoomPlayer>> = flow {
    val activeUid = requireUserId()
    check(activeUid == uid) { "Signed-in user changed; refusing cross-user query." }
    val pin = FormationPresets.sanitizePin(roomPin)
    val path = "rooms/$pin/players"
    emitAll(
      db.collection("rooms")
        .document(pin)
        .collection("players")
        .whereArrayContains("memberUids", uid)
        .snapshots()
        .map { snapshot ->
          snapshot.documents.mapNotNull { doc ->
            runCatching {
              doc.toObject(RoomPlayer::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.getOrNull()
          }
        }
        .catch { error ->
          val firestoreError =
            generateSequence(error) { it.cause }
              .filterIsInstance<FirebaseFirestoreException>()
              .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val toLog = firestoreError ?: (error as? Exception)
          if (toLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(toLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }.retryWhen { error, attempt ->
    if (isTransientRetryable(error, uid)) {
      delay((1000L * (attempt + 1)).coerceAtMost(5000L))
      true
    } else {
      false
    }
  }

  fun observeReplaySync(roomPin: String): Flow<ReplaySyncFrame?> = flow {
    val uid = requireUserId()
    val pin = FormationPresets.sanitizePin(roomPin)
    val path = "rooms/$pin/replaySync/current"
    emitAll(
      db.collection("rooms")
        .document(pin)
        .collection("replaySync")
        .document("current")
        .snapshots()
        .map { snapshot ->
          if (!snapshot.exists()) null
          else {
            runCatching {
              snapshot.toObject(ReplaySyncFrame::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.getOrNull()
          }
        }
        .catch { error ->
          val firestoreError =
            generateSequence(error) { it.cause }
              .filterIsInstance<FirebaseFirestoreException>()
              .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val toLog = firestoreError ?: (error as? Exception)
          if (toLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(toLog, OperationType.GET, path)
          }
          throw error
        }
    )
  }.retryWhen { error, attempt ->
    val uid = auth.currentUser?.uid
    if (uid != null && isTransientRetryable(error, uid)) {
      delay((1000L * (attempt + 1)).coerceAtMost(5000L))
      true
    } else {
      false
    }
  }

  fun observeVoiceStreams(roomPin: String, uid: String): Flow<List<VoiceStream>> = flow {
    val activeUid = requireUserId()
    check(activeUid == uid) { "Signed-in user changed; refusing cross-user query." }
    val pin = FormationPresets.sanitizePin(roomPin)
    val path = "rooms/$pin/voice"
    emitAll(
      db.collection("rooms")
        .document(pin)
        .collection("voice")
        .whereArrayContains("memberUids", uid)
        .snapshots()
        .map { snapshot ->
          snapshot.documents.mapNotNull { doc ->
            runCatching {
              doc.toObject(VoiceStream::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.getOrNull()
          }
        }
        .catch { error ->
          val firestoreError =
            generateSequence(error) { it.cause }
              .filterIsInstance<FirebaseFirestoreException>()
              .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val toLog = firestoreError ?: (error as? Exception)
          if (toLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(toLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }.retryWhen { error, attempt ->
    if (isTransientRetryable(error, uid)) {
      delay((1000L * (attempt + 1)).coerceAtMost(5000L))
      true
    } else {
      false
    }
  }

  suspend fun joinOrCreateRoom(
    rawPin: String,
    role: UserRole,
    coachPasscode: String,
    rawPlayerName: String,
    preferredJerseyId: String? = null,
  ): Result<JoinRoomResult> {
    val pin = FormationPresets.sanitizePin(rawPin)
    if (pin.isEmpty()) {
      return Result.failure(IllegalArgumentException("Enter a valid alphanumeric Room PIN."))
    }
    val playerName = FormationPresets.sanitizeName(rawPlayerName)
    val wantsCoach = role == UserRole.COACH
    val roomRef = db.collection("rooms").document(pin)

    return try {
      val uid = requireUserId()
      val existingSnap = roomRef.get().await()

      if (!existingSnap.exists()) {
        if (wantsCoach && coachPasscode != TacticalRoom.DEFAULT_COACH_PASSCODE) {
          return Result.failure(IllegalArgumentException("Invalid Coach Passcode."))
        }

        val initial = FormationPresets.create(FormationType.KICKOFF, FieldZone.HALFWAY)
        val assignedJersey =
          if (wantsCoach) {
            FormationPresets.OBSERVER_JERSEY
          } else if (preferredJerseyId != null && preferredJerseyId in FormationPresets.ALL_JERSEY_IDS) {
            preferredJerseyId
          } else {
            "H1"
          }

        val batch = db.batch()
        val coachUids = if (wantsCoach) listOf(uid) else emptyList()
        val memberUids = listOf(uid)

        val roomPayload =
          mapOf(
            "pin" to pin,
            "createdByUid" to uid,
            "coachUids" to coachUids,
            "memberUids" to memberUids,
            "coachPasscode" to TacticalRoom.DEFAULT_COACH_PASSCODE,
            "mode" to PitchMode.LIVE.name,
            "formation" to FormationType.KICKOFF.name,
            "fieldZone" to FieldZone.HALFWAY.name,
            "lineoutSize" to LineoutSize.SEVEN_MAN.name,
            "teamMode" to SessionTeamMode.TWO_TEAMS.name,
            "playersPerTeam" to FormationPresets.MAX_PLAYERS_PER_TEAM.toLong(),
            "muteAll" to false,
            "recording" to false,
            "ballX" to initial.ballX,
            "ballY" to initial.ballY,
            "ballCarrierJerseyId" to "",
            "arrows" to emptyList<Map<String, Any>>(),
            "freehandStrokes" to emptyList<Map<String, Any>>(),
            "replayCount" to 0L,
            "replayIndex" to 0L,
            "replayPlaying" to false,
            "notice" to "",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        batch.set(roomRef, roomPayload)

        val xs = mutableListOf<Double>()
        val ys = mutableListOf<Double>()

        for (jerseyId in FormationPresets.ALL_JERSEY_IDS) {
          val (px, py) = initial.players[jerseyId] ?: (0.5 to 0.5)
          xs.add(px)
          ys.add(py)
          val team = if (jerseyId.startsWith("H")) "home" else "away"
          val number = jerseyId.drop(1).toLong()
          val isMine = jerseyId == assignedJersey
          val playerPayload =
            mapOf(
              "jerseyId" to jerseyId,
              "team" to team,
              "number" to number,
              "x" to px,
              "y" to py,
              "ownerUid" to if (isMine) uid else "",
              "ownerName" to if (isMine) playerName else "",
              "memberUids" to memberUids,
              "coachUids" to coachUids,
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          batch.set(roomRef.collection("players").document(jerseyId), playerPayload)
        }

        val replaySyncPayload =
          mapOf(
            "roomId" to pin,
            "memberUids" to memberUids,
            "coachUids" to coachUids,
            "frameIndex" to 0L,
            "totalFrames" to 0L,
            "playing" to false,
            "ballX" to initial.ballX,
            "ballY" to initial.ballY,
            "xs" to xs,
            "ys" to ys,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        batch.set(roomRef.collection("replaySync").document("current"), replaySyncPayload)
        batch.commit().await()

        Result.success(
          JoinRoomResult(pin = pin, isCoach = wantsCoach, claimedJerseyId = assignedJersey)
        )
      } else {
        val room =
          existingSnap.toObject(TacticalRoom::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?: return Result.failure(IllegalStateException("Unable to read tactical room."))

        if (wantsCoach && coachPasscode != room.coachPasscode) {
          return Result.failure(IllegalArgumentException("Invalid Coach Passcode."))
        }

        val alreadyMember = uid in room.memberUids
        val alreadyCoach = uid in room.coachUids
        val needMemberUpdate = !alreadyMember
        val needCoachUpdate = wantsCoach && !alreadyCoach

        if (needMemberUpdate || needCoachUpdate) {
          val batch = db.batch()
          val roomUpdates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
          if (needMemberUpdate) {
            roomUpdates["memberUids"] = FieldValue.arrayUnion(uid)
          }
          if (needCoachUpdate) {
            roomUpdates["coachUids"] = FieldValue.arrayUnion(uid)
            roomUpdates["memberUids"] = FieldValue.arrayUnion(uid)
          }
          batch.update(roomRef, roomUpdates)

          val subUpdates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
          if (needMemberUpdate) {
            subUpdates["memberUids"] = FieldValue.arrayUnion(uid)
          }
          if (needCoachUpdate) {
            subUpdates["coachUids"] = FieldValue.arrayUnion(uid)
            subUpdates["memberUids"] = FieldValue.arrayUnion(uid)
          }

          for (jerseyId in FormationPresets.ALL_JERSEY_IDS) {
            batch.update(roomRef.collection("players").document(jerseyId), subUpdates)
          }
          batch.update(roomRef.collection("replaySync").document("current"), subUpdates)
          batch.commit().await()
        }

        val currentPlayers =
          roomRef
            .collection("players")
            .whereArrayContains("memberUids", uid)
            .get()
            .await()
            .toObjects(RoomPlayer::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)

        val existingOwned = currentPlayers.firstOrNull { it.ownerUid == uid }?.jerseyId
        val assignedJersey =
          if (wantsCoach) {
            existingOwned ?: FormationPresets.OBSERVER_JERSEY
          } else if (existingOwned != null) {
            // Refresh display name if changed
            if (playerName.isNotEmpty()) {
              claimJersey(pin, existingOwned, existingOwned, playerName, isCoach = false)
            }
            existingOwned
          } else {
            val activeIds =
              FormationPresets.activeJerseyIds(
                teamMode = SessionTeamMode.fromRaw(room.teamMode),
                playersPerTeam = room.playersPerTeam.toInt(),
              )
            val preferredFree =
              preferredJerseyId?.takeIf { it in activeIds }?.let { id ->
                currentPlayers.firstOrNull { it.jerseyId == id && it.ownerUid.isBlank() }?.jerseyId
              }
            val firstFree =
              preferredFree
                ?: activeIds.firstOrNull { id ->
                  currentPlayers.firstOrNull { it.jerseyId == id }?.ownerUid.isNullOrBlank()
                }
            if (firstFree != null) {
              val claimRes = claimJersey(pin, FormationPresets.OBSERVER_JERSEY, firstFree, playerName, isCoach = false)
              claimRes.getOrDefault(FormationPresets.OBSERVER_JERSEY)
            } else {
              FormationPresets.OBSERVER_JERSEY
            }
          }

        Result.success(
          JoinRoomResult(pin = pin, isCoach = wantsCoach, claimedJerseyId = assignedJersey)
        )
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, roomRef.path)
      Result.failure(e)
    }
  }

  suspend fun claimJersey(
    roomPin: String,
    currentJerseyId: String,
    targetJerseyId: String,
    rawPlayerName: String,
    isCoach: Boolean,
  ): Result<String> {
    val pin = FormationPresets.sanitizePin(roomPin)
    val playerName = FormationPresets.sanitizeName(rawPlayerName)
    val roomRef = db.collection("rooms").document(pin)
    val path = "rooms/$pin/players/$targetJerseyId"

    return try {
      val uid = requireUserId()
      if (targetJerseyId == FormationPresets.OBSERVER_JERSEY) {
        if (currentJerseyId != FormationPresets.OBSERVER_JERSEY && currentJerseyId in FormationPresets.ALL_JERSEY_IDS) {
          roomRef.collection("players").document(currentJerseyId)
            .update(
              mapOf(
                "ownerUid" to "",
                "ownerName" to "",
                "updatedAt" to FieldValue.serverTimestamp(),
              )
            )
            .await()
        }
        return Result.success(FormationPresets.OBSERVER_JERSEY)
      }

      require(targetJerseyId in FormationPresets.ALL_JERSEY_IDS) { "Invalid jersey." }

      val targetSnap = roomRef.collection("players").document(targetJerseyId).get().await()
      val target =
        targetSnap.toObject(RoomPlayer::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
          ?: return Result.failure(IllegalStateException("Jersey not found."))

      if (target.ownerUid.isNotBlank() && target.ownerUid != uid && !isCoach) {
        return Result.failure(IllegalStateException("Jersey $targetJerseyId is already taken."))
      }

      val batch = db.batch()
      if (
        currentJerseyId != FormationPresets.OBSERVER_JERSEY &&
          currentJerseyId != targetJerseyId &&
          currentJerseyId in FormationPresets.ALL_JERSEY_IDS
      ) {
        batch.update(
          roomRef.collection("players").document(currentJerseyId),
          mapOf(
            "ownerUid" to "",
            "ownerName" to "",
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
      }

      batch.update(
        roomRef.collection("players").document(targetJerseyId),
        mapOf(
          "ownerUid" to uid,
          "ownerName" to playerName,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      if (isCoach && target.ownerUid.isNotBlank() && target.ownerUid != uid) {
        batch.update(
          roomRef,
          mapOf(
            "notice" to "Coach took control of $targetJerseyId",
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
      }

      batch.commit().await()
      Result.success(targetJerseyId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun updatePlayerPosition(
    roomPin: String,
    jerseyId: String,
    x: Double,
    y: Double,
  ): Result<Unit> =
    updatePlayerPositionWithBall(
      roomPin = roomPin,
      jerseyId = jerseyId,
      x = x,
      y = y,
      updateBall = false,
      carrierJerseyId = null,
    )

  suspend fun updatePlayerPositionWithBall(
    roomPin: String,
    jerseyId: String,
    x: Double,
    y: Double,
    updateBall: Boolean,
    carrierJerseyId: String? = null,
  ): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    val roomRef = db.collection("rooms").document(pin)
    val path = "rooms/$pin/players/$jerseyId"
    return try {
      requireUserId()
      require(jerseyId in FormationPresets.ALL_JERSEY_IDS) { "Invalid jersey ID." }
      val cx = FormationPresets.clampX(x)
      val cy = FormationPresets.clampY(y)

      if (!updateBall && carrierJerseyId == null) {
        roomRef.collection("players")
          .document(jerseyId)
          .update(
            mapOf(
              "x" to cx,
              "y" to cy,
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      } else {
        val batch = db.batch()
        batch.update(
          roomRef.collection("players").document(jerseyId),
          mapOf(
            "x" to cx,
            "y" to cy,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
        val (bx, by) = FormationPresets.carriedBallOffset(jerseyId, cx, cy)
        val roomUpdates =
          mutableMapOf<String, Any>(
            "ballX" to bx,
            "ballY" to by,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        if (carrierJerseyId != null) {
          roomUpdates["ballCarrierJerseyId"] =
            carrierJerseyId.takeIf { it in FormationPresets.ALL_JERSEY_IDS } ?: ""
        }
        batch.update(roomRef, roomUpdates)
        batch.commit().await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun moveBall(
    roomPin: String,
    x: Double,
    y: Double,
    carrierJerseyId: String? = null,
  ): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    val path = "rooms/$pin"
    val validCarrier = carrierJerseyId?.takeIf { it in FormationPresets.ALL_JERSEY_IDS } ?: ""
    return try {
      requireUserId()
      db.collection("rooms")
        .document(pin)
        .update(
          mapOf(
            "ballX" to FormationPresets.clampX(x),
            "ballY" to FormationPresets.clampY(y),
            "ballCarrierJerseyId" to validCarrier,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        )
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun setFormation(
    roomPin: String,
    formation: FormationType,
    zone: FieldZone = FieldZone.HALFWAY,
    lineoutSize: LineoutSize = LineoutSize.SEVEN_MAN,
  ): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    val roomRef = db.collection("rooms").document(pin)
    return try {
      requireUserId()
      val preset = FormationPresets.create(formation, zone, lineoutSize)
      val noticeText =
        if (formation.isLineout) {
          "${formation.displayName} (${lineoutSize.shortLabel}) • ${zone.displayName}"
        } else {
          "${formation.displayName} • ${zone.displayName}"
        }
      val batch = db.batch()
      batch.update(
        roomRef,
        mapOf(
          "formation" to formation.name,
          "fieldZone" to zone.name,
          "lineoutSize" to lineoutSize.name,
          "mode" to PitchMode.LIVE.name,
          "recording" to false,
          "ballX" to preset.ballX,
          "ballY" to preset.ballY,
          "ballCarrierJerseyId" to "",
          "arrows" to emptyList<Map<String, Any>>(),
          "freehandStrokes" to emptyList<Map<String, Any>>(),
          "replayCount" to 0L,
          "replayIndex" to 0L,
          "replayPlaying" to false,
          "notice" to noticeText,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      val xs = mutableListOf<Double>()
      val ys = mutableListOf<Double>()
      for (jerseyId in FormationPresets.ALL_JERSEY_IDS) {
        val (px, py) = preset.players[jerseyId] ?: (0.5 to 0.5)
        xs.add(px)
        ys.add(py)
        batch.update(
          roomRef.collection("players").document(jerseyId),
          mapOf(
            "x" to px,
            "y" to py,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
      }

      batch.update(
        roomRef.collection("replaySync").document("current"),
        mapOf(
          "frameIndex" to 0L,
          "totalFrames" to 0L,
          "playing" to false,
          "ballX" to preset.ballX,
          "ballY" to preset.ballY,
          "xs" to xs,
          "ys" to ys,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )

      batch.commit().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, roomRef.path)
      Result.failure(e)
    }
  }

  suspend fun setSessionSquadConfig(
    roomPin: String,
    teamMode: SessionTeamMode,
    playersPerTeam: Int,
    currentBallCarrierJerseyId: String,
  ): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    val roomRef = db.collection("rooms").document(pin)
    return try {
      requireUserId()
      val safeCount = FormationPresets.sanitizePlayersPerTeam(playersPerTeam)
      val noticeText =
        if (teamMode == SessionTeamMode.ONE_TEAM) {
          "1 Team Only • $safeCount Light Blue players"
        } else {
          "2 Teams • ${safeCount}v${safeCount}"
        }
      val updates =
        mutableMapOf<String, Any>(
          "teamMode" to teamMode.name,
          "playersPerTeam" to safeCount.toLong(),
          "notice" to noticeText,
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      if (
        currentBallCarrierJerseyId.isNotBlank() &&
          !FormationPresets.isJerseyActive(currentBallCarrierJerseyId, teamMode, safeCount)
      ) {
        updates["ballCarrierJerseyId"] = ""
      }
      roomRef.update(updates).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, roomRef.path)
      Result.failure(e)
    }
  }

  suspend fun updateCoachRoomState(
    roomPin: String,
    fields: Map<String, Any>,
  ): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    val roomRef = db.collection("rooms").document(pin)
    return try {
      requireUserId()
      val payload = fields.toMutableMap()
      payload["updatedAt"] = FieldValue.serverTimestamp()
      roomRef.update(payload).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, roomRef.path)
      Result.failure(e)
    }
  }

  suspend fun pushReplayFrame(
    roomPin: String,
    frameIndex: Int,
    totalFrames: Int,
    playing: Boolean,
    frame: ReplayFrame,
  ): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    val roomRef = db.collection("rooms").document(pin)
    return try {
      requireUserId()
      val clampedIdx = frameIndex.coerceIn(0, (totalFrames - 1).coerceAtLeast(0))
      val batch = db.batch()
      batch.update(
        roomRef,
        mapOf(
          "mode" to PitchMode.REPLAY.name,
          "recording" to false,
          "replayCount" to totalFrames.toLong(),
          "replayIndex" to clampedIdx.toLong(),
          "replayPlaying" to playing,
          "ballX" to FormationPresets.clampX(frame.ballX),
          "ballY" to FormationPresets.clampY(frame.ballY),
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.update(
        roomRef.collection("replaySync").document("current"),
        mapOf(
          "frameIndex" to clampedIdx.toLong(),
          "totalFrames" to totalFrames.toLong(),
          "playing" to playing,
          "ballX" to FormationPresets.clampX(frame.ballX),
          "ballY" to FormationPresets.clampY(frame.ballY),
          "xs" to frame.xs.map { FormationPresets.clampX(it) },
          "ys" to frame.ys.map { FormationPresets.clampY(it) },
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      batch.commit().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, "${roomRef.path}/replaySync/current")
      Result.failure(e)
    }
  }

  suspend fun releaseJerseyOnLeave(roomPin: String, jerseyId: String): Result<Unit> {
    if (jerseyId == FormationPresets.OBSERVER_JERSEY || jerseyId !in FormationPresets.ALL_JERSEY_IDS) {
      return Result.success(Unit)
    }
    val pin = FormationPresets.sanitizePin(roomPin)
    val path = "rooms/$pin/players/$jerseyId"
    return try {
      val uid = auth.currentUser?.uid ?: return Result.success(Unit)
      val docRef = db.collection("rooms").document(pin).collection("players").document(jerseyId)
      val snap = docRef.get().await()
      val ownerUid = snap.getString("ownerUid") ?: ""
      if (ownerUid == uid) {
        docRef
          .update(
            mapOf(
              "ownerUid" to "",
              "ownerName" to "",
              "updatedAt" to FieldValue.serverTimestamp(),
            )
          )
          .await()
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun saveArrows(roomPin: String, arrows: List<TacticalArrow>): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    val roomRef = db.collection("rooms").document(pin)
    return try {
      requireUserId()
      val serialized =
        arrows.takeLast(30).map { raw ->
          val clean = FormationPresets.sanitizeArrow(raw)
          mapOf(
            "id" to clean.id,
            "startX" to clean.startX,
            "startY" to clean.startY,
            "endX" to clean.endX,
            "endY" to clean.endY,
            "team" to clean.team,
            "jerseyId" to clean.jerseyId,
          )
        }
      roomRef
        .update(
          mapOf(
            "arrows" to serialized,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        )
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, roomRef.path)
      Result.failure(e)
    }
  }

  suspend fun saveFreehandStrokes(roomPin: String, strokes: List<TacticalStroke>): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    val roomRef = db.collection("rooms").document(pin)
    return try {
      requireUserId()
      val serialized =
        strokes
          .mapNotNull { FormationPresets.sanitizeStroke(it) }
          .takeLast(FormationPresets.MAX_FREEHAND_STROKES)
          .map { clean ->
            mapOf(
              "id" to clean.id,
              "pointsX" to clean.pointsX,
              "pointsY" to clean.pointsY,
              "colorKey" to clean.colorKey,
            )
          }
      roomRef
        .update(
          mapOf(
            "freehandStrokes" to serialized,
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        )
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, roomRef.path)
      Result.failure(e)
    }
  }

  suspend fun clearDrawings(roomPin: String): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    val roomRef = db.collection("rooms").document(pin)
    return try {
      requireUserId()
      roomRef
        .update(
          mapOf(
            "arrows" to emptyList<Map<String, Any>>(),
            "freehandStrokes" to emptyList<Map<String, Any>>(),
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        )
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, roomRef.path)
      Result.failure(e)
    }
  }

  suspend fun publishVoiceChunk(
    roomPin: String,
    speakerName: String,
    jerseyId: String,
    speaking: Boolean,
    seq: Long,
    audioB64: String,
    memberUids: List<String>,
  ): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    return try {
      val uid = requireUserId()
      val safeJersey =
        if (jerseyId in FormationPresets.ALL_JERSEY_IDS) jerseyId else FormationPresets.OBSERVER_JERSEY
      val safeMembers = (listOf(uid) + memberUids).distinct().take(60)
      val payload =
        mapOf(
          "speakerUid" to uid,
          "speakerName" to FormationPresets.sanitizeName(speakerName),
          "jerseyId" to safeJersey,
          "speaking" to speaking,
          "seq" to seq.coerceAtLeast(0L),
          "sampleRate" to ImaAdpcmCodec.SAMPLE_RATE.toLong(),
          "audioB64" to audioB64.take(8192),
          "memberUids" to safeMembers,
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      db.collection("rooms")
        .document(pin)
        .collection("voice")
        .document(uid)
        .set(payload)
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, "rooms/$pin/voice")
      Result.failure(e)
    }
  }

  suspend fun deleteVoiceStream(roomPin: String): Result<Unit> {
    val pin = FormationPresets.sanitizePin(roomPin)
    return try {
      val uid = auth.currentUser?.uid ?: return Result.success(Unit)
      db.collection("rooms")
        .document(pin)
        .collection("voice")
        .document(uid)
        .delete()
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      // Best-effort cleanup on leave/signout
      Result.failure(e)
    }
  }

  suspend fun deleteAllUserData(): Result<Unit> {
    val uid = auth.currentUser?.uid ?: return Result.success(Unit)
    return try {
      val memberRooms =
        db.collection("rooms")
          .whereArrayContains("memberUids", uid)
          .get()
          .await()
          .toObjects(TacticalRoom::class.java)

      for (room in memberRooms) {
        val pin = FormationPresets.sanitizePin(room.pin.ifBlank { room.id })
        if (pin.isEmpty()) continue
        runCatching { deleteVoiceStream(pin) }

        val ownedPlayers =
          db.collection("rooms")
            .document(pin)
            .collection("players")
            .whereArrayContains("memberUids", uid)
            .get()
            .await()
            .toObjects(RoomPlayer::class.java)
            .filter { it.ownerUid == uid }

        for (player in ownedPlayers) {
          runCatching {
            db.collection("rooms")
              .document(pin)
              .collection("players")
              .document(player.jerseyId)
              .update(
                mapOf(
                  "ownerUid" to "",
                  "ownerName" to "",
                  "updatedAt" to FieldValue.serverTimestamp(),
                )
              )
              .await()
          }
        }

        if (room.createdByUid == uid) {
          runCatching { db.collection("rooms").document(pin).delete().await() }
        }
      }
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  private companion object {
    const val TAG = "TacticalRoomRepository"
  }
}
