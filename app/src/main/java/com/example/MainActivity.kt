package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.BmsViewModel
import com.example.ui.DalyDashboardScreen
import com.example.ui.theme.DalyBmsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContent {
            DalyBmsTheme {
                val viewModel: BmsViewModel = viewModel()
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    viewModel.onPermissionsResult()
                }

                LaunchedEffect(Unit) {
                    viewModel.refreshBluetoothStatus()
                }

                DalyDashboardScreen(
                    state = uiState,
                    onOpenScanner = {
                        viewModel.openScanner()
                        if (!uiState.hasBlePermissions && uiState.isBleSupported) {
                            permissionLauncher.launch(viewModel.requiredBlePermissions())
                        }
                    },
                    onCloseScanner = viewModel::closeScanner,
                    onRequestPermissions = {
                        permissionLauncher.launch(viewModel.requiredBlePermissions())
                    },
                    onToggleScan = viewModel::toggleScan,
                    onConnectDevice = viewModel::connectToDevice,
                    onDisconnect = viewModel::disconnect,
                    onDismissFeedback = viewModel::dismissFeedback,
                    onSetChargeEnabled = viewModel::setChargeEnabled,
                    onSetDischargeEnabled = viewModel::setDischargeEnabled
                )
            }
        }
    }
}
