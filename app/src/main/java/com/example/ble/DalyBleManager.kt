package com.example.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.BleConnectionState
import com.example.model.DiscoveredBleDevice
import com.example.model.GattChannelInfo
import com.example.model.ProtocolDetectionHint
import com.example.protocol.GreenOeBmsDriver
import com.example.protocol.JbdGenericBmsDriver
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Gestor BLE multiprotocolo para BMS (GreenOE, JBD / XiaoXiang / Genéricas y Daly).
 *
 * - Sanitiza nombres BLE (corta en '\u0000' y elimina caracteres de control) para módulos ESP32.
 * - Muestra todos los dispositivos BLE cercanos con nombre visible.
 * - Negocia MTU = 512 antes de descubrir servicios GATT.
 * - Prioriza servicios de GreenOE, JBD, Daly/Nordic UART y cualquier servicio personalizado Notify + Write.
 * - Emite fragmentos RX crudos para que cada driver reensamble sus tramas.
 */
class DalyBleManager(private val context: Context) {

    companion object {
        private const val TAG = "DalyBleManager"
        private const val REQUESTED_MTU = 512
        private const val DEFAULT_MTU = 23

        private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        // Servicios estándar del sistema GATT que se descartan al buscar características de BMS
        private val STANDARD_SYSTEM_SERVICES = setOf(
            "00001800-0000-1000-8000-00805f9b34fb", // Generic Access
            "00001801-0000-1000-8000-00805f9b34fb", // Generic Attribute
            "0000180a-0000-1000-8000-00805f9b34fb"  // Device Information
        )

        // Servicios transparentes seriales conocidos usados por Daly / Nordic UART
        private val PREFERRED_DALY_SERVICES = setOf(
            "0000fff0-0000-1000-8000-00805f9b34fb",
            "0000ffe0-0000-1000-8000-00805f9b34fb",
            "6e400001-b5a3-f393-e0a9-e50e24dcca9e" // Nordic UART Service
        )
    }

    private data class DiscoveredGattChannel(
        val service: BluetoothGattService,
        val txChar: BluetoothGattCharacteristic,
        val rxChar: BluetoothGattCharacteristic,
        val detectionHint: ProtocolDetectionHint
    )

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val discoveredMap = ConcurrentHashMap<String, DiscoveredBleDevice>()
    private val servicesDiscoveryStarted = AtomicBoolean(false)

    private var bluetoothGatt: BluetoothGatt? = null
    private var txCharacteristic: BluetoothGattCharacteristic? = null
    private var rxCharacteristic: BluetoothGattCharacteristic? = null
    private var pendingDeviceName: String = ""
    private var pendingDeviceAddress: String = ""
    private var pendingGattInfo: GattChannelInfo? = null
    @Volatile
    private var negotiatedMtu: Int = DEFAULT_MTU

    private val _connectionState = MutableStateFlow<BleConnectionState>(BleConnectionState.Disconnected)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<DiscoveredBleDevice>>(emptyList())
    val scannedDevices: StateFlow<List<DiscoveredBleDevice>> = _scannedDevices.asStateFlow()

    private val _incomingChunks = MutableSharedFlow<ByteArray>(extraBufferCapacity = 128)
    val incomingChunks: SharedFlow<ByteArray> = _incomingChunks.asSharedFlow()

    val isBleSupported: Boolean
        get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) &&
            bluetoothAdapter != null

    val isBluetoothEnabled: Boolean
        get() = bluetoothAdapter?.isEnabled == true

    fun requiredPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT
        )
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun hasBlePermissions(): Boolean = requiredPermissions().all { perm ->
        ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return

            // Sanitización crítica para ESP32 / GreenOE (corta '\u0000' y caracteres de control)
            val advertisedName = sanitizeBleDeviceName(result.scanRecord?.deviceName)
            val systemName = sanitizeBleDeviceName(runCatching { device.name }.getOrNull())
            val existingName = discoveredMap[address]?.name
            val visibleName = advertisedName ?: systemName ?: existingName ?: return

            discoveredMap[address] = DiscoveredBleDevice(
                name = visibleName,
                address = address,
                rssi = result.rssi
            )
            publishSortedDevices()
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, it) }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.w(TAG, "BLE scan failed with code: $errorCode")
            _isScanning.value = false
        }
    }

    private fun publishSortedDevices() {
        _scannedDevices.value = discoveredMap.values.sortedWith(
            compareByDescending<DiscoveredBleDevice> { it.rssi }
                .thenBy { it.name.lowercase() }
        )
    }

    @SuppressLint("MissingPermission")
    fun startScan(): Boolean {
        if (!isBleSupported || !isBluetoothEnabled || !hasBlePermissions()) {
            return false
        }
        val scanner = bluetoothAdapter?.bluetoothLeScanner ?: return false
        stopScan()
        discoveredMap.clear()
        _scannedDevices.value = emptyList()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        return try {
            scanner.startScan(null, settings, scanCallback)
            _isScanning.value = true
            true
        } catch (se: SecurityException) {
            Log.e(TAG, "Missing permission while starting BLE scan", se)
            _isScanning.value = false
            false
        } catch (e: Exception) {
            Log.e(TAG, "Error starting BLE scan", e)
            _isScanning.value = false
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        if (!_isScanning.value) return
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping BLE scan", e)
        } finally {
            _isScanning.value = false
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String, displayName: String?) {
        if (!isBleSupported || !isBluetoothEnabled || !hasBlePermissions()) {
            _connectionState.value = BleConnectionState.Error("Bluetooth desactivado o sin permisos.")
            return
        }
        stopScan()
        closeGattInternal()

        val device: BluetoothDevice = try {
            bluetoothAdapter?.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            null
        } ?: run {
            _connectionState.value = BleConnectionState.Error("No pudimos reconocer esta batería. Inténtalo de nuevo.")
            return
        }

        val resolvedName = sanitizeBleDeviceName(displayName)
            ?: sanitizeBleDeviceName(runCatching { device.name }.getOrNull())
            ?: address
        pendingDeviceName = resolvedName
        pendingDeviceAddress = address
        negotiatedMtu = DEFAULT_MTU
        servicesDiscoveryStarted.set(false)
        _connectionState.value = BleConnectionState.Connecting(resolvedName, address)

        try {
            bluetoothGatt = device.connectGatt(
                context,
                false,
                gattCallback,
                BluetoothDevice.TRANSPORT_LE
            )
        } catch (se: SecurityException) {
            Log.e(TAG, "Permission denied connecting to GATT", se)
            _connectionState.value = BleConnectionState.Error("Necesitamos permiso de Bluetooth para conectar.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initiate GATT connection", e)
            _connectionState.value = BleConnectionState.Error("No se pudo conectar con $resolvedName.")
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        stopScan()
        closeGattInternal()
        _connectionState.value = BleConnectionState.Disconnected
    }

    fun release() {
        disconnect()
    }

    /**
     * Envía bytes hacia la característica TX activa, dividiendo en paquetes compatibles
     * con el MTU negociado si la trama excede (MTU - 3).
     */
    @SuppressLint("MissingPermission")
    suspend fun sendBytes(data: ByteArray): Boolean {
        val gatt = bluetoothGatt ?: return false
        val tx = txCharacteristic ?: return false
        val maxPayload = (negotiatedMtu - 3).coerceAtLeast(20)

        if (data.size <= maxPayload) {
            return writeSingleChunk(gatt, tx, data)
        }

        var offset = 0
        while (offset < data.size) {
            val end = (offset + maxPayload).coerceAtMost(data.size)
            val chunk = data.copyOfRange(offset, end)
            if (!writeSingleChunk(gatt, tx, chunk)) {
                return false
            }
            offset = end
            if (offset < data.size) {
                delay(20L)
            }
        }
        return true
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun writeSingleChunk(
        gatt: BluetoothGatt,
        tx: BluetoothGattCharacteristic,
        chunk: ByteArray
    ): Boolean {
        val writeType = if ((tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val status = gatt.writeCharacteristic(tx, chunk, writeType)
                status == BluetoothGatt.GATT_SUCCESS
            } else {
                tx.writeType = writeType
                tx.value = chunk
                gatt.writeCharacteristic(tx)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing ${chunk.size} bytes to TX characteristic", e)
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun startServiceDiscoveryOnce(gatt: BluetoothGatt) {
        if (servicesDiscoveryStarted.compareAndSet(false, true)) {
            gatt.discoverServices()
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.w(TAG, "GATT connection error status=$status newState=$newState")
                closeGattInternal()
                _connectionState.value = BleConnectionState.Error(
                    "Se perdió la conexión con la batería. Acércate e inténtalo de nuevo."
                )
                return
            }

            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    _connectionState.value = BleConnectionState.DiscoveringServices(
                        deviceName = pendingDeviceName,
                        deviceAddress = pendingDeviceAddress
                    )
                    // Solicitar MTU = 512 antes de descubrir servicios GATT (crítico para GreenOE/ESP32)
                    val mtuRequested = runCatching { gatt.requestMtu(REQUESTED_MTU) }.getOrDefault(false)
                    if (!mtuRequested) {
                        startServiceDiscoveryOnce(gatt)
                    }
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    closeGattInternal()
                    _connectionState.value = BleConnectionState.Disconnected
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            Log.d(TAG, "MTU negotiated: $mtu (status=$status)")
            if (status == BluetoothGatt.GATT_SUCCESS && mtu >= DEFAULT_MTU) {
                negotiatedMtu = mtu
            }
            startServiceDiscoveryOnce(gatt)
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                closeGattInternal()
                _connectionState.value = BleConnectionState.Error(
                    "No se pudo completar la conexión con la batería."
                )
                return
            }

            val discovered = discoverBmsChannel(gatt.services)
            if (discovered == null) {
                closeGattInternal()
                _connectionState.value = BleConnectionState.Error(
                    "Este dispositivo no es compatible con tu batería."
                )
                return
            }

            txCharacteristic = discovered.txChar
            rxCharacteristic = discovered.rxChar
            pendingGattInfo = GattChannelInfo(
                serviceUuid = discovered.service.uuid.toString(),
                txCharacteristicUuid = discovered.txChar.uuid.toString(),
                rxCharacteristicUuid = discovered.rxChar.uuid.toString(),
                detectionHint = discovered.detectionHint
            )

            enableNotifications(gatt, discovered.rxChar)
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (descriptor.uuid == CCCD_UUID) {
                val info = pendingGattInfo
                if (status == BluetoothGatt.GATT_SUCCESS && info != null) {
                    _connectionState.value = BleConnectionState.Connected(
                        deviceName = pendingDeviceName,
                        deviceAddress = pendingDeviceAddress,
                        gattInfo = info
                    )
                } else {
                    closeGattInternal()
                    _connectionState.value = BleConnectionState.Error(
                        "No se pudieron recibir datos de la batería. Inténtalo de nuevo."
                    )
                }
            }
        }

        // Android 13+ (API 33+)
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (characteristic.uuid == rxCharacteristic?.uuid && value.isNotEmpty()) {
                _incomingChunks.tryEmit(value.copyOf())
            }
        }

        // Android 12 y anteriores (API <= 32)
        @Deprecated("Deprecated in API 33")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
                characteristic.uuid == rxCharacteristic?.uuid
            ) {
                characteristic.value?.takeIf { it.isNotEmpty() }?.let { chunk ->
                    _incomingChunks.tryEmit(chunk.copyOf())
                }
            }
        }
    }

    /**
     * Descubre características GATT con prioridad explícita:
     * 1) GreenOE (d337a612-...) con TX b7f1f81d-... y RX 7ada24c7-...
     * 2) JBD / XiaoXiang (0000ff00-...) con RX 0000ff01-... y TX 0000ff02-...
     * 3) Daly / Nordic UART (0000fff0-..., 0000ffe0-..., 6e400001-...)
     * 4) Cualquier servicio personalizado con características Notify + Write.
     */
    private fun discoverBmsChannel(
        services: List<BluetoothGattService>
    ): DiscoveredGattChannel? {
        // 1. GreenOE
        services.firstOrNull {
            it.uuid.toString().equals(GreenOeBmsDriver.SERVICE_UUID, ignoreCase = true)
        }?.let { greenService ->
            val rx = greenService.characteristics.firstOrNull {
                it.uuid.toString().equals(GreenOeBmsDriver.RX_CHAR_UUID, ignoreCase = true)
            } ?: findNotifyCharacteristic(greenService.characteristics)
            val tx = greenService.characteristics.firstOrNull {
                it.uuid.toString().equals(GreenOeBmsDriver.TX_CHAR_UUID, ignoreCase = true)
            } ?: findWriteCharacteristic(greenService.characteristics, preferDistinctFrom = rx)
            if (rx != null && tx != null) {
                return DiscoveredGattChannel(
                    service = greenService,
                    txChar = tx,
                    rxChar = rx,
                    detectionHint = ProtocolDetectionHint.GREEN_OE_SERVICE
                )
            }
        }

        // 2. JBD / XiaoXiang (0xFF00)
        services.firstOrNull {
            it.uuid.toString().equals(JbdGenericBmsDriver.SERVICE_UUID, ignoreCase = true)
        }?.let { jbdService ->
            val rx = jbdService.characteristics.firstOrNull {
                it.uuid.toString().equals(JbdGenericBmsDriver.RX_CHAR_UUID, ignoreCase = true)
            } ?: findNotifyCharacteristic(jbdService.characteristics)
            val tx = jbdService.characteristics.firstOrNull {
                it.uuid.toString().equals(JbdGenericBmsDriver.TX_CHAR_UUID, ignoreCase = true)
            } ?: findWriteCharacteristic(jbdService.characteristics, preferDistinctFrom = rx)
            if (rx != null && tx != null) {
                return DiscoveredGattChannel(
                    service = jbdService,
                    txChar = tx,
                    rxChar = rx,
                    detectionHint = ProtocolDetectionHint.JBD_SERVICE
                )
            }
        }

        // 3 y 4. Daly / Nordic UART y servicios personalizados genéricos
        val customServices = services.filter { svc ->
            svc.uuid.toString().lowercase() !in STANDARD_SYSTEM_SERVICES
        }

        val prioritized = customServices.sortedByDescending { svc ->
            if (svc.uuid.toString().lowercase() in PREFERRED_DALY_SERVICES) 1 else 0
        }

        for (service in prioritized) {
            val rx = findNotifyCharacteristic(service.characteristics)
            val tx = findWriteCharacteristic(service.characteristics, preferDistinctFrom = rx)
            if (rx != null && tx != null) {
                return DiscoveredGattChannel(
                    service = service,
                    txChar = tx,
                    rxChar = rx,
                    detectionHint = ProtocolDetectionHint.DALY_OR_GENERIC
                )
            }
        }

        // Respaldo: RX y TX en distintos servicios personalizados
        var fallbackService: BluetoothGattService? = null
        var fallbackRx: BluetoothGattCharacteristic? = null
        var fallbackTx: BluetoothGattCharacteristic? = null

        for (service in prioritized) {
            if (fallbackRx == null) {
                val candidateRx = findNotifyCharacteristic(service.characteristics)
                if (candidateRx != null) {
                    fallbackRx = candidateRx
                    fallbackService = service
                }
            }
            if (fallbackTx == null) {
                val candidateTx = findWriteCharacteristic(service.characteristics, preferDistinctFrom = fallbackRx)
                if (candidateTx != null) {
                    fallbackTx = candidateTx
                    if (fallbackService == null) fallbackService = service
                }
            }
        }

        return if (fallbackService != null && fallbackTx != null && fallbackRx != null) {
            DiscoveredGattChannel(
                service = fallbackService,
                txChar = fallbackTx,
                rxChar = fallbackRx,
                detectionHint = ProtocolDetectionHint.DALY_OR_GENERIC
            )
        } else {
            null
        }
    }

    private fun findNotifyCharacteristic(
        chars: List<BluetoothGattCharacteristic>
    ): BluetoothGattCharacteristic? {
        return chars.firstOrNull { (it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 }
            ?: chars.firstOrNull { (it.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0 }
    }

    private fun findWriteCharacteristic(
        chars: List<BluetoothGattCharacteristic>,
        preferDistinctFrom: BluetoothGattCharacteristic?
    ): BluetoothGattCharacteristic? {
        fun isWritable(c: BluetoothGattCharacteristic): Boolean {
            val p = c.properties
            return (p and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        }

        val distinct = chars.firstOrNull { isWritable(it) && it.uuid != preferDistinctFrom?.uuid }
        return distinct ?: chars.firstOrNull { isWritable(it) }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun enableNotifications(gatt: BluetoothGatt, rxChar: BluetoothGattCharacteristic) {
        gatt.setCharacteristicNotification(rxChar, true)
        val cccd = rxChar.getDescriptor(CCCD_UUID)
        if (cccd == null) {
            pendingGattInfo?.let { info ->
                _connectionState.value = BleConnectionState.Connected(
                    deviceName = pendingDeviceName,
                    deviceAddress = pendingDeviceAddress,
                    gattInfo = info
                )
            }
            return
        }

        val enableValue = if ((rxChar.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(cccd, enableValue)
            } else {
                cccd.value = enableValue
                gatt.writeDescriptor(cccd)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error enabling notifications on CCCD", e)
            closeGattInternal()
            _connectionState.value = BleConnectionState.Error("No se pudieron recibir datos de la batería.")
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeGattInternal() {
        servicesDiscoveryStarted.set(false)
        negotiatedMtu = DEFAULT_MTU
        txCharacteristic = null
        rxCharacteristic = null
        pendingGattInfo = null
        bluetoothGatt?.let { gatt ->
            runCatching { gatt.disconnect() }
            runCatching { gatt.close() }
        }
        bluetoothGatt = null
    }
}
