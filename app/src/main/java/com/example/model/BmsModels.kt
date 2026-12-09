package com.example.model

enum class BmsProtocolType(val displayName: String) {
    GREEN_OE("GreenOE"),
    JBD("JBD"),
    DALY("Daly")
}

enum class ProtocolDetectionHint {
    GREEN_OE_SERVICE,
    JBD_SERVICE,
    DALY_OR_GENERIC
}

enum class ChargeFlowState {
    CHARGING,
    DISCHARGING,
    STANDBY
}

enum class TemperatureLevel {
    COLD,
    NORMAL,
    WARM,
    HOT
}

data class BmsTelemetry(
    val hasLiveData: Boolean = false,
    val protocolType: BmsProtocolType? = null,
    val socPercent: Double = 0.0,
    val totalVoltageV: Double = 0.0,
    val currentA: Double = 0.0,
    val maxTempC: Int = 0,
    val hasTempData: Boolean = false,
    val chargeMosfetActive: Boolean = false,
    val dischargeMosfetActive: Boolean = false,
    val hasSwitchState: Boolean = false,
    val lastUpdatedMillis: Long = 0L
) {
    /** Potencia calculada en Watts (V * A). Positivo = carga, negativo = descarga. */
    val powerWatts: Double
        get() = totalVoltageV * currentA

    val protocolName: String?
        get() = protocolType?.displayName

    val chargeFlowState: ChargeFlowState
        get() = when {
            !hasLiveData -> ChargeFlowState.STANDBY
            currentA > 0.2 -> ChargeFlowState.CHARGING
            currentA < -0.2 -> ChargeFlowState.DISCHARGING
            else -> ChargeFlowState.STANDBY
        }

    val temperatureLevel: TemperatureLevel
        get() = when {
            maxTempC <= 5 -> TemperatureLevel.COLD
            maxTempC >= 45 -> TemperatureLevel.HOT
            maxTempC >= 36 -> TemperatureLevel.WARM
            else -> TemperatureLevel.NORMAL
        }
}

data class GattChannelInfo(
    val serviceUuid: String,
    val txCharacteristicUuid: String,
    val rxCharacteristicUuid: String,
    val detectionHint: ProtocolDetectionHint = ProtocolDetectionHint.DALY_OR_GENERIC
)

data class DiscoveredBleDevice(
    val name: String,
    val address: String,
    val rssi: Int
)

sealed interface BleConnectionState {
    data object Disconnected : BleConnectionState
    data class Connecting(val deviceName: String, val deviceAddress: String) : BleConnectionState
    data class DiscoveringServices(val deviceName: String, val deviceAddress: String) : BleConnectionState
    data class Connected(
        val deviceName: String,
        val deviceAddress: String,
        val gattInfo: GattChannelInfo
    ) : BleConnectionState
    data class Error(val message: String) : BleConnectionState
}
