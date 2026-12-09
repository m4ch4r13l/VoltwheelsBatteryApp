package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ble.DalyBleManager
import com.example.model.BleConnectionState
import com.example.model.BmsProtocolType
import com.example.model.BmsTelemetry
import com.example.model.DiscoveredBleDevice
import com.example.model.ProtocolDetectionHint
import com.example.protocol.BmsProtocolDriver
import com.example.protocol.DalyBmsDriver
import com.example.protocol.GreenOeBmsDriver
import com.example.protocol.JbdGenericBmsDriver
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class BmsUiState(
    val connectionState: BleConnectionState = BleConnectionState.Disconnected,
    val activeProtocol: BmsProtocolType? = null,
    val telemetry: BmsTelemetry = BmsTelemetry(),
    val feedbackMessage: String? = null,
    val isChargeSwitchPending: Boolean = false,
    val isDischargeSwitchPending: Boolean = false,
    val isScannerOpen: Boolean = false,
    val isScanning: Boolean = false,
    val discoveredDevices: List<DiscoveredBleDevice> = emptyList(),
    val isBleSupported: Boolean = true,
    val isBluetoothEnabled: Boolean = true,
    val hasBlePermissions: Boolean = false
) {
    val isConnected: Boolean
        get() = connectionState is BleConnectionState.Connected
}

class BmsViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val SWITCH_CONFIRM_DELAY_MS = 300L
    }

    private val bleManager = DalyBleManager(application.applicationContext)

    private val greenOeDriver = GreenOeBmsDriver()
    private val jbdDriver = JbdGenericBmsDriver()
    private val dalyDriver = DalyBmsDriver()

    @Volatile
    private var activeDriver: BmsProtocolDriver? = null
    @Volatile
    private var jbdProbeConfirmed: Boolean = false

    private var pollingJob: Job? = null
    private var probeFallbackJob: Job? = null

    private val _uiState = MutableStateFlow(
        BmsUiState(
            isBleSupported = bleManager.isBleSupported,
            isBluetoothEnabled = bleManager.isBluetoothEnabled,
            hasBlePermissions = bleManager.hasBlePermissions()
        )
    )
    val uiState: StateFlow<BmsUiState> = _uiState.asStateFlow()

    init {
        observeBleState()
        observeIncomingBleChunks()
    }

    private fun observeBleState() {
        viewModelScope.launch {
            bleManager.connectionState.collect { bleState ->
                _uiState.update { it.copy(connectionState = bleState) }
                when (bleState) {
                    is BleConnectionState.Connected -> {
                        _uiState.update {
                            it.copy(
                                isScannerOpen = false,
                                isChargeSwitchPending = false,
                                isDischargeSwitchPending = false
                            )
                        }
                        onConnectedStartProtocol(bleState)
                    }
                    is BleConnectionState.Disconnected,
                    is BleConnectionState.Error -> {
                        stopProtocolJobs()
                        resetAllDrivers()
                        activeDriver = null
                        _uiState.update {
                            it.copy(
                                activeProtocol = null,
                                telemetry = BmsTelemetry(),
                                isChargeSwitchPending = false,
                                isDischargeSwitchPending = false
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }

        viewModelScope.launch {
            bleManager.isScanning.collect { scanning ->
                _uiState.update { it.copy(isScanning = scanning) }
            }
        }

        viewModelScope.launch {
            bleManager.scannedDevices.collect { devices ->
                _uiState.update { it.copy(discoveredDevices = devices) }
            }
        }
    }

    private fun observeIncomingBleChunks() {
        viewModelScope.launch {
            bleManager.incomingChunks.collect { chunk ->
                processRxChunk(chunk)
            }
        }
    }

    /**
     * Selección automática del driver BMS:
     * 1) Servicio GreenOE (d337a612-...) -> GreenOeBmsDriver inmediato (espera 350 ms antes del 1er TX).
     * 2) Servicio JBD (0000ff00-...) o nombre que NO empieza por "DL-" -> probar JbdGenericBmsDriver
     *    con DD A5 03 00 FF FD 77; si no llega respuesta válida en 800 ms, cambiar a DalyBmsDriver.
     * 3) Nombre que empieza por "DL-" sin servicio GreenOE ni 0xFF00 -> DalyBmsDriver directo.
     */
    private fun onConnectedStartProtocol(connected: BleConnectionState.Connected) {
        stopProtocolJobs()
        resetAllDrivers()
        jbdProbeConfirmed = false

        val hint = connected.gattInfo.detectionHint
        val deviceName = connected.deviceName

        when {
            hint == ProtocolDetectionHint.GREEN_OE_SERVICE -> {
                activateDriver(greenOeDriver, deviceName)
            }

            hint == ProtocolDetectionHint.JBD_SERVICE ||
                !deviceName.startsWith("DL-", ignoreCase = true) -> {
                activateDriver(jbdDriver, deviceName)
                probeFallbackJob = viewModelScope.launch {
                    delay(JbdGenericBmsDriver.PROBE_TIMEOUT_MS)
                    if (!jbdProbeConfirmed && isActive && _uiState.value.isConnected) {
                        activateDriver(dalyDriver, deviceName)
                    }
                }
            }

            else -> {
                activateDriver(dalyDriver, deviceName)
            }
        }
    }

    private fun activateDriver(driver: BmsProtocolDriver, deviceName: String) {
        pollingJob?.cancel()
        driver.reset()
        activeDriver = driver
        _uiState.update {
            it.copy(
                activeProtocol = driver.protocolType,
                telemetry = it.telemetry.copy(protocolType = driver.protocolType)
            )
        }
        startPollingLoop(driver, deviceName)
    }

    private fun startPollingLoop(driver: BmsProtocolDriver, deviceName: String) {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            if (driver.initialDelayMs > 0L) {
                delay(driver.initialDelayMs)
            }
            while (isActive) {
                val commands = driver.buildPollingCommands(deviceName)
                for ((index, frame) in commands.withIndex()) {
                    if (!isActive) break
                    bleManager.sendBytes(frame)
                    if (index < commands.lastIndex && driver.interCommandDelayMs > 0L) {
                        delay(driver.interCommandDelayMs)
                    }
                }
                delay(driver.pollIntervalMs)
            }
        }
    }

    private fun stopProtocolJobs() {
        probeFallbackJob?.cancel()
        probeFallbackJob = null
        pollingJob?.cancel()
        pollingJob = null
        jbdProbeConfirmed = false
    }

    private fun resetAllDrivers() {
        greenOeDriver.reset()
        jbdDriver.reset()
        dalyDriver.reset()
    }

    private fun processRxChunk(chunk: ByteArray) {
        val driver = activeDriver ?: return
        val currentTelemetry = _uiState.value.telemetry
        val updated = driver.onRawBytesReceived(chunk, currentTelemetry) ?: return

        if (driver === jbdDriver && !jbdProbeConfirmed) {
            jbdProbeConfirmed = true
            probeFallbackJob?.cancel()
            probeFallbackJob = null
        }

        _uiState.update { state ->
            state.copy(
                activeProtocol = driver.protocolType,
                telemetry = updated
            )
        }
    }

    fun requiredBlePermissions(): Array<String> = bleManager.requiredPermissions()

    fun refreshBluetoothStatus() {
        _uiState.update {
            it.copy(
                isBleSupported = bleManager.isBleSupported,
                isBluetoothEnabled = bleManager.isBluetoothEnabled,
                hasBlePermissions = bleManager.hasBlePermissions()
            )
        }
    }

    fun openScanner() {
        refreshBluetoothStatus()
        _uiState.update { it.copy(isScannerOpen = true) }
        if (bleManager.isBleSupported && bleManager.isBluetoothEnabled && bleManager.hasBlePermissions()) {
            bleManager.startScan()
        }
    }

    fun closeScanner() {
        bleManager.stopScan()
        _uiState.update { it.copy(isScannerOpen = false) }
    }

    fun onPermissionsResult() {
        refreshBluetoothStatus()
        if (_uiState.value.isScannerOpen &&
            bleManager.isBleSupported &&
            bleManager.isBluetoothEnabled &&
            bleManager.hasBlePermissions()
        ) {
            bleManager.startScan()
        }
    }

    fun toggleScan() {
        refreshBluetoothStatus()
        if (_uiState.value.isScanning) {
            bleManager.stopScan()
        } else {
            bleManager.startScan()
        }
    }

    fun connectToDevice(device: DiscoveredBleDevice) {
        stopProtocolJobs()
        resetAllDrivers()
        activeDriver = null
        _uiState.update {
            it.copy(
                activeProtocol = null,
                telemetry = BmsTelemetry(),
                isScannerOpen = false,
                isChargeSwitchPending = false,
                isDischargeSwitchPending = false
            )
        }
        bleManager.connect(device.address, device.name)
    }

    fun disconnect() {
        stopProtocolJobs()
        resetAllDrivers()
        activeDriver = null
        bleManager.disconnect()
        _uiState.update {
            it.copy(
                connectionState = BleConnectionState.Disconnected,
                activeProtocol = null,
                telemetry = BmsTelemetry(),
                isChargeSwitchPending = false,
                isDischargeSwitchPending = false
            )
        }
    }

    fun dismissFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    fun setChargeEnabled(enable: Boolean) {
        val connected = _uiState.value.connectionState as? BleConnectionState.Connected
        val driver = activeDriver
        if (connected == null || driver == null) {
            _uiState.update {
                it.copy(feedbackMessage = "Conecta tu batería primero para encender o apagar la carga.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isChargeSwitchPending = true) }
            val cmdFrame = driver.buildChargeSwitchCommand(
                enable = enable,
                current = _uiState.value.telemetry,
                deviceName = connected.deviceName
            )
            val sent = bleManager.sendBytes(cmdFrame)
            if (sent) {
                _uiState.update { state ->
                    state.copy(
                        telemetry = state.telemetry.copy(
                            chargeMosfetActive = enable,
                            hasSwitchState = true
                        ),
                        feedbackMessage = if (enable) "Carga encendida" else "Carga apagada"
                    )
                }
                val refreshFrame = driver.buildSwitchRefreshCommand(connected.deviceName)
                if (refreshFrame != null) {
                    delay(SWITCH_CONFIRM_DELAY_MS)
                    bleManager.sendBytes(refreshFrame)
                }
            } else {
                _uiState.update {
                    it.copy(feedbackMessage = "No se pudo cambiar la carga. Inténtalo de nuevo.")
                }
            }
            _uiState.update { it.copy(isChargeSwitchPending = false) }
        }
    }

    fun setDischargeEnabled(enable: Boolean) {
        val connected = _uiState.value.connectionState as? BleConnectionState.Connected
        val driver = activeDriver
        if (connected == null || driver == null) {
            _uiState.update {
                it.copy(feedbackMessage = "Conecta tu batería primero para encender o apagar la descarga.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isDischargeSwitchPending = true) }
            val cmdFrame = driver.buildDischargeSwitchCommand(
                enable = enable,
                current = _uiState.value.telemetry,
                deviceName = connected.deviceName
            )
            val sent = bleManager.sendBytes(cmdFrame)
            if (sent) {
                _uiState.update { state ->
                    state.copy(
                        telemetry = state.telemetry.copy(
                            dischargeMosfetActive = enable,
                            hasSwitchState = true
                        ),
                        feedbackMessage = if (enable) "Descarga encendida" else "Descarga apagada"
                    )
                }
                val refreshFrame = driver.buildSwitchRefreshCommand(connected.deviceName)
                if (refreshFrame != null) {
                    delay(SWITCH_CONFIRM_DELAY_MS)
                    bleManager.sendBytes(refreshFrame)
                }
            } else {
                _uiState.update {
                    it.copy(feedbackMessage = "No se pudo cambiar la descarga. Inténtalo de nuevo.")
                }
            }
            _uiState.update { it.copy(isDischargeSwitchPending = false) }
        }
    }

    override fun onCleared() {
        stopProtocolJobs()
        bleManager.release()
        super.onCleared()
    }
}
