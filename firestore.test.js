const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const COACH_UID = "coach_uid_001";
const PLAYER_A_UID = "player_uid_002";
const PLAYER_B_UID = "player_uid_003";
const OUTSIDER_UID = "outsider_uid_999";
const ROOM_PIN = "1024";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function nowTs() {
  return new Date(Date.now() - 1000);
}

function buildRoomPayload(creatorUid, coachUids = [creatorUid], memberUids = [creatorUid]) {
  const ts = nowTs();
  return {
    pin: ROOM_PIN,
    createdByUid: creatorUid,
    coachUids,
    memberUids,
    coachPasscode: "BOKKE2027",
    mode: "LIVE",
    formation: "KICKOFF",
    fieldZone: "HALFWAY",
    lineoutSize: "SEVEN_MAN",
    teamMode: "TWO_TEAMS",
    playersPerTeam: 15,
    muteAll: false,
    recording: false,
    ballX: 0.5,
    ballY: 0.5,
    ballCarrierJerseyId: "",
    freehandStrokes: [],
    replayCount: 0,
    replayIndex: 0,
    replayPlaying: false,
    notice: "",
    createdAt: ts,
    updatedAt: ts,
  };
}

function buildPlayerPayload(jerseyId, team, number, x, y, memberUids, coachUids, ownerUid = "", ownerName = "") {
  return {
    jerseyId,
    team,
    number,
    x,
    y,
    ownerUid,
    ownerName,
    memberUids,
    coachUids,
    updatedAt: nowTs(),
  };
}

function buildReplaySyncPayload(memberUids, coachUids) {
  return {
    roomId: ROOM_PIN,
    memberUids,
    coachUids,
    frameIndex: 0,
    totalFrames: 0,
    playing: false,
    ballX: 0.5,
    ballY: 0.5,
    xs: Array(30).fill(0.45),
    ys: Array(30).fill(0.5),
    updatedAt: nowTs(),
  };
}

async function seedRoomWithBatch(db, creatorUid, coachUids, memberUids) {
  const batch = db.batch();
  const roomRef = db.collection("rooms").doc(ROOM_PIN);
  batch.set(roomRef, buildRoomPayload(creatorUid, coachUids, memberUids));

  for (let i = 1; i <= 15; i++) {
    const hId = `H${i}`;
    batch.set(
      roomRef.collection("players").doc(hId),
      buildPlayerPayload(hId, "home", i, 0.4, 0.5, memberUids, coachUids)
    );
    const aId = `A${i}`;
    batch.set(
      roomRef.collection("players").doc(aId),
      buildPlayerPayload(aId, "away", i, 0.6, 0.5, memberUids, coachUids)
    );
  }
  batch.set(
    roomRef.collection("replaySync").doc("current"),
    buildReplaySyncPayload(memberUids, coachUids)
  );
  await batch.commit();
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write rooms or players", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("rooms").doc(ROOM_PIN).get());
  await assertFails(unauthDb.collection("rooms").get());
  await assertFails(
    unauthDb.collection("rooms").doc(ROOM_PIN).set(buildRoomPayload(COACH_UID))
  );
});

test("Coach can atomically create room, 30 players, and replaySync", async () => {
  const coachDb = testEnv.authenticatedContext(COACH_UID).firestore();
  await assertSucceeds(seedRoomWithBatch(coachDb, COACH_UID, [COACH_UID], [COACH_UID]));

  // Reject ghost fields and future timestamps
  await assertFails(
    coachDb.collection("rooms").doc("9999").set({
      ...buildRoomPayload(COACH_UID),
      pin: "9999",
      ghostAdmin: true,
    })
  );
  await assertFails(
    coachDb.collection("rooms").doc("8888").set({
      ...buildRoomPayload(COACH_UID),
      pin: "8888",
      createdAt: new Date(Date.now() + 60000),
    })
  );
});

test("Room member can join, claim jersey, move own jersey, and move ball in LIVE mode", async () => {
  const coachDb = testEnv.authenticatedContext(COACH_UID).firestore();
  await assertSucceeds(seedRoomWithBatch(coachDb, COACH_UID, [COACH_UID], [COACH_UID]));

  const playerADb = testEnv.authenticatedContext(PLAYER_A_UID).firestore();
  const roomRefA = playerADb.collection("rooms").doc(ROOM_PIN);

  // Join room memberUids
  await assertSucceeds(
    roomRefA.update({
      memberUids: [COACH_UID, PLAYER_A_UID],
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    roomRefA.collection("players").doc("H10").update({
      memberUids: [COACH_UID, PLAYER_A_UID],
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    roomRefA.collection("players").doc("H9").update({
      memberUids: [COACH_UID, PLAYER_A_UID],
      updatedAt: nowTs(),
    })
  );

  // Filtered list queries succeed; unfiltered queries fail
  await assertSucceeds(
    playerADb.collection("rooms").where("memberUids", "array-contains", PLAYER_A_UID).get()
  );
  await assertFails(playerADb.collection("rooms").get());
  await assertSucceeds(
    roomRefA.collection("players").where("memberUids", "array-contains", PLAYER_A_UID).get()
  );
  await assertFails(roomRefA.collection("players").get());

  // Player A claims H10
  await assertSucceeds(
    roomRefA.collection("players").doc("H10").update({
      ownerUid: PLAYER_A_UID,
      ownerName: "Siya",
      updatedAt: nowTs(),
    })
  );

  // Player A moves H10
  await assertSucceeds(
    roomRefA.collection("players").doc("H10").update({
      x: 0.45,
      y: 0.62,
      updatedAt: nowTs(),
    })
  );

  // Player A passes/moves ball in LIVE mode
  await assertSucceeds(
    roomRefA.update({
      ballX: 0.48,
      ballY: 0.60,
      ballCarrierJerseyId: "H12",
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    roomRefA.update({
      ballX: 0.48,
      ballY: 0.60,
      ballCarrierJerseyId: "Z99",
      updatedAt: nowTs(),
    })
  );

  // Player A CANNOT claim H10 for someone else or move unclaimed H9
  await assertFails(
    roomRefA.collection("players").doc("H9").update({
      x: 0.5,
      y: 0.5,
      updatedAt: nowTs(),
    })
  );

  // Player A CANNOT execute coach commands on room
  await assertFails(
    roomRefA.update({
      mode: "PAUSED",
      updatedAt: nowTs(),
    })
  );
});

test("Player B cannot hijack Player A jersey, and outsider cannot read subcollections", async () => {
  const coachDb = testEnv.authenticatedContext(COACH_UID).firestore();
  await assertSucceeds(
    seedRoomWithBatch(coachDb, COACH_UID, [COACH_UID], [COACH_UID])
  );

  const playerADb = testEnv.authenticatedContext(PLAYER_A_UID).firestore();
  await assertSucceeds(
    playerADb.collection("rooms").doc(ROOM_PIN).collection("players").doc("H10").update({
      memberUids: [COACH_UID, PLAYER_A_UID],
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    playerADb.collection("rooms").doc(ROOM_PIN).collection("players").doc("H10").update({
      ownerUid: PLAYER_A_UID,
      ownerName: "PlayerA",
      updatedAt: nowTs(),
    })
  );

  const playerBDb = testEnv.authenticatedContext(PLAYER_B_UID).firestore();
  await assertFails(
    playerBDb.collection("rooms").doc(ROOM_PIN).collection("players").doc("H10").update({
      ownerUid: PLAYER_B_UID,
      ownerName: "Hijack",
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    playerBDb.collection("rooms").doc(ROOM_PIN).collection("players").doc("H10").update({
      x: 0.9,
      y: 0.9,
      updatedAt: nowTs(),
    })
  );

  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID).firestore();
  await assertFails(
    outsiderDb.collection("rooms").doc(ROOM_PIN).collection("players").doc("H10").get()
  );
  await assertFails(
    outsiderDb.collection("rooms").doc(ROOM_PIN).collection("replaySync").doc("current").get()
  );

  // Coach can take over jersey and update replaySync
  await assertSucceeds(
    coachDb.collection("rooms").doc(ROOM_PIN).collection("players").doc("H10").update({
      x: 0.52,
      y: 0.49,
      ownerUid: COACH_UID,
      ownerName: "Coach",
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    coachDb.collection("rooms").doc(ROOM_PIN).update({
      formation: "LEFT_SCRUM",
      fieldZone: "OWN_22",
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    coachDb.collection("rooms").doc(ROOM_PIN).update({
      formation: "LEFT_SCRUM",
      fieldZone: "INVALID_ZONE",
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    coachDb.collection("rooms").doc(ROOM_PIN).update({
      formation: "LEFT_LINEOUT",
      fieldZone: "OPP_22",
      lineoutSize: "THREE_MAN",
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    coachDb.collection("rooms").doc(ROOM_PIN).update({
      formation: "LEFT_LINEOUT",
      lineoutSize: "TWO_MAN",
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    coachDb.collection("rooms").doc(ROOM_PIN).update({
      teamMode: "ONE_TEAM",
      playersPerTeam: 10,
      notice: "1 Team • 10 players",
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    coachDb.collection("rooms").doc(ROOM_PIN).update({
      teamMode: "THREE_TEAMS",
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    coachDb.collection("rooms").doc(ROOM_PIN).update({
      playersPerTeam: 16,
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    playerADb.collection("rooms").doc(ROOM_PIN).update({
      teamMode: "ONE_TEAM",
      playersPerTeam: 7,
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    coachDb.collection("rooms").doc(ROOM_PIN).collection("replaySync").doc("current").update({
      frameIndex: 12,
      totalFrames: 60,
      playing: true,
      ballX: 0.51,
      ballY: 0.49,
      xs: Array(30).fill(0.51),
      ys: Array(30).fill(0.49),
      updatedAt: nowTs(),
    })
  );

  // Coach can draw & clear running arrows; Player cannot modify arrows
  await assertSucceeds(
    coachDb.collection("rooms").doc(ROOM_PIN).update({
      arrows: [
        {
          id: "arr_1",
          startX: 0.50,
          startY: 0.50,
          endX: 0.65,
          endY: 0.32,
          team: "home",
          jerseyId: "H10",
        },
      ],
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    playerADb.collection("rooms").doc(ROOM_PIN).update({
      arrows: [],
      updatedAt: nowTs(),
    })
  );

  // Room member can publish own voice stream; cannot spoof another speaker or read if outsider
  await assertSucceeds(
    playerADb.collection("rooms").doc(ROOM_PIN).update({
      memberUids: [COACH_UID, PLAYER_A_UID],
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    playerADb.collection("rooms").doc(ROOM_PIN).collection("voice").doc(PLAYER_A_UID).set({
      speakerUid: PLAYER_A_UID,
      speakerName: "PlayerA",
      jerseyId: "H10",
      speaking: true,
      seq: 1,
      sampleRate: 8000,
      audioB64: "AAAA",
      memberUids: [COACH_UID, PLAYER_A_UID],
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    coachDb
      .collection("rooms")
      .doc(ROOM_PIN)
      .collection("voice")
      .where("memberUids", "array-contains", COACH_UID)
      .get()
  );
  await assertFails(
    playerBDb.collection("rooms").doc(ROOM_PIN).collection("voice").doc(PLAYER_A_UID).set({
      speakerUid: PLAYER_A_UID,
      speakerName: "Spoof",
      jerseyId: "H10",
      speaking: true,
      seq: 2,
      sampleRate: 8000,
      audioB64: "AAAA",
      memberUids: [COACH_UID, PLAYER_A_UID, PLAYER_B_UID],
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    outsiderDb.collection("rooms").doc(ROOM_PIN).collection("voice").doc(PLAYER_A_UID).get()
  );

  // Coach can draw/clear freehandStrokes and muteAll; Player cannot modify them or speak while muted
  await assertSucceeds(
    coachDb.collection("rooms").doc(ROOM_PIN).update({
      mode: "PAUSED",
      muteAll: true,
      freehandStrokes: [
        {
          id: "S1",
          pointsX: [0.25, 0.35, 0.48],
          pointsY: [0.30, 0.42, 0.55],
          colorKey: "yellow",
        },
      ],
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    playerADb.collection("rooms").doc(ROOM_PIN).update({
      muteAll: false,
      updatedAt: nowTs(),
    })
  );
  await assertFails(
    playerADb.collection("rooms").doc(ROOM_PIN).update({
      freehandStrokes: [],
      updatedAt: nowTs(),
    })
  );
  // Muted player cannot publish speaking=true, but can send speaking=false cleanup and Coach can still speak
  await assertFails(
    playerADb.collection("rooms").doc(ROOM_PIN).collection("voice").doc(PLAYER_A_UID).set({
      speakerUid: PLAYER_A_UID,
      speakerName: "PlayerA",
      jerseyId: "H10",
      speaking: true,
      seq: 3,
      sampleRate: 8000,
      audioB64: "AAAA",
      memberUids: [COACH_UID, PLAYER_A_UID],
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    playerADb.collection("rooms").doc(ROOM_PIN).collection("voice").doc(PLAYER_A_UID).set({
      speakerUid: PLAYER_A_UID,
      speakerName: "PlayerA",
      jerseyId: "H10",
      speaking: false,
      seq: 4,
      sampleRate: 8000,
      audioB64: "",
      memberUids: [COACH_UID, PLAYER_A_UID],
      updatedAt: nowTs(),
    })
  );
  await assertSucceeds(
    coachDb.collection("rooms").doc(ROOM_PIN).collection("voice").doc(COACH_UID).set({
      speakerUid: COACH_UID,
      speakerName: "Coach",
      jerseyId: "NONE",
      speaking: true,
      seq: 1,
      sampleRate: 8000,
      audioB64: "AAAA",
      memberUids: [COACH_UID, PLAYER_A_UID],
      updatedAt: nowTs(),
    })
  );
});
