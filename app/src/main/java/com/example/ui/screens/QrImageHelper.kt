package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

private val RASTER_QR_DATA_URL_REGEX =
    Regex("^data:image/(png|jpeg|jpg|webp);base64,[A-Za-z0-9+/=]+$")

private const val MAX_QR_DATA_URL_LENGTH = 440_000

/**
 * Safely decodes a validated raster image Data URL (`data:image/png;base64,...`) into an [ImageBitmap].
 */
fun decodeQrDataUrlToImageBitmap(dataUrl: String): ImageBitmap? {
    val trimmed = dataUrl.trim()
    if (trimmed.isEmpty() || trimmed.length > MAX_QR_DATA_URL_LENGTH) return null
    if (!RASTER_QR_DATA_URL_REGEX.matches(trimmed)) return null
    val base64Part = trimmed.substringAfter("base64,", "")
    if (base64Part.isEmpty()) return null
    return try {
        val bytes = Base64.decode(base64Part, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

/**
 * Reads an image selected via the zero-permission Android Photo Picker, scales it cleanly to <= 520px,
 * and encodes it as a compact raster Data URL (< 440 KB) compatible with Firestore & Web Portal.
 */
fun encodeUriToCompressedQrDataUrl(context: Context, uri: Uri): String? {
    return try {
        val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: return null

        val maxDim = 520f
        val largest = max(rawBitmap.width, rawBitmap.height).toFloat().coerceAtLeast(1f)
        val scale = min(1f, maxDim / largest)
        val targetW = (rawBitmap.width * scale).toInt().coerceAtLeast(64)
        val targetH = (rawBitmap.height * scale).toInt().coerceAtLeast(64)
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(rawBitmap, targetW, targetH, true)
        } else {
            rawBitmap
        }

        val pngOut = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.PNG, 100, pngOut)
        val pngDataUrl = "data:image/png;base64," + Base64.encodeToString(pngOut.toByteArray(), Base64.NO_WRAP)
        if (pngDataUrl.length <= MAX_QR_DATA_URL_LENGTH) {
            return pngDataUrl
        }

        for (quality in listOf(88, 76, 64)) {
            val jpgOut = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, jpgOut)
            val jpgDataUrl = "data:image/jpeg;base64," + Base64.encodeToString(jpgOut.toByteArray(), Base64.NO_WRAP)
            if (jpgDataUrl.length <= MAX_QR_DATA_URL_LENGTH) {
                return jpgDataUrl
            }
        }
        null
    } catch (_: Exception) {
        null
    }
}
