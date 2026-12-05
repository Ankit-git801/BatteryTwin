package com.ankit.batterytwin.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SampleDao {
    @Insert
    suspend fun insert(s: Sample): Long

    @Query("SELECT * FROM samples WHERE ts >= :from ORDER BY ts ASC")
    suspend fun since(from: Long): List<Sample>

    @Query("SELECT * FROM samples WHERE ts >= :from ORDER BY ts ASC")
    fun observeSince(from: Long): Flow<List<Sample>>

    @Query("SELECT * FROM samples ORDER BY ts DESC LIMIT 1")
    fun observeLatest(): Flow<Sample?>

    @Query("SELECT COUNT(*) FROM samples")
    fun observeCount(): Flow<Int>

    @Query("SELECT MIN(ts) FROM samples")
    suspend fun firstTs(): Long?

    @Query("DELETE FROM samples WHERE ts < :before")
    suspend fun prune(before: Long)

    @Query("DELETE FROM samples")
    suspend fun clear()
}

@Dao
interface ChargeDao {
    @Insert
    suspend fun insert(c: ChargeSession): Long

    @Update
    suspend fun update(c: ChargeSession)

    @Query("SELECT * FROM charge_sessions WHERE endTs IS NULL ORDER BY startTs DESC LIMIT 1")
    suspend fun open(): ChargeSession?

    @Query("SELECT * FROM charge_sessions ORDER BY startTs ASC")
    suspend fun all(): List<ChargeSession>

    @Query("SELECT * FROM charge_sessions ORDER BY startTs ASC")
    fun observeAll(): Flow<List<ChargeSession>>

    @Query("DELETE FROM charge_sessions")
    suspend fun clear()
}

@Dao
interface MissionDao {
    @Insert
    suspend fun insert(m: MissionRecord): Long

    @Update
    suspend fun update(m: MissionRecord)

    @Query("SELECT * FROM missions WHERE state = 0 ORDER BY id DESC LIMIT 1")
    fun observeActive(): Flow<MissionRecord?>

    @Query("SELECT * FROM missions WHERE state = 0 ORDER BY id DESC LIMIT 1")
    suspend fun active(): MissionRecord?

    @Query("SELECT * FROM missions ORDER BY id DESC")
    fun observeAll(): Flow<List<MissionRecord>>

    @Query("DELETE FROM missions")
    suspend fun clear()
}
