package com.stefanovazzoler.pocketeer

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stefanovazzoler.pocketeer.ble.CompanionPairingManager
import com.stefanovazzoler.pocketeer.ble.ReonBleClient
import com.stefanovazzoler.pocketeer.data.DevicePreferences
import com.stefanovazzoler.pocketeer.ui.PocketeerScreen
import com.stefanovazzoler.pocketeer.ui.PocketeerViewModel
import com.stefanovazzoler.pocketeer.ui.theme.PocketeerTheme

class MainActivity : ComponentActivity() {

    private lateinit var pairingManager: CompanionPairingManager

    private var pendingActionAfterPermission: (() -> Unit)? = null

    private val viewModel: PocketeerViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val preferences = DevicePreferences(applicationContext)
                val bleClient = ReonBleClient(applicationContext, preferences)
                return PocketeerViewModel(bleClient, preferences) as T
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingActionAfterPermission
        pendingActionAfterPermission = null
        if (granted) {
            pending?.invoke()
        } else {
            viewModel.reportError("Bluetooth permission is required to connect to your REON device.")
        }
    }

    private val reonPairLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val device = pairingManager.extractRememberedDevice(result.data)
            if (device != null) {
                ensureConnectPermission {
                    viewModel.onDevicePaired(device)
                }
            } else {
                viewModel.reportError("Could not read selected REON device details.")
            }
        }
    }

    private val tagPairLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val tag = pairingManager.extractTagAdvertisement(result.data)
            if (tag != null) {
                viewModel.registerTag(tag.address)
            } else {
                viewModel.reportError("Could not read REON Pocket Tag advertisement. Make sure the Tag is awake and nearby.")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        pairingManager = CompanionPairingManager(this)

        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded()
                    Lifecycle.Event.ON_START -> viewModel.onAppForegrounded()
                    else -> Unit
                }
            },
        )

        setContent {
            PocketeerTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                PocketeerScreen(
                    state = state,
                    onPairDevice = {
                        ensureConnectPermission {
                            pairingManager.startReonPairing(
                                onIntentSender = { sender ->
                                    reonPairLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                },
                                onError = { message -> viewModel.reportError(message) },
                            )
                        }
                    },
                    onReconnect = {
                        ensureConnectPermission {
                            viewModel.reconnect()
                        }
                    },
                    onDisconnect = { viewModel.disconnect() },
                    onForgetDevice = { viewModel.forgetDevice() },
                    onSelectTab = { viewModel.selectTab(it) },
                    onSelectManual = { kind, level -> viewModel.setManualMode(kind, level) },
                    onToggleWave = { viewModel.setWaveEnabled(it) },
                    onSelectSmart = { kind, pref -> viewModel.setSmartMode(kind, pref) },
                    onUpdateSmartAutoPrefs = { c, w -> viewModel.updateSmartAutoPreferences(c, w) },
                    onUpdateSmartAutoThresholds = { c, w, commit ->
                        viewModel.updateSmartAutoThresholds(c, w, commit)
                    },
                    onStartSmartAuto = { viewModel.startSmartAuto() },
                    onStop = { viewModel.stop() },
                    onSetAutoStart = { viewModel.setAutoStart(it) },
                    onSetQuickLaunch = { viewModel.setQuickLaunch(it) },
                    onSetTemperatureUnit = { viewModel.setTemperatureUnit(it) },
                    onSetTagSupportEnabled = { viewModel.setTagSupportEnabled(it) },
                    onLinkTag = {
                        pairingManager.startTagPairing(
                            onIntentSender = { sender ->
                                tagPairLauncher.launch(IntentSenderRequest.Builder(sender).build())
                            },
                            onError = { message -> viewModel.reportError(message) },
                        )
                    },
                    onUnlinkTag = { viewModel.unregisterTag() },
                    onClearError = { viewModel.clearError() },
                )
            }
        }
    }

    private fun ensureConnectPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            action()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BLUETOOTH_CONNECT,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingActionAfterPermission = action
            permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }
}
