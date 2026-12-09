package com.example.ble

/**
 * Sanitiza nombres publicitados por módulos BLE (especialmente ESP32 / GreenOE):
 * - Corta antes de cualquier byte nulo ('\u0000') de relleno.
 * - Elimina caracteres de control (código < 0x20 o 0x7F).
 * - Aplica trim() al resultado final.
 * Retorna null si no queda texto visible.
 */
fun sanitizeBleDeviceName(raw: String?): String? {
    if (raw == null) return null
    val nullIndex = raw.indexOf('\u0000')
    val truncated = if (nullIndex >= 0) raw.substring(0, nullIndex) else raw
    val cleaned = buildString(truncated.length) {
        for (ch in truncated) {
            val code = ch.code
            if (code >= 0x20 && code != 0x7F) {
                append(ch)
            }
        }
    }.trim()
    return cleaned.ifEmpty { null }
}
