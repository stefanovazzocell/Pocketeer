package com.stefanovazzoler.pocketeer.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.IntentCompat
import com.stefanovazzoler.pocketeer.data.RememberedDevice
import com.stefanovazzoler.pocketeer.protocol.ReonProtocol
import com.stefanovazzoler.pocketeer.protocol.TagAdvertisement
import java.util.concurrent.Executor
import java.util.regex.Pattern

class CompanionPairingManager(private val context: Context) {

    private val cdm: CompanionDeviceManager? =
        context.getSystemService(CompanionDeviceManager::class.java)

    fun startReonPairing(
        onIntentSender: (IntentSender) -> Unit,
        onError: (String) -> Unit,
    ) {
        val filter = BluetoothLeDeviceFilter.Builder()
            .setNamePattern(Pattern.compile("^RNP-.*"))
            .build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter)
            .setSingleDevice(false)
            .build()
        associate(request, onIntentSender, onError)
    }

    fun startTagPairing(
        onIntentSender: (IntentSender) -> Unit,
        onError: (String) -> Unit,
    ) {
        val scanFilter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(ReonProtocol.SERVICE_TAG))
            .build()
        val filter = BluetoothLeDeviceFilter.Builder()
            .setScanFilter(scanFilter)
            .build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter)
            .setSingleDevice(false)
            .build()
        associate(request, onIntentSender, onError)
    }

    private fun associate(
        request: AssociationRequest,
        onIntentSender: (IntentSender) -> Unit,
        onError: (String) -> Unit,
    ) {
        val manager = cdm
        if (manager == null) {
            onError("Companion Device Manager is not available on this device.")
            return
        }
        val mainExecutor: Executor = context.mainExecutor
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.associate(
                request,
                mainExecutor,
                object : CompanionDeviceManager.Callback() {
                    override fun onAssociationPending(intentSender: IntentSender) {
                        onIntentSender(intentSender)
                    }

                    override fun onFailure(error: CharSequence?) {
                        onError(
                            ReonProtocol.sanitizeText(error?.toString().orEmpty())
                                .ifEmpty { "No device selected." },
                        )
                    }
                },
            )
        } else {
            @Suppress("DEPRECATION")
            manager.associate(
                request,
                object : CompanionDeviceManager.Callback() {
                    override fun onDeviceFound(chooserLauncher: IntentSender) {
                        onIntentSender(chooserLauncher)
                    }

                    override fun onFailure(error: CharSequence?) {
                        onError(
                            ReonProtocol.sanitizeText(error?.toString().orEmpty())
                                .ifEmpty { "No device selected." },
                        )
                    }
                },
                null,
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun extractRememberedDevice(data: Intent?): RememberedDevice? {
        if (data == null) return null
        val scanResult = extractScanResult(data)
        if (scanResult != null) {
            val device = scanResult.device
            val rawName = scanResult.scanRecord?.deviceName ?: device.name.orEmpty()
            val name = ReonProtocol.sanitizeText(rawName).ifEmpty { "REON Pocket Pro" }
            return RememberedDevice(address = device.address.uppercase(), name = name)
        }

        val bluetoothDevice: BluetoothDevice? = IntentCompat.getParcelableExtra(
            data,
            CompanionDeviceManager.EXTRA_DEVICE,
            BluetoothDevice::class.java,
        )
        return bluetoothDevice?.let {
            val name = ReonProtocol.sanitizeText(it.name.orEmpty()).ifEmpty { "REON Pocket Pro" }
            RememberedDevice(address = it.address.uppercase(), name = name)
        }
    }

    fun extractTagAdvertisement(data: Intent?): TagAdvertisement? {
        val scanResult = extractScanResult(data) ?: return null
        val mfgBytes = scanResult.scanRecord
            ?.getManufacturerSpecificData(ReonProtocol.SONY_COMPANY_ID)
            ?: return null
        return ReonProtocol.parseTagAdvertisement(mfgBytes)
    }

    private fun extractScanResult(data: Intent?): ScanResult? {
        if (data == null) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val info = IntentCompat.getParcelableExtra(
                data,
                CompanionDeviceManager.EXTRA_ASSOCIATION,
                AssociationInfo::class.java,
            )
            val bleScanResult = info?.associatedDevice?.bleDevice
            if (bleScanResult != null) return bleScanResult
        }
        return IntentCompat.getParcelableExtra(
            data,
            CompanionDeviceManager.EXTRA_DEVICE,
            ScanResult::class.java,
        )
    }
}
