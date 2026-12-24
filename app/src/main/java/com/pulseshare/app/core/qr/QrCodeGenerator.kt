package com.pulseshare.app.core.qr

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

object QrCodeGenerator {

    fun generateBitmap(
        content: String,
        sizePx: Int = 512,
        foregroundColor: Int = Color.parseColor("#0A0F1E"),
        backgroundColor: Int = Color.WHITE
    ): Bitmap? {
        if (content.isBlank()) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 1
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix.get(x, y)) foregroundColor else backgroundColor
                }
            }
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            }
        }.getOrNull()
    }

    fun buildPairingPayload(
        hosts: List<String>,
        port: Int,
        pin: String,
        deviceName: String,
        ssid: String? = null,
        password: String? = null
    ): String {
        fun quote(value: String) = buildString {
            append('"')
            value.forEach {
                when {
                    it == '"' || it == '\\' -> append('\\').append(it)
                    it < ' ' -> append(' ')
                    else -> append(it)
                }
            }
            append('"')
        }
        val list = hosts.joinToString(",", "[", "]") { quote(it) }
        return """{"app":"PulseShare","hosts":$list,"port":$port,"pin":${quote(pin)},""" +
            """"name":${quote(deviceName)},"ssid":${quote(ssid.orEmpty())},"pass":${quote(password.orEmpty())}}"""
    }
}
