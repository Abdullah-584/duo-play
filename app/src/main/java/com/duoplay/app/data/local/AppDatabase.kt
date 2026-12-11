package com.duoplay.app.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import com.duoplay.app.domain.model.ChatMessage
import com.duoplay.app.domain.model.ChecklistItem
import com.duoplay.app.domain.model.DareRequest
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.GameMode
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.HeartTransaction
import com.duoplay.app.domain.model.MatchRecord
import com.duoplay.app.domain.model.Note
import com.duoplay.app.domain.model.Profile
import com.duoplay.app.domain.model.StreakRestoreRecord
import com.duoplay.app.domain.model.TreatRequest
import com.duoplay.app.domain.model.TreatStatus
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// ---------------------------------------------------------------------------
// Entities (offline cache mirrors of the Supabase tables in supabase/schema.sql)
// ---------------------------------------------------------------------------

@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val avatarInitials: String,
    val level: Int = 1,
    val xp: Int = 0,
    val coins: Int = 0,
    val heartsBalance: Int = 0,
    val createdAtEpochMs: Long = 0L,
)

@Entity(tableName = "matches")
data class MatchEntity(
    @PrimaryKey val id: String,
    val pairId: String,
    /** [GameType.id] (lowercase snake-case). */
    val gameType: String,
    val winnerId: String? = null,
    val scoreOne: Int = 0,
    val scoreTwo: Int = 0,
    val playedAtEpochMs: Long = 0L,
    /** [GameMode] name (LOCAL, ONLINE, BOT). */
    val mode: String = GameMode.LOCAL.name,
)

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val id: String,
    val pairId: String,
    val authorId: String,
    val title: String = "",
    val body: String = "",
    val isPinned: Boolean = false,
    val isChecklist: Boolean = false,
    /** JSON array of [ChecklistItem], encoded with kotlinx.serialization. */
    val checklistJson: String = "[]",
    val reminderEpochMs: Long? = null,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
)

@Entity(tableName = "chat_messages")
data class ChatEntity(
    @PrimaryKey val id: String,
    val pairId: String,
    val senderId: String,
    val text: String,
    val reaction: String? = null,
    val sentAtEpochMs: Long = 0L,
)

@Entity(tableName = "heart_transactions")
data class HeartTransactionEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val pairId: String,
    val amount: Int = 0,
    val reason: String = "",
    val matchId: String? = null,
    val createdAtEpochMs: Long = 0L,
)

@Entity(tableName = "treat_requests")
data class TreatEntity(
    @PrimaryKey val id: String,
    val pairId: String,
    val fromProfileId: String,
    val toProfileId: String,
    val treatId: String,
    val treatName: String,
    val cost: Int = 0,
    val customName: String? = null,
    /** [TreatStatus] name. */
    val status: String = TreatStatus.REQUESTED.name,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
)

@Entity(tableName = "dare_requests")
data class DareEntity(
    @PrimaryKey val id: String,
    val pairId: String,
    val fromProfileId: String,
    val toProfileId: String,
    val dareText: String,
    val sourceCardId: Int? = null,
    /** [DareStatus] name. */
    val status: String = DareStatus.SENT.name,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
)

@Entity(tableName = "streak_restores")
data class StreakRestoreEntity(
    @PrimaryKey val id: String,
    val pairId: String,
    val profileId: String,
    val restoredDate: String,
    val previousStreakDays: Int = 0,
    val cost: Int = 0,
    /** "yyyy-MM" month the restore counts against. */
    val monthKey: String,
    val createdAtEpochMs: Long = 0L,
)

// ---------------------------------------------------------------------------
// DAOs
// ---------------------------------------------------------------------------

@Dao
interface ProfileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ProfileEntity)

    @Query("SELECT * FROM profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProfileEntity?

    @Query("DELETE FROM profiles WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface MatchDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(match: MatchEntity)

    @Query("SELECT * FROM matches WHERE pairId = :pairId ORDER BY playedAtEpochMs DESC")
    suspend fun byPair(pairId: String): List<MatchEntity>

    @Query("DELETE FROM matches WHERE pairId = :pairId")
    suspend fun deleteByPair(pairId: String)
}

@Dao
interface NoteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: NoteEntity)

    @Query("SELECT * FROM notes WHERE pairId = :pairId ORDER BY updatedAtEpochMs DESC")
    suspend fun byPair(pairId: String): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): NoteEntity?

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ChatDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: ChatEntity)

    @Query("SELECT * FROM chat_messages WHERE pairId = :pairId ORDER BY sentAtEpochMs ASC")
    suspend fun byPair(pairId: String): List<ChatEntity>

    @Query("DELETE FROM chat_messages WHERE pairId = :pairId")
    suspend fun deleteByPair(pairId: String)
}

@Dao
interface HeartTransactionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(transaction: HeartTransactionEntity)

    @Query("SELECT * FROM heart_transactions WHERE profileId = :profileId ORDER BY createdAtEpochMs DESC")
    suspend fun byProfile(profileId: String): List<HeartTransactionEntity>

    @Query("SELECT * FROM heart_transactions WHERE pairId = :pairId ORDER BY createdAtEpochMs DESC")
    suspend fun byPair(pairId: String): List<HeartTransactionEntity>
}

@Dao
interface TreatDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(treat: TreatEntity)

    @Query("SELECT * FROM treat_requests WHERE pairId = :pairId ORDER BY createdAtEpochMs DESC")
    suspend fun byPair(pairId: String): List<TreatEntity>

    @Query("SELECT * FROM treat_requests WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TreatEntity?

    @Query("UPDATE treat_requests SET status = :status, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAtEpochMs: Long)
}

@Dao
interface DareDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(dare: DareEntity)

    @Query("SELECT * FROM dare_requests WHERE pairId = :pairId ORDER BY createdAtEpochMs DESC")
    suspend fun byPair(pairId: String): List<DareEntity>

    @Query("SELECT * FROM dare_requests WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DareEntity?

    @Query("UPDATE dare_requests SET status = :status, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAtEpochMs: Long)
}

@Dao
interface StreakRestoreDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(restore: StreakRestoreEntity)

    @Query("SELECT * FROM streak_restores WHERE pairId = :pairId AND monthKey = :monthKey ORDER BY createdAtEpochMs DESC")
    suspend fun byPairAndMonth(pairId: String, monthKey: String): List<StreakRestoreEntity>
}

// ---------------------------------------------------------------------------
// Database
// ---------------------------------------------------------------------------

/**
 * Room database for the offline cache (version 2). The local repositories
 * keep an in-memory list as the source of truth and mirror writes into
 * these tables so matches, notes and chat survive an app restart with no
 * Supabase keys configured. Built in [AppModule] with
 * fallbackToDestructiveMigration for v1.
 */
@Database(
    entities = [
        ProfileEntity::class,
        MatchEntity::class,
        NoteEntity::class,
        ChatEntity::class,
        HeartTransactionEntity::class,
        TreatEntity::class,
        DareEntity::class,
        StreakRestoreEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun matchDao(): MatchDao
    abstract fun noteDao(): NoteDao
    abstract fun chatDao(): ChatDao
    abstract fun heartTransactionDao(): HeartTransactionDao
    abstract fun treatDao(): TreatDao
    abstract fun dareDao(): DareDao
    abstract fun streakRestoreDao(): StreakRestoreDao
}

// ---------------------------------------------------------------------------
// Mappings between entities and domain models
// ---------------------------------------------------------------------------

fun ProfileEntity.toDomain(): Profile = Profile(
    id = id,
    displayName = displayName,
    avatarInitials = avatarInitials,
    level = level,
    xp = xp,
    coins = coins,
    heartsBalance = heartsBalance,
    createdAtEpochMs = createdAtEpochMs,
)

fun Profile.toEntity(): ProfileEntity = ProfileEntity(
    id = id,
    displayName = displayName,
    avatarInitials = avatarInitials,
    level = level,
    xp = xp,
    coins = coins,
    heartsBalance = heartsBalance,
    createdAtEpochMs = createdAtEpochMs,
)

fun MatchEntity.toDomain(): MatchRecord = MatchRecord(
    id = id,
    pairId = pairId,
    gameType = GameType.fromId(gameType) ?: GameType.TIC_TAC_TOE,
    winnerId = winnerId,
    scoreOne = scoreOne,
    scoreTwo = scoreTwo,
    playedAtEpochMs = playedAtEpochMs,
    mode = runCatching { GameMode.valueOf(mode) }.getOrDefault(GameMode.LOCAL),
)

fun MatchRecord.toEntity(): MatchEntity = MatchEntity(
    id = id,
    pairId = pairId,
    gameType = gameType.id,
    winnerId = winnerId,
    scoreOne = scoreOne,
    scoreTwo = scoreTwo,
    playedAtEpochMs = playedAtEpochMs,
    mode = mode.name,
)

fun NoteEntity.toDomain(): Note = Note(
    id = id,
    pairId = pairId,
    authorId = authorId,
    title = title,
    body = body,
    isPinned = isPinned,
    isChecklist = isChecklist,
    checklistItems = runCatching {
        Json.decodeFromString<List<ChecklistItem>>(checklistJson)
    }.getOrDefault(emptyList()),
    reminderEpochMs = reminderEpochMs,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun Note.toEntity(): NoteEntity = NoteEntity(
    id = id,
    pairId = pairId,
    authorId = authorId,
    title = title,
    body = body,
    isPinned = isPinned,
    isChecklist = isChecklist,
    checklistJson = Json.encodeToString(checklistItems),
    reminderEpochMs = reminderEpochMs,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun ChatEntity.toDomain(): ChatMessage = ChatMessage(
    id = id,
    pairId = pairId,
    senderId = senderId,
    text = text,
    reaction = reaction,
    sentAtEpochMs = sentAtEpochMs,
)

fun ChatMessage.toEntity(): ChatEntity = ChatEntity(
    id = id,
    pairId = pairId,
    senderId = senderId,
    text = text,
    reaction = reaction,
    sentAtEpochMs = sentAtEpochMs,
)

fun HeartTransactionEntity.toDomain(): HeartTransaction = HeartTransaction(
    id = id,
    profileId = profileId,
    pairId = pairId,
    amount = amount,
    reason = reason,
    matchId = matchId,
    createdAtEpochMs = createdAtEpochMs,
)

fun HeartTransaction.toEntity(): HeartTransactionEntity = HeartTransactionEntity(
    id = id,
    profileId = profileId,
    pairId = pairId,
    amount = amount,
    reason = reason,
    matchId = matchId,
    createdAtEpochMs = createdAtEpochMs,
)

fun TreatEntity.toDomain(): TreatRequest = TreatRequest(
    id = id,
    pairId = pairId,
    fromProfileId = fromProfileId,
    toProfileId = toProfileId,
    treatId = treatId,
    treatName = treatName,
    cost = cost,
    customName = customName,
    status = runCatching { TreatStatus.valueOf(status) }.getOrDefault(TreatStatus.REQUESTED),
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun TreatRequest.toEntity(): TreatEntity = TreatEntity(
    id = id,
    pairId = pairId,
    fromProfileId = fromProfileId,
    toProfileId = toProfileId,
    treatId = treatId,
    treatName = treatName,
    cost = cost,
    customName = customName,
    status = status.name,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun DareEntity.toDomain(): DareRequest = DareRequest(
    id = id,
    pairId = pairId,
    fromProfileId = fromProfileId,
    toProfileId = toProfileId,
    dareText = dareText,
    sourceCardId = sourceCardId,
    status = runCatching { DareStatus.valueOf(status) }.getOrDefault(DareStatus.SENT),
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun DareRequest.toEntity(): DareEntity = DareEntity(
    id = id,
    pairId = pairId,
    fromProfileId = fromProfileId,
    toProfileId = toProfileId,
    dareText = dareText,
    sourceCardId = sourceCardId,
    status = status.name,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun StreakRestoreEntity.toDomain(): StreakRestoreRecord = StreakRestoreRecord(
    id = id,
    pairId = pairId,
    profileId = profileId,
    restoredDate = restoredDate,
    previousStreakDays = previousStreakDays,
    cost = cost,
    monthKey = monthKey,
    createdAtEpochMs = createdAtEpochMs,
)

fun StreakRestoreRecord.toEntity(): StreakRestoreEntity = StreakRestoreEntity(
    id = id,
    pairId = pairId,
    profileId = profileId,
    restoredDate = restoredDate,
    previousStreakDays = previousStreakDays,
    cost = cost,
    monthKey = monthKey,
    createdAtEpochMs = createdAtEpochMs,
)
