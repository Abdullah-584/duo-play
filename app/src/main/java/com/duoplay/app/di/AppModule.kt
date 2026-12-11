package com.duoplay.app.di

import android.content.Context
import androidx.room.Room
import com.duoplay.app.data.local.AppDatabase
import com.duoplay.app.data.local.PreferencesStore
import com.duoplay.app.data.remote.SupabaseConfig
import com.duoplay.app.data.repository.LocalAuthRepository
import com.duoplay.app.data.repository.LocalChatRepository
import com.duoplay.app.data.repository.LocalDailyRepository
import com.duoplay.app.data.repository.LocalHeartsRepository
import com.duoplay.app.data.repository.LocalLiveMatchRepository
import com.duoplay.app.data.repository.LocalMatchRepository
import com.duoplay.app.data.repository.LocalNotesRepository
import com.duoplay.app.data.repository.LocalPairingRepository
import com.duoplay.app.data.repository.LocalStreakRepository
import com.duoplay.app.data.repository.SupabaseAuthRepository
import com.duoplay.app.data.repository.SupabaseChatRepository
import com.duoplay.app.data.repository.SupabaseHeartsRepository
import com.duoplay.app.data.repository.SupabaseLiveMatchRepository
import com.duoplay.app.data.repository.SupabaseMatchRepository
import com.duoplay.app.data.repository.SupabaseNotesRepository
import com.duoplay.app.data.repository.SupabasePairingRepository
import com.duoplay.app.domain.repository.AuthRepository
import com.duoplay.app.domain.repository.ChatRepository
import com.duoplay.app.domain.repository.DailyRepository
import com.duoplay.app.domain.repository.HeartsRepository
import com.duoplay.app.domain.repository.LiveMatchRepository
import com.duoplay.app.domain.repository.MatchRepository
import com.duoplay.app.domain.repository.NotesRepository
import com.duoplay.app.domain.repository.PairingRepository
import com.duoplay.app.domain.repository.StreakRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt bindings for the data layer.
 *
 * Repository selection is a runtime check, not a build-time one: each
 * provider returns the Supabase implementation when
 * [SupabaseConfig.isConfigured] is true (a real URL and anon key were
 * supplied through local.properties) and the local offline implementation
 * otherwise. The app therefore runs fully offline on a fresh checkout and
 * switches to synced Supabase storage as soon as keys are added, with no
 * code change and no rebuild flag.
 *
 * Streaks and daily content have only local implementations: streaks are
 * computed from the locally stored last-played date, and daily challenges
 * are deterministic per date, so both players compute the same content
 * without a server round-trip. Their progress is kept in memory for now.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun providePreferencesStore(@ApplicationContext context: Context): PreferencesStore =
        PreferencesStore(context)

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "duoplay.db")
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    @Singleton
    fun provideAuthRepository(prefs: PreferencesStore): AuthRepository =
        if (SupabaseConfig.isConfigured()) SupabaseAuthRepository() else LocalAuthRepository(prefs)

    @Provides
    @Singleton
    fun providePairingRepository(prefs: PreferencesStore): PairingRepository =
        if (SupabaseConfig.isConfigured()) SupabasePairingRepository() else LocalPairingRepository(prefs)

    @Provides
    @Singleton
    fun provideMatchRepository(pairingRepository: PairingRepository, db: AppDatabase): MatchRepository =
        if (SupabaseConfig.isConfigured()) {
            SupabaseMatchRepository(pairingRepository)
        } else {
            LocalMatchRepository(pairingRepository, db)
        }

    @Provides
    @Singleton
    fun provideNotesRepository(db: AppDatabase): NotesRepository =
        if (SupabaseConfig.isConfigured()) SupabaseNotesRepository() else LocalNotesRepository(db)

    @Provides
    @Singleton
    fun provideChatRepository(db: AppDatabase): ChatRepository =
        if (SupabaseConfig.isConfigured()) SupabaseChatRepository() else LocalChatRepository(db)

    @Provides
    @Singleton
    fun provideLiveMatchRepository(): LiveMatchRepository =
        if (SupabaseConfig.isConfigured()) SupabaseLiveMatchRepository() else LocalLiveMatchRepository()

    @Provides
    @Singleton
    fun provideStreakRepository(prefs: PreferencesStore): StreakRepository =
        LocalStreakRepository(prefs)

    @Provides
    @Singleton
    fun provideDailyRepository(): DailyRepository =
        LocalDailyRepository()

    @Provides
    @Singleton
    fun provideHeartsRepository(prefs: PreferencesStore, db: AppDatabase): HeartsRepository =
        if (SupabaseConfig.isConfigured()) {
            SupabaseHeartsRepository(prefs)
        } else {
            LocalHeartsRepository(prefs, db)
        }
}
