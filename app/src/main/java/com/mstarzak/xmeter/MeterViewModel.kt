package com.mstarzak.xmeter

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class MeterScreen { LIGHT_METER, ANSI }

data class MeterReadingUi(
    val level: Double,
    val ambient: Boolean,
    val chromaticityX: Double,
    val chromaticityY: Double,
    val cct: Double,
)

data class MeterUiState(
    val screen: MeterScreen = MeterScreen.LIGHT_METER,
    val status: String = "Connect an original i1Display Pro over USB OTG",
    val statusIsError: Boolean = false,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val continuous: Boolean = false,
    val diffuserExtended: Boolean? = null,
    val reading: MeterReadingUi? = null,
    val deviceInfo: String = "",
    val ansiWidth: String = "",
    val ansiHeight: String = "",
    val ansiReadings: List<Double?> = List(9) { null },
    val ansiPoint: Int = 0,
    val ansiResult: AnsiLumensCalculator.Result? = null,
)

class MeterViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        private const val ACTION_USB_PERMISSION = "com.mstarzak.xmeter.USB_PERMISSION"
        val ANSI_POSITIONS = listOf(
            "top left", "top center", "top right",
            "middle left", "center", "middle right",
            "bottom left", "bottom center", "bottom right",
        )
    }

    private val app = application
    private val usbManager = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val usbExecutor = Executors.newSingleThreadExecutor()
    private val usbDispatcher = usbExecutor.asCoroutineDispatcher()
    private var meter: I1DisplayPro? = null
    private var active = false
    private var connecting = false
    private var permissionPending = false
    private var pollJob: Job? = null
    private var continuousJob: Job? = null

    private val _uiState = kotlinx.coroutines.flow.MutableStateFlow(MeterUiState())
    val uiState: kotlinx.coroutines.flow.StateFlow<MeterUiState> = _uiState

    private val usbEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            @Suppress("DEPRECATION")
            val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    permissionPending = false
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                        connect(device)
                    } else {
                        updateState { it.copy(status = "USB access was not granted", statusIsError = true, busy = false) }
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> if (device?.isSupportedMeter() == true) requestAccess(device)
                UsbManager.ACTION_USB_DEVICE_DETACHED -> if (device?.isSupportedMeter() == true) disconnect("Meter disconnected")
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(app, usbEvents, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        rescan()
    }

    fun setActive(value: Boolean) {
        active = value
        if (value) {
            rescan()
            startPolling()
        } else {
            stopContinuous()
            pollJob?.cancel()
            pollJob = null
        }
    }

    fun rescan() {
        if (meter != null || connecting || permissionPending) return
        val found = usbManager.deviceList.values.firstOrNull { it.isSupportedMeter() }
        if (found == null) {
            updateState { it.copy(status = "Connect an original i1Display Pro over USB OTG", statusIsError = false) }
        } else {
            requestAccess(found)
        }
    }

    fun showAnsi() {
        if (_uiState.value.continuous) return
        updateState {
            it.copy(
                screen = MeterScreen.ANSI,
                status = if (it.connected && !it.statusIsError) "Meter ready" else it.status,
            )
        }
    }

    fun showLightMeter() {
        updateState { it.copy(screen = MeterScreen.LIGHT_METER) }
    }

    fun updateAnsiWidth(value: String) = updateState { it.copy(ansiWidth = decimalInput(value)) }
    fun updateAnsiHeight(value: String) = updateState { it.copy(ansiHeight = decimalInput(value)) }

    fun measureOnce() {
        if (_uiState.value.busy || _uiState.value.continuous || meter == null) return
        updateState { it.copy(busy = true, status = "Measuring… keep the sensor still", statusIsError = false) }
        viewModelScope.launch {
            try {
                val activeMeter = meter ?: return@launch finishBusy("Meter disconnected", true)
                val reading = withContext(usbDispatcher) { activeMeter.measure() }
                if (activeMeter == meter) showReading(reading, "Measurement complete")
            } catch (error: Exception) {
                if (error !is CancellationException) finishBusy(error.message ?: "Measurement failed", true)
            }
        }
    }

    fun toggleContinuous() {
        if (_uiState.value.continuous) stopContinuous() else startContinuous()
    }

    private fun startContinuous() {
        if (meter == null || continuousJob != null) return
        updateState { it.copy(continuous = true) }
        continuousJob = viewModelScope.launch {
            while (isActive && _uiState.value.continuous && meter != null) {
                updateState { it.copy(busy = true, status = "Continuous measurement active…", statusIsError = false) }
                val activeMeter = meter ?: break
                try {
                    val reading = withContext(usbDispatcher) { activeMeter.measure() }
                    if (activeMeter == meter) {
                        showReading(
                            reading,
                            if (_uiState.value.continuous) "Continuous measurement active…" else "Measurement complete",
                        )
                    }
                } catch (error: Exception) {
                    if (error !is CancellationException) finishBusy(error.message ?: "Measurement failed", true)
                    break
                }
                delay(250)
            }
            updateState { it.copy(continuous = false, busy = false) }
            continuousJob = null
        }
    }

    fun stopContinuous() {
        updateState {
            it.copy(
                continuous = false,
                status = if (it.continuous && !it.busy && it.reading != null) "Measurement complete" else it.status,
            )
        }
        // Do not cancel an in-flight blocking USB command. The loop observes this state
        // after the current reading and exits cleanly, restoring busy=false.
    }

    fun captureAnsiPoint() {
        val state = _uiState.value
        if (state.busy || meter == null || state.ansiPoint >= 9) return
        val width = state.ansiWidth.toNumber()
        val height = state.ansiHeight.toNumber()
        if (width == null || height == null || width <= 0 || height <= 0) {
            updateState { it.copy(status = "Enter the illuminated image width and height in metres", statusIsError = true) }
            return
        }
        if (state.diffuserExtended != true) {
            updateState { it.copy(status = "Extend the diffuser for illuminance measurements", statusIsError = true) }
            return
        }
        val point = state.ansiPoint
        updateState { it.copy(busy = true, status = "Hold at ${ANSI_POSITIONS[point]}…", statusIsError = false) }
        viewModelScope.launch {
            try {
                val activeMeter = meter ?: return@launch finishBusy("Meter disconnected", true)
                val reading = withContext(usbDispatcher) { activeMeter.measure() }
                if (!reading.ambient()) throw I1DisplayPro.DriverException("Extend the diffuser for illuminance measurements")
                if (activeMeter != meter) return@launch
                val values = _uiState.value.ansiReadings.toMutableList().apply { this[point] = reading.level() }
                val nextPoint = point + 1
                val result = if (nextPoint == 9) {
                    AnsiLumensCalculator.calculate(width, height, values.map { it!! }.toDoubleArray())
                } else null
                updateState {
                    it.copy(
                        busy = false,
                        status = String.format(Locale.US, "Recorded %.0f lux", reading.level()),
                        statusIsError = false,
                        reading = reading.toUi(),
                        ansiReadings = values,
                        ansiPoint = nextPoint,
                        ansiResult = result,
                    )
                }
            } catch (error: Exception) {
                if (error !is CancellationException) finishBusy(error.message ?: "Measurement failed", true)
            }
        }
    }

    fun resetAnsi() {
        updateState {
            it.copy(
                ansiReadings = List(9) { null },
                ansiPoint = 0,
                ansiResult = null,
                status = if (it.connected) "Meter ready" else it.status,
                statusIsError = false,
            )
        }
    }

    private fun requestAccess(device: UsbDevice) {
        if (connecting || permissionPending || meter != null) return
        if (usbManager.hasPermission(device)) {
            connect(device)
        } else {
            permissionPending = true
            updateState { it.copy(status = "Waiting for USB permission…", statusIsError = false) }
            val permissionIntent = PendingIntent.getBroadcast(
                app,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(app.packageName),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            usbManager.requestPermission(device, permissionIntent)
        }
    }

    private fun connect(device: UsbDevice) {
        if (connecting || meter != null) return
        connecting = true
        updateState { it.copy(busy = true, status = "Reading meter calibration…", statusIsError = false) }
        viewModelScope.launch {
            try {
                val candidate = withContext(usbDispatcher) {
                    val connection = usbManager.openDevice(device)
                        ?: throw I1DisplayPro.DriverException("Android could not open the USB device")
                    try {
                        I1DisplayPro(connection, device).also { it.initialize() }
                    } catch (error: Exception) {
                        connection.close()
                        throw error
                    }
                }
                meter = candidate
                updateState {
                    it.copy(
                        connected = true,
                        busy = false,
                        status = "Meter ready",
                        statusIsError = false,
                        deviceInfo = candidate.deviceSummary() + String.format(
                            Locale.US,
                            "\nUSB %04X:%04X",
                            device.vendorId,
                            device.productId,
                        ),
                    )
                }
                startPolling()
            } catch (error: Exception) {
                finishBusy(error.message ?: "Unable to connect to meter", true)
            } finally {
                connecting = false
            }
        }
    }

    private fun disconnect(message: String) {
        permissionPending = false
        stopContinuous()
        pollJob?.cancel()
        pollJob = null
        val old = meter
        meter = null
        updateState {
            it.copy(
                connected = false,
                busy = false,
                diffuserExtended = null,
                deviceInfo = "",
                status = message,
                statusIsError = false,
            )
        }
        if (old != null) viewModelScope.launch { withContext(usbDispatcher) { old.close() } }
    }

    private fun startPolling() {
        if (!active || meter == null || pollJob != null) return
        pollJob = viewModelScope.launch {
            while (isActive && active && meter != null) {
                if (!_uiState.value.busy) {
                    val activeMeter = meter
                    try {
                        val extended = withContext(usbDispatcher) { activeMeter?.diffuserIsExtended() }
                        if (activeMeter == meter && !_uiState.value.busy && extended != null) {
                            updateState { it.copy(diffuserExtended = extended) }
                        }
                    } catch (_: Exception) {
                        // Detach is handled by the USB receiver; a transient poll failure is non-fatal.
                    }
                }
                delay(500)
            }
            pollJob = null
        }
    }

    private fun showReading(reading: I1DisplayPro.Reading, status: String) {
        updateState {
            it.copy(
                busy = false,
                status = status,
                statusIsError = false,
                reading = reading.toUi(),
            )
        }
    }

    private fun finishBusy(message: String, error: Boolean) {
        updateState { it.copy(busy = false, continuous = false, status = message, statusIsError = error) }
    }

    private fun I1DisplayPro.Reading.toUi() = MeterReadingUi(
        level = level(),
        ambient = ambient(),
        chromaticityX = chromaticityX(),
        chromaticityY = chromaticityY(),
        cct = cct(),
    )

    private fun UsbDevice.isSupportedMeter() = vendorId == I1DisplayPro.VENDOR_ID && productId == I1DisplayPro.PRODUCT_ID

    private fun updateState(transform: (MeterUiState) -> MeterUiState) {
        _uiState.value = transform(_uiState.value)
    }

    private fun decimalInput(value: String) = value.filterIndexed { index, char ->
        char.isDigit() || ((char == '.' || char == ',') && value.take(index).none { it == '.' || it == ',' })
    }

    private fun String.toNumber() = trim().replace(',', '.').toDoubleOrNull()

    override fun onCleared() {
        runCatching { app.unregisterReceiver(usbEvents) }
        pollJob?.cancel()
        continuousJob?.cancel()
        val old = meter
        meter = null
        if (old != null) usbExecutor.execute { old.close() }
        usbExecutor.shutdown()
        super.onCleared()
    }
}
