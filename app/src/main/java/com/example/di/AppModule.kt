package com.example.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import com.example.R
import com.example.data.local.PureTubeDatabase
import com.example.data.local.dao.ChannelDao
import com.example.data.local.dao.DownloadDao
import com.example.data.local.dao.HiddenChannelDao
import com.example.data.local.dao.HistoryDao
import com.example.data.local.dao.PlaylistDao
import com.example.data.local.dao.SearchHistoryDao
import com.example.data.local.dao.SmartCollectionDao
import com.example.data.local.dao.VideoDao
import com.example.data.local.dao.WatchLaterDao
import com.example.data.remote.NewPipeExtractorGateway
import com.example.data.remote.SponsorBlockApi
import com.example.data.repository.AuthRepositoryImpl
import com.example.data.repository.ChannelRepositoryImpl
import com.example.data.repository.DownloadRepositoryImpl
import com.example.data.repository.LibraryRepositoryImpl
import com.example.data.repository.SearchRepositoryImpl
import com.example.data.repository.SettingsRepositoryImpl
import com.example.data.repository.SmartCollectionRepositoryImpl
import com.example.data.repository.VideoRepositoryImpl
import com.example.domain.gateway.SponsorBlockGateway
import com.example.domain.gateway.YouTubeExtractorGateway
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.ChannelRepository
import com.example.domain.repository.DownloadRepository
import com.example.domain.repository.LibraryRepository
import com.example.domain.repository.SearchRepository
import com.example.domain.repository.SettingsRepository
import com.example.domain.repository.SmartCollectionRepository
import com.example.domain.repository.VideoRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 96
            maxRequestsPerHost = 32
        }
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(okhttp3.ConnectionPool(32, 5, TimeUnit.MINUTES))
            .protocols(listOf(okhttp3.Protocol.HTTP_2, okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    @Provides
    @Singleton
    fun provideFirebaseAuth(): FirebaseAuth = FirebaseAuth.getInstance()

    @Provides
    @Singleton
    fun provideFirebaseFirestore(@ApplicationContext context: Context): FirebaseFirestore =
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))

    @Provides
    @Singleton
    fun provideWorkManager(@ApplicationContext context: Context): WorkManager =
        WorkManager.getInstance(context)

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): PureTubeDatabase =
        Room.databaseBuilder(
            context,
            PureTubeDatabase::class.java,
            "puretube.db"
        )
            .addMigrations(
                PureTubeDatabase.MIGRATION_1_2,
                PureTubeDatabase.MIGRATION_2_3,
                PureTubeDatabase.MIGRATION_3_4,
                PureTubeDatabase.MIGRATION_4_5,
                PureTubeDatabase.MIGRATION_1_5,
                PureTubeDatabase.MIGRATION_2_5,
                PureTubeDatabase.MIGRATION_3_5
            )
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides fun provideChannelDao(db: PureTubeDatabase): ChannelDao = db.channelDao()
    @Provides fun provideVideoDao(db: PureTubeDatabase): VideoDao = db.videoDao()
    @Provides fun provideHistoryDao(db: PureTubeDatabase): HistoryDao = db.historyDao()
    @Provides fun provideWatchLaterDao(db: PureTubeDatabase): WatchLaterDao = db.watchLaterDao()
    @Provides fun providePlaylistDao(db: PureTubeDatabase): PlaylistDao = db.playlistDao()
    @Provides fun provideDownloadDao(db: PureTubeDatabase): DownloadDao = db.downloadDao()
    @Provides fun provideSearchHistoryDao(db: PureTubeDatabase): SearchHistoryDao = db.searchHistoryDao()
    @Provides fun provideHiddenChannelDao(db: PureTubeDatabase): HiddenChannelDao = db.hiddenChannelDao()
    @Provides fun provideSmartCollectionDao(db: PureTubeDatabase): SmartCollectionDao = db.smartCollectionDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {

    @Binds @Singleton
    abstract fun bindExtractorGateway(impl: NewPipeExtractorGateway): YouTubeExtractorGateway

    @Binds @Singleton
    abstract fun bindSponsorBlockGateway(impl: SponsorBlockApi): SponsorBlockGateway

    @Binds @Singleton
    abstract fun bindVideoRepository(impl: VideoRepositoryImpl): VideoRepository

    @Binds @Singleton
    abstract fun bindChannelRepository(impl: ChannelRepositoryImpl): ChannelRepository

    @Binds @Singleton
    abstract fun bindLibraryRepository(impl: LibraryRepositoryImpl): LibraryRepository

    @Binds @Singleton
    abstract fun bindDownloadRepository(impl: DownloadRepositoryImpl): DownloadRepository

    @Binds @Singleton
    abstract fun bindSearchRepository(impl: SearchRepositoryImpl): SearchRepository

    @Binds @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds @Singleton
    abstract fun bindSmartCollectionRepository(impl: SmartCollectionRepositoryImpl): SmartCollectionRepository

    @Binds @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository
}
