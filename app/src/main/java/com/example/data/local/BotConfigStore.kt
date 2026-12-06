package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.BotConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.botConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "telepulse_bot_config"
)

class BotConfigStore(private val context: Context) {
    private object Keys {
        val BOT_TOKEN = stringPreferencesKey("telegram_bot_token")
        val DEFAULT_CHAT_ID = stringPreferencesKey("telegram_default_chat_id")
        val BOT_USERNAME = stringPreferencesKey("telegram_bot_username")
        val BOT_DISPLAY_NAME = stringPreferencesKey("telegram_bot_display_name")
        val NOTIFY_ON_SEND = booleanPreferencesKey("notify_on_send")
        val SCHEDULER_PAUSED = booleanPreferencesKey("scheduler_paused")
        val TEMPLATES_SEEDED = booleanPreferencesKey("templates_seeded")
        val LAST_UPDATE_OFFSET = androidx.datastore.preferences.core.longPreferencesKey("last_update_offset")
    }

    val configFlow: Flow<BotConfig> = context.botConfigDataStore.data.map { prefs ->
        val rawStored = prefs[Keys.BOT_TOKEN].orEmpty()
        BotConfig(
            botToken = TokenCryptoManager.decrypt(rawStored),
            defaultChatId = prefs[Keys.DEFAULT_CHAT_ID].orEmpty(),
            botUsername = prefs[Keys.BOT_USERNAME].orEmpty(),
            botDisplayName = prefs[Keys.BOT_DISPLAY_NAME].orEmpty(),
            notifyOnSend = prefs[Keys.NOTIFY_ON_SEND] ?: true,
            isSchedulerPaused = prefs[Keys.SCHEDULER_PAUSED] ?: false
        )
    }

    suspend fun getConfig(): BotConfig = configFlow.first()

    suspend fun getLastUpdateOffset(): Long =
        context.botConfigDataStore.data.first()[Keys.LAST_UPDATE_OFFSET] ?: 0L

    suspend fun saveLastUpdateOffset(offset: Long) {
        context.botConfigDataStore.edit { prefs ->
            prefs[Keys.LAST_UPDATE_OFFSET] = offset
        }
    }

    suspend fun saveCredentials(botToken: String, defaultChatId: String) {
        context.botConfigDataStore.edit { prefs ->
            val cleanToken = com.example.data.model.ScheduleUtils.sanitizeBotToken(botToken)
            val cleanChatId = com.example.data.model.ScheduleUtils.sanitizeChatId(defaultChatId)
            val prevDecrypted = TokenCryptoManager.decrypt(prefs[Keys.BOT_TOKEN].orEmpty())
            prefs[Keys.BOT_TOKEN] = if (cleanToken.isEmpty()) {
                ""
            } else {
                TokenCryptoManager.encrypt(cleanToken)
            }
            prefs[Keys.DEFAULT_CHAT_ID] = cleanChatId
            if (cleanToken != prevDecrypted) {
                prefs[Keys.BOT_USERNAME] = ""
                prefs[Keys.BOT_DISPLAY_NAME] = ""
                prefs[Keys.LAST_UPDATE_OFFSET] = 0L
            }
        }
    }

    suspend fun clearCredentials() {
        context.botConfigDataStore.edit { prefs ->
            prefs.remove(Keys.BOT_TOKEN)
            prefs.remove(Keys.DEFAULT_CHAT_ID)
            prefs.remove(Keys.BOT_USERNAME)
            prefs.remove(Keys.BOT_DISPLAY_NAME)
            prefs[Keys.LAST_UPDATE_OFFSET] = 0L
        }
    }

    suspend fun updateVerifiedBotProfile(username: String, displayName: String) {
        context.botConfigDataStore.edit { prefs ->
            prefs[Keys.BOT_USERNAME] = username
            prefs[Keys.BOT_DISPLAY_NAME] = displayName
        }
    }

    suspend fun setNotifyOnSend(enabled: Boolean) {
        context.botConfigDataStore.edit { prefs ->
            prefs[Keys.NOTIFY_ON_SEND] = enabled
        }
    }

    suspend fun setSchedulerPaused(paused: Boolean) {
        context.botConfigDataStore.edit { prefs ->
            prefs[Keys.SCHEDULER_PAUSED] = paused
        }
    }

    suspend fun isTemplatesSeeded(): Boolean =
        context.botConfigDataStore.data.first()[Keys.TEMPLATES_SEEDED] ?: false

    suspend fun markTemplatesSeeded() {
        context.botConfigDataStore.edit { prefs ->
            prefs[Keys.TEMPLATES_SEEDED] = true
        }
    }
}
