package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.BleConnectionState
import com.example.model.BmsProtocolType
import com.example.model.DiscoveredBleDevice
import com.example.ui.components.BleScannerSheet
import com.example.ui.components.HeroTelemetryCard
import com.example.ui.components.PowerControlsCard
import com.example.ui.theme.LocalDalyColors

@Composable
fun DalyDashboardScreen(
    state: BmsUiState,
    onOpenScanner: () -> Unit,
    onCloseScanner: () -> Unit,
    onRequestPermissions: () -> Unit,
    onToggleScan: () -> Unit,
    onConnectDevice: (DiscoveredBleDevice) -> Unit,
    onDisconnect: () -> Unit,
    onDismissFeedback: () -> Unit,
    onSetChargeEnabled: (Boolean) -> Unit,
    onSetDischargeEnabled: (Boolean) -> Unit
) {
    val colors = LocalDalyColors.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.feedbackMessage) {
        val msg = state.feedbackMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            onDismissFeedback()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
    ) {
        val isExpandedLayout = maxWidth >= 840.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = colors.canvas,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.navigationBarsPadding()
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = innerPadding.calculateBottomPadding()),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = if (isExpandedLayout) 960.dp else 560.dp)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    SimpleHeaderCard(
                        connectionState = state.connectionState,
                        activeProtocol = state.activeProtocol,
                        onConnectClick = onOpenScanner,
                        onDisconnectClick = onDisconnect
                    )

                    if (state.connectionState is BleConnectionState.Error) {
                        FriendlyErrorBanner(message = state.connectionState.message)
                    }

                    if (isExpandedLayout) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            HeroTelemetryCard(
                                telemetry = state.telemetry,
                                isConnected = state.isConnected,
                                modifier = Modifier.weight(1.1f)
                            )
                            PowerControlsCard(
                                isConnected = state.isConnected,
                                telemetry = state.telemetry,
                                isChargePending = state.isChargeSwitchPending,
                                isDischargePending = state.isDischargeSwitchPending,
                                onSetChargeEnabled = onSetChargeEnabled,
                                onSetDischargeEnabled = onSetDischargeEnabled,
                                modifier = Modifier.weight(0.9f)
                            )
                        }
                    } else {
                        HeroTelemetryCard(
                            telemetry = state.telemetry,
                            isConnected = state.isConnected
                        )
                        PowerControlsCard(
                            isConnected = state.isConnected,
                            telemetry = state.telemetry,
                            isChargePending = state.isChargeSwitchPending,
                            isDischargePending = state.isDischargeSwitchPending,
                            onSetChargeEnabled = onSetChargeEnabled,
                            onSetDischargeEnabled = onSetDischargeEnabled
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    if (state.isScannerOpen) {
        BleScannerSheet(
            state = state,
            onDismiss = onCloseScanner,
            onRequestPermissions = onRequestPermissions,
            onToggleScan = onToggleScan,
            onConnectDevice = onConnectDevice
        )
    }
}

@Composable
private fun SimpleHeaderCard(
    connectionState: BleConnectionState,
    activeProtocol: BmsProtocolType?,
    onConnectClick: () -> Unit,
    onDisconnectClick: () -> Unit
) {
    val colors = LocalDalyColors.current
    val isConnected = connectionState is BleConnectionState.Connected
    val isBusy = connectionState is BleConnectionState.Connecting ||
        connectionState is BleConnectionState.DiscoveringServices

    val statusDotColor = when (connectionState) {
        is BleConnectionState.Connected -> colors.green
        is BleConnectionState.Connecting,
        is BleConnectionState.DiscoveringServices -> colors.brandBlue
        is BleConnectionState.Error -> colors.crimson
        BleConnectionState.Disconnected -> colors.textMuted
    }

    val statusBg = when (connectionState) {
        is BleConnectionState.Connected -> colors.greenContainer
        is BleConnectionState.Connecting,
        is BleConnectionState.DiscoveringServices -> colors.brandBlueSoft
        is BleConnectionState.Error -> colors.crimsonContainer
        BleConnectionState.Disconnected -> colors.panelElevated
    }

    val statusLabel = when (connectionState) {
        BleConnectionState.Disconnected -> stringResource(R.string.status_disconnected)
        is BleConnectionState.Connecting -> stringResource(R.string.status_connecting)
        is BleConnectionState.DiscoveringServices -> stringResource(R.string.status_preparing)
        is BleConnectionState.Connected -> stringResource(R.string.status_connected)
        is BleConnectionState.Error -> stringResource(R.string.status_disconnected)
    }

    val deviceName = when (connectionState) {
        is BleConnectionState.Connected -> connectionState.deviceName
        is BleConnectionState.Connecting -> connectionState.deviceName
        is BleConnectionState.DiscoveringServices -> connectionState.deviceName
        else -> null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = colors.panel,
        border = BorderStroke(1.dp, colors.panelBorder),
        shadowElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_voltwheels_logo),
                    contentDescription = stringResource(R.string.cd_app_logo),
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    modifier = Modifier
                        .height(44.dp)
                        .weight(1f)
                )

                Spacer(Modifier.width(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isConnected && activeProtocol != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.brandBlueSoft,
                            border = BorderStroke(1.dp, colors.brandBlue.copy(alpha = 0.25f)),
                            modifier = Modifier.testTag("active_protocol_badge")
                        ) {
                            Text(
                                text = activeProtocol.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.brandBlueDeep,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = statusBg,
                        border = BorderStroke(1.dp, statusDotColor.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(statusDotColor)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusDotColor,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            if (isConnected || isBusy) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = deviceName ?: stringResource(R.string.status_connected),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.width(10.dp))

                    OutlinedButton(
                        onClick = onDisconnectClick,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = colors.crimson
                        ),
                        border = BorderStroke(1.dp, colors.crimson.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("disconnect_bms_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LinkOff,
                            contentDescription = stringResource(R.string.btn_disconnect),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.btn_disconnect),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            } else {
                Button(
                    onClick = onConnectClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.brandBlue,
                        contentColor = colors.onBrand
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("connect_bms_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bluetooth,
                        contentDescription = stringResource(R.string.cd_bluetooth),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.btn_connect_battery),
                        style = MaterialTheme.typography.labelLarge,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun FriendlyErrorBanner(message: String) {
    val colors = LocalDalyColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = colors.crimsonContainer,
        border = BorderStroke(1.dp, colors.crimson.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = colors.crimson,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.crimson
            )
        }
    }
}
