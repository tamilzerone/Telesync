package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderScheduleDao {
    @Query("SELECT * FROM reminder_schedules ORDER BY isEnabled DESC, createdAt DESC")
    fun observeAll(): Flow<List<ReminderScheduleEntity>>

    @Query("SELECT * FROM reminder_schedules ORDER BY isEnabled DESC, createdAt DESC")
    suspend fun getAllSnapshot(): List<ReminderScheduleEntity>

    @Query("SELECT * FROM reminder_schedules WHERE id = :id")
    suspend fun getById(id: Long): ReminderScheduleEntity?

    @Query("SELECT * FROM reminder_schedules WHERE isEnabled = 1")
    suspend fun getAllEnabled(): List<ReminderScheduleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(schedule: ReminderScheduleEntity): Long

    @Update
    suspend fun update(schedule: ReminderScheduleEntity)

    @Query("UPDATE reminder_schedules SET isEnabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE reminder_schedules SET skipNextRun = :skip WHERE id = :id")
    suspend fun setSkipNextRun(id: Long, skip: Boolean)

    @Query(
        """
        UPDATE reminder_schedules
        SET lastSentAt = :sentAt,
            sentCount = sentCount + :incrementCount,
            lastStatus = :status,
            lastError = :error,
            lastTelegramMessageId = COALESCE(:newMessageId, lastTelegramMessageId)
        WHERE id = :id
        """
    )
    suspend fun recordDispatchResult(
        id: Long,
        sentAt: Long,
        incrementCount: Int,
        status: String,
        error: String?,
        newMessageId: Long? = null
    )

    @Query("DELETE FROM reminder_schedules WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface DeliveryLogDao {
    @Query("SELECT * FROM delivery_logs ORDER BY timestamp DESC LIMIT 250")
    fun observeRecentLogs(): Flow<List<DeliveryLogEntity>>

    @Query("SELECT * FROM delivery_logs ORDER BY timestamp DESC")
    suspend fun getAllSnapshot(): List<DeliveryLogEntity>

    @Query("SELECT * FROM delivery_logs WHERE status = 'SENT' ORDER BY timestamp DESC LIMIT 1")
    fun observeLastSuccessfulLog(): Flow<DeliveryLogEntity?>

    @Query("SELECT * FROM delivery_logs WHERE status = 'SENT' ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLastSuccessfulSnapshot(): DeliveryLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: DeliveryLogEntity): Long

    @Query("DELETE FROM delivery_logs")
    suspend fun clearAll()
}

@Dao
interface TelegramGroupDao {
    @Query("SELECT * FROM telegram_groups ORDER BY name ASC")
    fun observeAll(): Flow<List<TelegramGroupEntity>>

    @Query("SELECT * FROM telegram_groups ORDER BY name ASC")
    suspend fun getAllSnapshot(): List<TelegramGroupEntity>

    @Query("SELECT * FROM telegram_groups WHERE id = :id")
    suspend fun getById(id: Long): TelegramGroupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(group: TelegramGroupEntity): Long

    @Update
    suspend fun update(group: TelegramGroupEntity)

    @Query("DELETE FROM telegram_groups WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface MessageTemplateDao {
    @Query("SELECT * FROM message_templates ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MessageTemplateEntity>>

    @Query("SELECT * FROM message_templates ORDER BY createdAt DESC")
    suspend fun getAllSnapshot(): List<MessageTemplateEntity>

    @Query("SELECT COUNT(*) FROM message_templates")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(template: MessageTemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(templates: List<MessageTemplateEntity>)

    @Update
    suspend fun update(template: MessageTemplateEntity)

    @Query("DELETE FROM message_templates WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface HolidayDateDao {
    @Query("SELECT * FROM holiday_dates ORDER BY dateIso ASC")
    fun observeAll(): Flow<List<HolidayDateEntity>>

    @Query("SELECT * FROM holiday_dates ORDER BY dateIso ASC")
    suspend fun getAllSnapshot(): List<HolidayDateEntity>

    @Query("SELECT * FROM holiday_dates WHERE dateIso = :dateIso LIMIT 1")
    suspend fun findByDate(dateIso: String): HolidayDateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(holiday: HolidayDateEntity): Long

    @Query("DELETE FROM holiday_dates WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface TeamMemberDao {
    @Query("SELECT * FROM team_members ORDER BY isActive DESC, name ASC")
    fun observeAll(): Flow<List<TeamMemberEntity>>

    @Query("SELECT * FROM team_members ORDER BY isActive DESC, name ASC")
    suspend fun getAllSnapshot(): List<TeamMemberEntity>

    @Query("SELECT * FROM team_members WHERE isActive = 1 ORDER BY name ASC")
    suspend fun getActiveMembers(): List<TeamMemberEntity>

    @Query("SELECT * FROM team_members WHERE telegramUserId = :telegramUserId LIMIT 1")
    suspend fun findByTelegramUserId(telegramUserId: String): TeamMemberEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(member: TeamMemberEntity): Long

    @Update
    suspend fun update(member: TeamMemberEntity)

    @Query("UPDATE team_members SET isActive = :active WHERE id = :id")
    suspend fun setActive(id: Long, active: Boolean)

    @Query("DELETE FROM team_members WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CollectedReportDao {
    @Query("SELECT * FROM collected_reports ORDER BY receivedAt DESC LIMIT 300")
    fun observeRecentReports(): Flow<List<CollectedReportEntity>>

    @Query("SELECT * FROM collected_reports ORDER BY receivedAt DESC")
    suspend fun getAllSnapshot(): List<CollectedReportEntity>

    @Query("SELECT * FROM collected_reports WHERE receivedAt >= :sinceMillis ORDER BY receivedAt DESC")
    suspend fun getReportsSince(sinceMillis: Long): List<CollectedReportEntity>

    @Query("SELECT COUNT(*) FROM collected_reports WHERE chatId = :chatId AND telegramMessageId = :messageId")
    suspend fun countByMessage(chatId: String, messageId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(report: CollectedReportEntity): Long

    @Query("DELETE FROM collected_reports")
    suspend fun clearAll()
}

@Dao
interface PollRecordDao {
    @Query("SELECT * FROM poll_records ORDER BY createdAt DESC LIMIT 100")
    fun observeRecentPolls(): Flow<List<PollRecordEntity>>

    @Query("SELECT * FROM poll_records WHERE pollId = :pollId LIMIT 1")
    suspend fun getById(pollId: String): PollRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(poll: PollRecordEntity)

    @Query("DELETE FROM poll_records WHERE pollId = :pollId")
    suspend fun deleteById(pollId: String)

    @Query("SELECT * FROM poll_records ORDER BY createdAt DESC LIMIT 100")
    suspend fun getAllSnapshot(): List<PollRecordEntity>
}

@Dao
interface AckRecordDao {
    @Query("SELECT * FROM ack_records ORDER BY clickedAt DESC LIMIT 300")
    fun observeRecentAcks(): Flow<List<AckRecordEntity>>

    @Query("SELECT * FROM ack_records ORDER BY clickedAt DESC LIMIT 300")
    suspend fun getAllSnapshot(): List<AckRecordEntity>

    @Query("SELECT COUNT(*) FROM ack_records WHERE callbackQueryId = :callbackQueryId")
    suspend fun countByCallbackId(callbackQueryId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: AckRecordEntity): Long

    @Query("DELETE FROM ack_records")
    suspend fun clearAll()
}
