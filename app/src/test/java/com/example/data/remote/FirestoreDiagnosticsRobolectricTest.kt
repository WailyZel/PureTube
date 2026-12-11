package com.example.data.remote

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.MainActivity
import com.example.R
import com.example.data.local.PureTubeDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.local.entity.ChannelEntity
import com.example.data.local.entity.PlaylistEntity
import com.example.data.local.entity.PlaylistItemEntity
import com.example.data.local.entity.SmartCollectionEntity
import com.example.data.local.entity.VideoEntity
import com.example.data.local.entity.WatchHistoryEntity
import com.example.data.local.entity.WatchLaterEntity
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FirestoreDiagnosticsRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: PureTubeDatabase
    private lateinit var settingsDataStore: SettingsDataStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setApplicationId(context.getString(R.string.google_app_id))
                    .setApiKey(context.getString(R.string.google_api_key))
                    .setProjectId(context.getString(R.string.project_id))
                    .build()
            )
        }
        db = Room.inMemoryDatabaseBuilder(context, PureTubeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsDataStore = SettingsDataStore(context)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `default persistent cache firestore and snapshot listener survive 12s online state cycle without crashing`() {
        runBlocking {
            val dbId = context.getString(R.string.firestore_database_id)
            assertFalse(dbId.isBlank())

            val uncaught = AtomicReference<Throwable?>()
            val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { _, e ->
                uncaught.compareAndSet(null, e)
            }

            try {
                val firestore = FirebaseFirestore.getInstance(dbId)
                assertNotNull(firestore)

                val registration = firestore.collection("users").document("diag_user_persist")
                    .addSnapshotListener { _, _ -> }

                val getResult = runCatching {
                    firestore.collection("users").document("diag_user_persist").get().await()
                }
                println("DIAGNOSTIC default firestore get() result: $getResult")

                // Pump MainLooper over >11 seconds so OnlineStateTracker 10s timer and AsyncQueue tasks run
                repeat(24) {
                    ShadowLooper.idleMainLooper()
                    delay(500)
                    ShadowLooper.idleMainLooper()
                    uncaught.get()?.let { throw AssertionError("Uncaught background exception", it) }
                }

                registration.remove()
                ShadowLooper.idleMainLooper()
                uncaught.get()?.let { throw AssertionError("Uncaught exception after remove", it) }
            } finally {
                Thread.setDefaultUncaughtExceptionHandler(prevHandler)
            }
        }
    }

    @Test
    fun `main activity cold start boots hilt and composes without crashing`() {
        runBlocking {
            val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            ShadowLooper.idleMainLooper()
            delay(500)
            ShadowLooper.idleMainLooper()
            assertNotNull(controller.get())
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun `cloud sync manager handles unauthenticated syncNow cleanly`() = runBlocking {
        val dbId = context.getString(R.string.firestore_database_id)
        val firestore = FirebaseFirestore.getInstance(dbId)
        val auth = FirebaseAuth.getInstance()

        db.channelDao().upsertChannel(
            ChannelEntity(
                channelId = "UC_test_1",
                name = "Test Channel",
                url = "https://www.youtube.com/channel/UC_test_1",
                avatarUrl = "",
                isSubscribed = true,
                notificationsEnabled = true,
                subscribedAt = 1000L
            )
        )
        db.videoDao().upsertVideo(
            VideoEntity(
                videoId = "vid_1",
                title = "Linux Basics",
                url = "https://www.youtube.com/watch?v=vid_1",
                channelId = "UC_test_1",
                channelName = "Test Channel",
                channelUrl = "",
                channelAvatarUrl = "",
                thumbnailUrl = "",
                durationSec = 300L,
                viewCount = 10L,
                uploadedAtText = "1d",
                uploadedAtEpoch = 1000L,
                isShort = false,
                sourceType = "subscription",
                cachedAt = 1000L
            )
        )
        db.watchLaterDao().insert(WatchLaterEntity("vid_1", 1000L))
        db.historyDao().upsertHistory(WatchHistoryEntity("vid_1", 120L, 300L, 1, 1000L))
        db.playlistDao().insertPlaylist(PlaylistEntity(title = "My List", createdAt = 1000L, updatedAt = 1000L))
        db.smartCollectionDao().upsert(
            SmartCollectionEntity(
                title = "Linux",
                keywordsCsv = "linux",
                createdAt = 1000L,
                updatedAt = 1000L
            )
        )

        val manager = CloudSyncManager(
            auth = auth,
            firestore = firestore,
            channelDao = db.channelDao(),
            videoDao = db.videoDao(),
            historyDao = db.historyDao(),
            watchLaterDao = db.watchLaterDao(),
            playlistDao = db.playlistDao(),
            smartCollectionDao = db.smartCollectionDao(),
            settingsDataStore = settingsDataStore
        )

        val res = manager.syncNow()
        assertTrue(res.isFailure)
    }

    @Test
    fun `handleFirestoreError outputs spec JSON with providerInfo and unwrapped Firestore exception`() {
        val fsEx = FirebaseFirestoreException(
            "Missing or insufficient permissions.",
            FirebaseFirestoreException.Code.PERMISSION_DENIED
        )
        val wrapped = RuntimeException("Sync wrapper", fsEx)
        val jsonText = handleFirestoreError(
            exception = wrapped,
            operationType = OperationType.WRITE,
            path = "users/u1/subscriptions/UC_1",
            auth = FirebaseAuth.getInstance()
        )
        val json = JSONObject(jsonText)
        assertEquals("write", json.getString("operationType"))
        assertEquals("users/u1/subscriptions/UC_1", json.getString("path"))
        assertTrue(json.getString("error").contains("Missing or insufficient permissions."))
        val authInfo = json.getJSONObject("authInfo")
        assertTrue(authInfo.has("providerInfo"))
    }

    @Test
    fun `formatFriendlyFirestoreError returns readable Russian messages`() {
        val permEx = FirebaseFirestoreException(
            "Missing or insufficient permissions.",
            FirebaseFirestoreException.Code.PERMISSION_DENIED
        )
        val netEx = FirebaseFirestoreException(
            "Unavailable",
            FirebaseFirestoreException.Code.UNAVAILABLE
        )
        val permMsg = formatFriendlyFirestoreError(permEx, "users/u1/watchLater/v1")
        val netMsg = formatFriendlyFirestoreError(netEx, "users/u1")
        assertTrue(permMsg.contains("Нет прав доступа"))
        assertTrue(permMsg.contains("v1"))
        assertTrue(netMsg.contains("временно недоступен"))
    }

    @Test
    fun `updateSyncId updates playlists and smart collections without deleting items`() = runBlocking {
        db.videoDao().upsertVideo(
            VideoEntity(
                videoId = "vid_keep",
                title = "Keep Me",
                url = "https://www.youtube.com/watch?v=vid_keep",
                channelId = "UC_1",
                channelName = "Channel",
                channelUrl = "",
                channelAvatarUrl = "",
                thumbnailUrl = "",
                durationSec = 100L,
                viewCount = 1L,
                uploadedAtText = "today",
                uploadedAtEpoch = 1000L,
                isShort = false,
                sourceType = "cache",
                cachedAt = 1000L
            )
        )
        val plId = db.playlistDao().insertPlaylist(
            PlaylistEntity(title = "Saved", createdAt = 1000L, updatedAt = 1000L, syncId = "")
        )
        db.playlistDao().insertPlaylistItem(
            PlaylistItemEntity(playlistId = plId, videoId = "vid_keep", sortOrder = 0, addedAt = 1000L)
        )
        db.playlistDao().updateSyncId(plId, "pl_sync_99")

        val updatedPl = db.playlistDao().getPlaylistById(plId)
        assertEquals("pl_sync_99", updatedPl?.syncId)
        assertEquals(1, db.playlistDao().getPlaylistItems(plId).size)

        val scId = db.smartCollectionDao().upsert(
            SmartCollectionEntity(title = "Docker", keywordsCsv = "docker", createdAt = 1000L, updatedAt = 1000L, syncId = "")
        )
        db.smartCollectionDao().updateSyncId(scId, "sc_sync_99")
        assertEquals("sc_sync_99", db.smartCollectionDao().getCollectionById(scId)?.syncId)
    }
}
