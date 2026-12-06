package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ReminderScheduleEntity::class,
        DeliveryLogEntity::class,
        TelegramGroupEntity::class,
        MessageTemplateEntity::class,
        HolidayDateEntity::class,
        TeamMemberEntity::class,
        CollectedReportEntity::class,
        PollRecordEntity::class,
        AckRecordEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun reminderScheduleDao(): ReminderScheduleDao
    abstract fun deliveryLogDao(): DeliveryLogDao
    abstract fun telegramGroupDao(): TelegramGroupDao
    abstract fun messageTemplateDao(): MessageTemplateDao
    abstract fun holidayDateDao(): HolidayDateDao
    abstract fun teamMemberDao(): TeamMemberDao
    abstract fun collectedReportDao(): CollectedReportDao
    abstract fun pollRecordDao(): PollRecordDao
    abstract fun ackRecordDao(): AckRecordDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "telepulse_schedules.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
