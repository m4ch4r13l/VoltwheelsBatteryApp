package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.DiscoveredBleDevice
import com.example.ui.BmsUiState
import com.example.ui.theme.LocalDalyColors
import com.example.ui.theme.NumericDisplayFontFamily
import com.example.ui.theme.TABULAR_NUMBERS_FEATURE

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BleScannerSheet(
    state: BmsUiState,
    onDismiss: () -> Unit,
    onRequestPermissions: () -> Unit,
    onToggleScan: () -> Unit,
    onConnectDevice: (DiscoveredBleDevice) -> Unit
) {
    val colors = LocalDalyColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.panel,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.BluetoothSearching,
                        contentDescription = stringResource(R.string.cd_bluetooth),
                        tint = colors.brandBlue,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.scanner_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("scanner_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close),
                        tint = colors.textSecondary
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            when {
                !state.isBleSupported -> {
                    ScannerStatusCard(
                        icon = Icons.Rounded.BluetoothDisabled,
                        message = stringResource(R.string.scanner_bt_unsupported),
                        actionLabel = stringResource(R.string.cd_close),
                        onAction = onDismiss
                    )
                }

                !state.hasBlePermissions -> {
                    ScannerStatusCard(
                        icon = Icons.Rounded.Bluetooth,
                        message = stringResource(R.string.scanner_permission_needed),
                        actionLabel = stringResource(R.string.scanner_grant_permission),
                        onAction = onRequestPermissions
                    )
                }

                !state.isBluetoothEnabled -> {
                    ScannerStatusCard(
                        icon = Icons.Rounded.BluetoothDisabled,
                        message = stringResource(R.string.scanner_bt_disabled),
                        actionLabel = stringResource(R.string.scanner_rescan),
                        onAction = onToggleScan
                    )
                }

                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(
                                R.string.scanner_devices_found,
                                state.discoveredDevices.size
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.textSecondary
                        )

                        OutlinedButton(
                            onClick = onToggleScan,
                            border = BorderStroke(1.dp, colors.panelBorder),
                            modifier = Modifier.testTag("scanner_toggle_scan_button")
                        ) {
                            Icon(
                                imageVector = if (state.isScanning) Icons.Rounded.Stop else Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = colors.brandBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(
                                    if (state.isScanning) R.string.scanner_stop else R.string.scanner_rescan
                                ),
                                color = colors.textPrimary,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    if (state.isScanning) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = colors.brandBlue,
                            trackColor = colors.brandBlueSoft
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.scanner_scanning),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.brandBlueDeep
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    val devices = state.discoveredDevices
                    if (devices.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = colors.panelElevated,
                            border = BorderStroke(1.dp, colors.panelBorder)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = stringResource(R.string.scanner_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.textSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(devices, key = { it.address }) { device ->
                                DiscoveredDeviceRow(
                                    device = device,
                                    onClick = { onConnectDevice(device) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoveredDeviceRow(
    device: DiscoveredBleDevice,
    onClick: () -> Unit
) {
    val colors = LocalDalyColors.current
    val rssiColor = when {
        device.rssi >= -65 -> colors.green
        device.rssi >= -80 -> colors.brandOrange
        else -> colors.crimson
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("ble_device_${device.address}"),
        shape = RoundedCornerShape(16.dp),
        color = colors.panelElevated,
        border = BorderStroke(1.dp, colors.panelBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = device.address,
                    style = TextStyle(
                        fontFamily = NumericDisplayFontFamily,
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                        fontFeatureSettings = TABULAR_NUMBERS_FEATURE
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.SignalCellularAlt,
                        contentDescription = "RSSI ${device.rssi} dBm",
                        tint = rssiColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "${device.rssi} dBm",
                        style = TextStyle(
                            fontFamily = NumericDisplayFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = rssiColor,
                            fontFeatureSettings = TABULAR_NUMBERS_FEATURE
                        )
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.brandBlue
            ) {
                Text(
                    text = stringResource(R.string.scanner_connect),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onBrand,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ScannerStatusCard(
    icon: ImageVector,
    message: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    val colors = LocalDalyColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.panelElevated,
        border = BorderStroke(1.dp, colors.panelBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.brandOrange,
                modifier = Modifier.size(34.dp)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.brandBlue,
                    contentColor = colors.onBrand
                ),
                modifier = Modifier.testTag("scanner_status_action_button")
            ) {
                Text(text = actionLabel, fontWeight = FontWeight.Bold)
            }
        }
    }
}
