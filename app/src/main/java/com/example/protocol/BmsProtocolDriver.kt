package com.example.protocol

import com.example.model.BmsProtocolType
import com.example.model.BmsTelemetry

/**
 * Interfaz común para drivers de protocolos BMS sobre BLE (GreenOE, JBD y Daly).
 * Cada driver gestiona su propio reensamblaje de fragmentos, sondeo y control de MOSFETs,
 * entregando siempre el estado unificado en [BmsTelemetry].
 */
interface BmsProtocolDriver {
    val protocolType: BmsProtocolType

    val protocolName: String
        get() = protocolType.displayName

    /** Tiempo de espera tras habilitar notificaciones BLE antes de enviar el primer comando. */
    val initialDelayMs: Long
        get() = 0L

    /** Intervalo entre ciclos completos de consulta periódica. */
    val pollIntervalMs: Long

    /** Pausa entre comandos consecutivos dentro de un mismo ciclo. */
    val interCommandDelayMs: Long

    /** Reinicia el buffer de reensamblaje interno. */
    fun reset()

    /** Construye las tramas TX del ciclo de sondeo. */
    fun buildPollingCommands(
        deviceName: String,
        timestampMs: Long = System.currentTimeMillis()
    ): List<ByteArray>

    /**
     * Alimenta un fragmento RX crudo recibido desde la característica Notify.
     * Retorna un nuevo [BmsTelemetry] actualizado si se decodificó al menos una trama válida,
     * o null si aún faltan bytes o la trama no corresponde al protocolo.
     */
    fun onRawBytesReceived(
        chunk: ByteArray,
        current: BmsTelemetry,
        nowMillis: Long = System.currentTimeMillis()
    ): BmsTelemetry?

    /** Construye la trama TX para encender o apagar la carga (MOSFET de Carga). */
    fun buildChargeSwitchCommand(
        enable: Boolean,
        current: BmsTelemetry,
        deviceName: String,
        timestampMs: Long = System.currentTimeMillis()
    ): ByteArray

    /** Construye la trama TX para encender o apagar la descarga (MOSFET de Descarga). */
    fun buildDischargeSwitchCommand(
        enable: Boolean,
        current: BmsTelemetry,
        deviceName: String,
        timestampMs: Long = System.currentTimeMillis()
    ): ByteArray

    /** Trama opcional para confirmar el estado de MOSFETs inmediatamente tras un cambio. */
    fun buildSwitchRefreshCommand(
        deviceName: String,
        timestampMs: Long = System.currentTimeMillis()
    ): ByteArray? = null
}
