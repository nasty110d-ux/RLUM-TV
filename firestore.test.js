const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_101";
const BOB_UID = "bob_uid_202";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validWatchlistPayload(uid, timestamp = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    mediaId: "movie_550",
    mediaType: "movie",
    title: "Fight Club",
    posterUrl: "https://image.tmdb.org/t/p/w500/poster.jpg",
    backdropUrl: "https://image.tmdb.org/t/p/w780/backdrop.jpg",
    rating: 8.4,
    releaseYear: "1999",
    genres: ["Drama", "Thriller"],
    overview: "An insomniac office worker forms an underground club.",
    createdAt: timestamp,
    updatedAt: timestamp,
  };
}

function validHistoryPayload(uid, timestamp = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    mediaId: "tv_1399",
    mediaType: "series",
    title: "Game of Thrones",
    posterUrl: "https://image.tmdb.org/t/p/w500/poster.jpg",
    backdropUrl: "https://image.tmdb.org/t/p/w780/backdrop.jpg",
    releaseYear: "2011",
    rating: 8.4,
    seasonNumber: 1,
    episodeNumber: 2,
    episodeTitle: "The Kingsroad",
    positionMs: 420000,
    durationMs: 3360000,
    completed: false,
    serverName: "LUMTV Ultra HD",
    createdAt: timestamp,
    updatedAt: timestamp,
  };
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

test("Unauthenticated users cannot read or write watchlist or watch_history", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("watchlist").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("movie_550")
      .set(validWatchlistPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("watch_history").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watch_history")
      .doc("tv_1399")
      .set(validHistoryPayload(ALICE_UID))
  );
});

test("Owner can create, read, list, update, and delete watchlist item", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const docRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("watchlist")
    .doc("movie_550");

  await assertSucceeds(docRef.set(validWatchlistPayload(ALICE_UID)));
  await assertSucceeds(docRef.get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("watchlist").get()
  );

  // Partial update preserving immutable fields
  await assertSucceeds(
    docRef.update({
      rating: 8.7,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject mutating immutable createdAt
  await assertFails(
    docRef.update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );

  // Reject shadow/ghost field or @DocumentId 'id' field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("movie_999")
      .set({
        ...validWatchlistPayload(ALICE_UID),
        id: "movie_999",
      })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("movie_777")
      .set(validWatchlistPayload(ALICE_UID, new Date(Date.now() + 60000)))
  );

  await assertSucceeds(docRef.delete());
});

test("Owner can create, update progress, list, and delete watch_history item", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const docRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("watch_history")
    .doc("tv_1399");

  await assertSucceeds(docRef.set(validHistoryPayload(ALICE_UID)));
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("watch_history").get()
  );

  // Partial playback progress update
  await assertSucceeds(
    docRef.update({
      positionMs: 1200000,
      durationMs: 3360000,
      completed: false,
      seasonNumber: 1,
      episodeNumber: 3,
      episodeTitle: "Lord Snow",
      serverName: "LUMTV Cinema CDN",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject invalid mediaType
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watch_history")
      .doc("bad_type")
      .set({
        ...validHistoryPayload(ALICE_UID),
        mediaType: "podcast",
      })
  );

  // Reject spoofing another userId
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watch_history")
      .doc("spoof_1")
      .set({
        ...validHistoryPayload(BOB_UID),
      })
  );

  await assertSucceeds(docRef.delete());
});

test("Cross-user isolation blocks Bob from reading or modifying Alice's data", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("movie_550")
      .set(validWatchlistPayload(ALICE_UID));
    await db
      .collection("users")
      .doc(ALICE_UID)
      .collection("watch_history")
      .doc("tv_1399")
      .set(validHistoryPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("watchlist").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("movie_550")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watchlist")
      .doc("movie_550")
      .delete()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("watch_history").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("watch_history")
      .doc("tv_1399")
      .update({ positionMs: 0, updatedAt: new Date(Date.now() - 500) })
  );
});

function validProviderSettingsPayload(uid, timestamp = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    vegaMasterEnabled: true,
    vegaExpandEnabled: false,
    enabledStreamingIds: ["vega", "hdhub4u"],
    enabledDownloadingIds: ["vega", "hdhub4u"],
    customBaseUrlsJson: "{\"vega\":\"https://vegamovies.rs\"}",
    repositoriesJson: "[{\"id\":\"repo_vega_1\",\"name\":\"My Vega\",\"url\":\"https://example.com/manifest.json\",\"type\":\"VEGA\"}]",
    preferredNxshaServer: "vidlink",
    preferredAudioLanguage: "hi",
    preferredStreamQuality: "480p",
    createdAt: timestamp,
    updatedAt: timestamp,
  };
}

test("Owner can create, read, update, and delete provider_settings including repositoriesJson; cross-user and invalid payloads blocked", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  const aliceRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("provider_settings")
    .doc("default");

  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("provider_settings")
      .doc("default")
      .set(validProviderSettingsPayload(ALICE_UID))
  );

  await assertSucceeds(aliceRef.set(validProviderSettingsPayload(ALICE_UID)));
  await assertSucceeds(aliceRef.get());

  // Partial update preserving immutable createdAt & userId, including repositoriesJson
  await assertSucceeds(
    aliceRef.update({
      vegaMasterEnabled: true,
      vegaExpandEnabled: true,
      enabledStreamingIds: ["vega", "hdhub4u", "cs_ext1"],
      enabledDownloadingIds: ["vega", "hdhub4u"],
      customBaseUrlsJson: "{\"vega\":\"https://vegamovies.rs\"}",
      repositoriesJson: "[{\"id\":\"repo_cs_1\",\"name\":\"CS Hub\",\"url\":\"https://example.com/repo.json\",\"type\":\"CLOUDSTREAM\"}]",
      preferredNxshaServer: "vidlink",
      preferredAudioLanguage: "hi",
      preferredStreamQuality: "720p",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Legacy payload without repositoriesJson remains backward-compatible
  const legacyPayload = validProviderSettingsPayload(ALICE_UID);
  delete legacyPayload.repositoriesJson;
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("provider_settings")
      .doc("legacy")
      .set(legacyPayload)
  );

  // Reject oversized repositoriesJson (> 8000 chars)
  await assertFails(
    aliceRef.update({
      repositoriesJson: "x".repeat(8001),
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Reject non-string repositoriesJson
  await assertFails(
    aliceRef.update({
      repositoriesJson: ["not-a-string"],
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Reject unknown/injected field
  await assertFails(
    aliceRef.update({
      injectedAdminFlag: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Reject mutating createdAt or spoofing userId
  await assertFails(
    aliceRef.update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("provider_settings")
      .doc("spoof")
      .set(validProviderSettingsPayload(BOB_UID))
  );

  // Cross-user isolation
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("provider_settings")
      .doc("default")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("provider_settings")
      .doc("default")
      .update({ vegaMasterEnabled: false, updatedAt: new Date(Date.now() - 500) })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("provider_settings")
      .doc("default")
      .delete()
  );

  await assertSucceeds(aliceRef.delete());
});

