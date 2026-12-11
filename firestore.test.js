import { test, describe, before, after, beforeEach } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
let rulesUnitTesting;
try {
  rulesUnitTesting = require("@firebase/rules-unit-testing");
} catch {
  rulesUnitTesting = require("/usr/local/lib/node_modules/@firebase/rules-unit-testing");
}
const { initializeTestEnvironment, assertFails, assertSucceeds } = rulesUnitTesting;

const PROJECT_ID = "gen-lang-client-0825041451";
const ALICE_UID = "alice_uid_12345";
const BOB_UID = "bob_uid_67890";

let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: fs.readFileSync("firestore.rules", "utf8"),
      host: "127.0.0.1",
      port: 8085
    }
  });
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

after(async () => {
  await testEnv.cleanup();
});

function aliceDb() {
  return testEnv.authenticatedContext(ALICE_UID).firestore();
}

function bobDb() {
  return testEnv.authenticatedContext(BOB_UID).firestore();
}

function unauthDb() {
  return testEnv.unauthenticatedContext().firestore();
}

const nowTs = () => new Date(Date.now() - 1000);

function validProfile(uid = ALICE_UID) {
  return {
    uid,
    displayName: "Alice",
    email: "alice@example.com",
    photoUrl: "https://example.com/a.jpg",
    createdAt: nowTs(),
    updatedAt: nowTs()
  };
}

function validSettings() {
  return {
    themeMode: "DARK",
    accentPreset: "CORAL",
    dynamicColor: false,
    defaultPlaybackQuality: "Q1080P",
    defaultDownloadQuality: "Q720P",
    wifiOnlyDownloads: true,
    sponsorBlockEnabled: true,
    watchHistoryEnabled: true,
    preferOriginalAudio: true,
    watchedDisplayMode: "DIM_AND_BADGE",
    watchedThresholdPercent: 85,
    updatedAt: nowTs()
  };
}

function validSubscription(channelId = "UC_channel_1", rawChannelId = channelId) {
  return {
    channelId,
    rawChannelId,
    name: "Tech Channel",
    url: "https://www.youtube.com/channel/UC_channel_1",
    avatarUrl: "https://example.com/avatar.jpg",
    subscriberCount: 150000,
    notificationsEnabled: true,
    subscribedAt: 1700000000000,
    createdAt: nowTs(),
    updatedAt: nowTs()
  };
}

function validWatchLater(videoId = "dQw4w9WgXcQ") {
  return {
    videoId,
    title: "Linux Kernel Deep Dive",
    url: `https://www.youtube.com/watch?v=${videoId}`,
    thumbnailUrl: "https://example.com/thumb.jpg",
    durationSec: 1200,
    viewCount: 54000,
    uploadedAtText: "2 дня назад",
    uploadedAtEpoch: 1700000000000,
    channelId: "UC_channel_1",
    channelName: "Tech Channel",
    channelUrl: "https://www.youtube.com/channel/UC_channel_1",
    channelAvatarUrl: "https://example.com/avatar.jpg",
    addedAt: 1700000001000,
    createdAt: nowTs(),
    updatedAt: nowTs()
  };
}

function validHistory(videoId = "dQw4w9WgXcQ") {
  return {
    videoId,
    title: "Linux Kernel Deep Dive",
    url: `https://www.youtube.com/watch?v=${videoId}`,
    thumbnailUrl: "https://example.com/thumb.jpg",
    durationSec: 1200,
    channelId: "UC_channel_1",
    channelName: "Tech Channel",
    channelAvatarUrl: "https://example.com/avatar.jpg",
    positionSec: 420,
    watchCount: 1,
    watchedAt: 1700000002000,
    createdAt: nowTs(),
    updatedAt: nowTs()
  };
}

function validPlaylist(playlistSyncId = "pl_1") {
  return {
    playlistSyncId,
    title: "DevOps Watchlist",
    videoIds: ["dQw4w9WgXcQ"],
    previewThumbnailUrl: "https://example.com/thumb.jpg",
    createdAt: nowTs(),
    updatedAt: nowTs()
  };
}

function validSmartCollection(collectionSyncId = "sc_1") {
  return {
    collectionSyncId,
    title: "Учим Kubernetes",
    description: "Подборка по k8s",
    keywords: ["kubernetes", "k8s", "helm"],
    channelFilter: "",
    watchFilter: "UNWATCHED_ONLY",
    sourceScope: "ALL_LOCAL",
    minDurationMin: 5,
    maxDurationMin: 0,
    pinned: true,
    createdAt: nowTs(),
    updatedAt: nowTs()
  };
}

describe("PureTube Firestore Security Rules", () => {
  test("Denies unauthenticated reads and writes across all paths", async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      await ctx.firestore().doc(`users/${ALICE_UID}`).set(validProfile());
      await ctx.firestore().doc(`users/${ALICE_UID}/subscriptions/UC_channel_1`).set(validSubscription());
    });

    await assertFails(unauthDb().doc(`users/${ALICE_UID}`).get());
    await assertFails(unauthDb().doc(`users/${ALICE_UID}/subscriptions/UC_channel_1`).get());
    await assertFails(unauthDb().collection(`users/${ALICE_UID}/subscriptions`).get());
    await assertFails(unauthDb().doc(`users/${ALICE_UID}`).set(validProfile()));
    await assertFails(unauthDb().doc("unknown/doc").set({ a: 1 }));
  });

  test("Owner can create, read, update user profile; other user cannot read or list", async () => {
    await assertSucceeds(aliceDb().doc(`users/${ALICE_UID}`).set(validProfile()));
    await assertSucceeds(aliceDb().doc(`users/${ALICE_UID}`).get());

    await assertFails(bobDb().doc(`users/${ALICE_UID}`).get());
    await assertFails(bobDb().doc(`users/${ALICE_UID}`).set(validProfile(ALICE_UID)));
    await assertFails(aliceDb().collection("users").get());
  });

  test("Immutable uid and createdAt enforced on user profile update", async () => {
    await assertSucceeds(aliceDb().doc(`users/${ALICE_UID}`).set(validProfile()));
    await assertSucceeds(aliceDb().doc(`users/${ALICE_UID}`).update({
      displayName: "Alice Updated",
      updatedAt: nowTs()
    }));
    await assertFails(aliceDb().doc(`users/${ALICE_UID}`).update({
      createdAt: new Date(1000),
      updatedAt: nowTs()
    }));
    await assertFails(aliceDb().doc(`users/${ALICE_UID}`).update({
      uid: BOB_UID,
      updatedAt: nowTs()
    }));
  });

  test("Settings preferences allow valid values and reject invalid enums or threshold", async () => {
    const ref = aliceDb().doc(`users/${ALICE_UID}/settings/preferences`);
    await assertSucceeds(ref.set(validSettings()));
    await assertSucceeds(ref.get());
    await assertSucceeds(aliceDb().collection(`users/${ALICE_UID}/settings`).get());

    await assertFails(aliceDb().doc(`users/${ALICE_UID}/settings/other`).set(validSettings()));
    await assertFails(ref.set({ ...validSettings(), watchedThresholdPercent: 120 }));
    await assertFails(ref.set({ ...validSettings(), themeMode: "NEON_PINK" }));
    await assertFails(bobDb().doc(`users/${ALICE_UID}/settings/preferences`).get());
  });

  test("Subscriptions CRUD, @handle rawChannelId mapping, list query, and validation", async () => {
    const ref = aliceDb().doc(`users/${ALICE_UID}/subscriptions/UC_channel_1`);
    await assertSucceeds(ref.set(validSubscription()));
    await assertSucceeds(aliceDb().collection(`users/${ALICE_UID}/subscriptions`).get());

    const handleRef = aliceDb().doc(`users/${ALICE_UID}/subscriptions/_linuxdev`);
    await assertSucceeds(handleRef.set(validSubscription("_linuxdev", "@linuxdev")));
    await assertFails(
      aliceDb().doc(`users/${ALICE_UID}/subscriptions/_badhandle`).set(
        validSubscription("_badhandle", "x".repeat(130))
      )
    );

    await assertSucceeds(ref.update({ notificationsEnabled: false, updatedAt: nowTs() }));
    await assertFails(ref.update({ channelId: "UC_OTHER", updatedAt: nowTs() }));
    await assertFails(aliceDb().doc(`users/${ALICE_UID}/subscriptions/UC_channel_1`).set(validSubscription("WRONG_ID")));
    await assertFails(bobDb().doc(`users/${ALICE_UID}/subscriptions/UC_channel_1`).delete());
    await assertSucceeds(ref.delete());
    await assertSucceeds(handleRef.delete());
  });

  test("WatchLater and History CRUD + cross-user isolation", async () => {
    const wlRef = aliceDb().doc(`users/${ALICE_UID}/watchLater/dQw4w9WgXcQ`);
    await assertSucceeds(wlRef.set(validWatchLater()));
    await assertSucceeds(aliceDb().collection(`users/${ALICE_UID}/watchLater`).get());
    await assertFails(bobDb().collection(`users/${ALICE_UID}/watchLater`).get());

    const histRef = aliceDb().doc(`users/${ALICE_UID}/history/dQw4w9WgXcQ`);
    await assertSucceeds(histRef.set(validHistory()));
    await assertSucceeds(histRef.update({ positionSec: 900, watchCount: 2, updatedAt: nowTs() }));
    await assertFails(histRef.update({ positionSec: -5, updatedAt: nowTs() }));
    await assertSucceeds(histRef.delete());
  });

  test("Playlists and playlist items CRUD + size/key validation", async () => {
    const plRef = aliceDb().doc(`users/${ALICE_UID}/playlists/pl_1`);
    await assertSucceeds(plRef.set(validPlaylist()));
    await assertSucceeds(aliceDb().collection(`users/${ALICE_UID}/playlists`).get());

    const itemRef = aliceDb().doc(`users/${ALICE_UID}/playlists/pl_1/items/dQw4w9WgXcQ`);
    await assertSucceeds(itemRef.set({
      videoId: "dQw4w9WgXcQ",
      title: "Kubernetes 101",
      url: "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
      thumbnailUrl: "https://example.com/thumb.jpg",
      durationSec: 600,
      channelId: "UC_channel_1",
      channelName: "Tech Channel",
      channelAvatarUrl: "https://example.com/avatar.jpg",
      sortOrder: 0,
      addedAt: 1700000005000,
      createdAt: nowTs(),
      updatedAt: nowTs()
    }));
    await assertSucceeds(aliceDb().collection(`users/${ALICE_UID}/playlists/pl_1/items`).get());
    await assertFails(bobDb().collection(`users/${ALICE_UID}/playlists/pl_1/items`).get());
    await assertSucceeds(itemRef.delete());
    await assertSucceeds(plRef.delete());
  });

  test("Smart collections validation and isolation", async () => {
    const scRef = aliceDb().doc(`users/${ALICE_UID}/smartCollections/sc_1`);
    await assertSucceeds(scRef.set(validSmartCollection()));
    await assertSucceeds(aliceDb().collection(`users/${ALICE_UID}/smartCollections`).get());
    await assertSucceeds(scRef.update({
      keywords: ["kubernetes", "docker"],
      updatedAt: nowTs()
    }));

    // Reject too many keywords (> 25) or bad enum
    const tooMany = Array.from({ length: 30 }, (_, i) => `kw${i}`);
    await assertFails(scRef.set(validSmartCollection("sc_2")));
    await assertFails(aliceDb().doc(`users/${ALICE_UID}/smartCollections/sc_2`).set({
      ...validSmartCollection("sc_2"),
      keywords: tooMany
    }));
    await assertFails(aliceDb().doc(`users/${ALICE_UID}/smartCollections/sc_2`).set({
      ...validSmartCollection("sc_2"),
      watchFilter: "INVALID"
    }));
    await assertFails(bobDb().doc(`users/${ALICE_UID}/smartCollections/sc_1`).get());
  });

  test("Client upsert parity (get-then-set/update) succeeds on initial sync without PERMISSION_DENIED", async () => {
    async function clientUpsertPreservingCreatedAt(ref, fields) {
      const snap = await ref.get();
      if (snap.exists) {
        await ref.update({ ...fields, updatedAt: nowTs() });
      } else {
        await ref.set({ ...fields, createdAt: nowTs(), updatedAt: nowTs() });
      }
    }

    const db = aliceDb();
    const userRef = db.doc(`users/${ALICE_UID}`);

    // Direct update() on a non-existent profile fails rules evaluation with PERMISSION_DENIED
    await assertFails(userRef.update({ uid: ALICE_UID, displayName: "Alice", email: "alice@example.com", updatedAt: nowTs() }));

    // Client upsert (get -> set when absent -> get -> update when present) succeeds on all collections
    const profileFields = { uid: ALICE_UID, displayName: "Alice", email: "alice@example.com", photoUrl: "https://example.com/a.jpg" };
    await assertSucceeds(clientUpsertPreservingCreatedAt(userRef, profileFields));
    await assertSucceeds(clientUpsertPreservingCreatedAt(userRef, { ...profileFields, displayName: "Alice 2" }));

    const settingsRef = db.doc(`users/${ALICE_UID}/settings/preferences`);
    await assertSucceeds(settingsRef.set(validSettings()));

    const subRef = db.doc(`users/${ALICE_UID}/subscriptions/UC_channel_1`);
    const { createdAt: _sc, updatedAt: _su, ...subFields } = validSubscription();
    await assertSucceeds(clientUpsertPreservingCreatedAt(subRef, subFields));
    await assertSucceeds(clientUpsertPreservingCreatedAt(subRef, { ...subFields, notificationsEnabled: false }));

    const wlRef = db.doc(`users/${ALICE_UID}/watchLater/dQw4w9WgXcQ`);
    const { createdAt: _wc, updatedAt: _wu, ...wlFields } = validWatchLater();
    await assertSucceeds(clientUpsertPreservingCreatedAt(wlRef, wlFields));

    const histRef = db.doc(`users/${ALICE_UID}/history/dQw4w9WgXcQ`);
    const { createdAt: _hc, updatedAt: _hu, ...histFields } = validHistory();
    await assertSucceeds(clientUpsertPreservingCreatedAt(histRef, histFields));

    const plRef = db.doc(`users/${ALICE_UID}/playlists/pl_sync_1`);
    const { createdAt: _pc, updatedAt: _pu, ...plFields } = validPlaylist("pl_sync_1");
    await assertSucceeds(clientUpsertPreservingCreatedAt(plRef, plFields));

    const scRef = db.doc(`users/${ALICE_UID}/smartCollections/sc_hash_1`);
    const { createdAt: _cc, updatedAt: _cu, ...scFields } = validSmartCollection("sc_hash_1");
    await assertSucceeds(clientUpsertPreservingCreatedAt(scRef, scFields));
  });

  test("Legacy doc missing createdAt allows one-time backfill, then enforces immutability", async () => {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const { createdAt: _c, ...legacyProfile } = validProfile();
      await ctx.firestore().doc(`users/${ALICE_UID}`).set(legacyProfile);
    });

    const userRef = aliceDb().doc(`users/${ALICE_UID}`);
    await assertSucceeds(userRef.set(validProfile()));
    await assertFails(userRef.update({ createdAt: new Date(1000), updatedAt: nowTs() }));
  });

  test("Full set() cleans up legacy stray fields while preserving createdAt and enforcing immutability", async () => {
    const fixedCreatedAt = new Date(Date.now() - 60_000);
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const { channelId: _omit, ...subWithoutId } = validSubscription("UC_legacy");
      await ctx.firestore().doc(`users/${ALICE_UID}/subscriptions/UC_legacy`).set({
        ...subWithoutId,
        createdAt: fixedCreatedAt,
        legacyStrayField: "should_be_removed"
      });
    });

    const subRef = aliceDb().doc(`users/${ALICE_UID}/subscriptions/UC_legacy`);
    // Partial update fails because merged request.resource.data still contains legacyStrayField
    await assertFails(subRef.update({ notificationsEnabled: false, updatedAt: nowTs() }));

    // Full set() preserving existing createdAt succeeds and removes legacyStrayField
    await assertSucceeds(
      subRef.set({
        ...validSubscription("UC_legacy"),
        createdAt: fixedCreatedAt,
        updatedAt: nowTs()
      })
    );

    // Changing createdAt after it exists still fails
    await assertFails(
      subRef.set({
        ...validSubscription("UC_legacy"),
        createdAt: new Date(fixedCreatedAt.getTime() + 5000),
        updatedAt: nowTs()
      })
    );
  });
});
