package com.example

import com.example.data.export.BackupExportManager
import com.example.data.remote.TelegramApiService
import com.example.data.repository.TelegramRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityHardeningTest {

    @Test
    fun redactsTelegramBotTokensFromErrorStrings() {
        val leaked = "Failed to connect to https://api.telegram.org/bot123456789:ABCdefGHIjklMNOpqrsTUVwxyz012345/sendMessage"
        val sanitized = TelegramRepository.redactSensitiveTokens(leaked)
        assertNotNull(sanitized)
        assertFalse("Token must be stripped from error string", sanitized!!.contains("ABCdefGHIjklMNOpqrsTUVwxyz"))
        assertTrue("Redaction placeholder must appear", sanitized.contains("bot[REDACTED]"))
    }

    @Test
    fun neutralizesCsvFormulaInjectionIncludingLeadingWhitespace() {
        val manager = BackupExportManager(TelegramApiService.createMoshi())

        val directFormula = manager.csvCell("=CMD|' /C calc'!A0")
        assertTrue("Direct formula must be prefixed with single quote", directFormula.startsWith("\"'="))

        val spacedFormula = manager.csvCell("  =HYPERLINK(\"https://evil.example\")")
        assertTrue("Whitespace-prefixed formula must be neutralized", spacedFormula.startsWith("\"'  ="))

        val tabPrefixed = manager.csvCell("\t+SUM(A1:A2)")
        assertTrue("Tab-prefixed formula must be neutralized", tabPrefixed.startsWith("\"'"))

        val normalText = manager.csvCell("Morning Standup Completed")
        assertEquals("\"Morning Standup Completed\"", normalText)
    }

    @Test
    fun validatesAndBoundsImportedBackupPayloads() {
        val manager = BackupExportManager(TelegramApiService.createMoshi())

        // 1. Oversized backup (> 2 MB) must be rejected
        val hugeJson = "{" + " ".repeat(BackupExportManager.MAX_BACKUP_BYTES + 10) + "}"
        assertNull("Oversized backup JSON must be rejected", manager.parseBackupJson(hugeJson))

        // 2. Malformed Chat IDs, invalid holiday dates, and unknown enums must be filtered/normalized
        val craftedJson = """
            {
              "version": 1,
              "schedules": [
                {
                  "title": "Valid Standup",
                  "message": "Hello team",
                  "chatIdOverride": "-1001234567890",
                  "intervalValue": 1,
                  "intervalUnit": "INVALID_UNIT",
                  "startHour": 99,
                  "startMinute": -5,
                  "parseMode": "SCRIPT_INJECT"
                },
                {
                  "title": "Bad Chat",
                  "message": "Should drop",
                  "chatIdOverride": "javascript:alert(1)"
                }
              ],
              "groups": [
                {"name": "Valid Group", "chatId": "-100999888777", "targetType": "GROUP"},
                {"name": "Invalid Chat", "chatId": "../etc/passwd", "targetType": "GROUP"}
              ],
              "holidays": [
                {"dateIso": "2026-12-25", "label": "Christmas"},
                {"dateIso": "not-a-date", "label": "Invalid"}
              ]
            }
        """.trimIndent()

        val parsed = manager.parseBackupJson(craftedJson)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.schedules.size)
        assertEquals("DAYS", parsed.schedules[0].intervalUnit)
        assertEquals("NONE", parsed.schedules[0].parseMode)
        assertEquals(23, parsed.schedules[0].startHour)
        assertEquals(0, parsed.schedules[0].startMinute)
        assertEquals(1, parsed.groups.size)
        assertEquals(1, parsed.holidays.size)
        assertEquals("2026-12-25", parsed.holidays[0].dateIso)
    }
}
