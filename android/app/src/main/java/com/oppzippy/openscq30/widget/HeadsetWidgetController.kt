package com.oppzippy.openscq30.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import com.oppzippy.openscq30.features.preferences.Preferences
import com.oppzippy.openscq30.features.soundcoredevice.service.ConnectionStatus
import com.oppzippy.openscq30.features.soundcoredevice.service.DeviceConnectionManager
import com.oppzippy.openscq30.lib.bindings.OpenScq30Exception
import com.oppzippy.openscq30.lib.bindings.OpenScq30Session
import com.oppzippy.openscq30.lib.bindings.SettingIdValuePair
import com.oppzippy.openscq30.lib.bindings.translateDeviceModel
import com.oppzippy.openscq30.lib.wrapper.PairedDevice
import com.oppzippy.openscq30.lib.wrapper.Setting
import com.oppzippy.openscq30.lib.wrapper.toValue
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Singleton
internal class HeadsetWidgetController @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val session: OpenScq30Session,
    preferences: Preferences,
) {
    private val scope = MainScope()
    private val mutableState = MutableStateFlow(HeadsetWidgetState())
    val state = mutableState.asStateFlow()
    val dynamicColorFlow = preferences.dynamicColorFlow

    private var serviceStatus: StateFlow<ConnectionStatus>? = null
    private var serviceObserver: Job? = null
    private var modeChange: Job? = null
    private var noticeExpiry: Job? = null

    init {
        scope.launch {
            // Refresh even after the launcher-side Glance session has ended.
            combine(state, dynamicColorFlow) { _, _ -> Unit }.collect { HeadsetWidget().updateAll(context) }
        }
    }

    suspend fun refreshPairedDevices() = withContext(Dispatchers.Main.immediate) {
        try {
            setPairedDevices(session.pairedDevices())
        } catch (ex: OpenScq30Exception) {
            Log.w(TAG, "Could not read paired headphones", ex)
        }
    }

    fun setPairedDevices(devices: List<PairedDevice>) {
        mutableState.update { it.copy(pairedDevices = devices) }
    }

    // DeviceService calls these methods on the main thread. Actions also dispatch to main.
    fun observeService(status: StateFlow<ConnectionStatus>) {
        serviceObserver?.cancel()
        serviceStatus = status
        serviceObserver = scope.launch {
            status.collectLatest { connection ->
                modeChange?.cancel()
                when (connection) {
                    ConnectionStatus.AwaitingConnection,
                    ConnectionStatus.Disconnected,
                    -> setConnection(HeadsetWidgetConnection.Disconnected)

                    is ConnectionStatus.Connecting -> {
                        clearNotice()
                        setConnection(HeadsetWidgetConnection.Connecting)
                    }

                    is ConnectionStatus.Connected -> {
                        clearNotice()
                        val manager = connection.deviceManager
                        val device = manager.device
                        val settingIds = device.categories().flatMap(device::settingsInCategory).toSet()
                        manager.watchForChangeNotification.collect {
                            publishDevice(manager, settingIds)
                        }
                    }
                }
            }
        }
    }

    fun stopObservingService(status: StateFlow<ConnectionStatus>) {
        if (serviceStatus !== status) return
        serviceStatus = null
        serviceObserver?.cancel()
        modeChange?.cancel()
        setConnection(HeadsetWidgetConnection.Disconnected)
    }

    fun connectionFailed() {
        showNotice(HeadsetWidgetNotice.ConnectionFailed)
    }

    fun isCurrentConnection(id: String): Boolean = currentDevice()?.connectionId == id

    suspend fun selectMode(connectionId: String, mode: String) = withContext(Dispatchers.Main.immediate) {
        val manager = currentDevice() ?: return@withContext
        val displayed = mutableState.value.connection as? HeadsetWidgetConnection.Connected ?: return@withContext
        if (manager.connectionId != connectionId || displayed.id != connectionId) return@withContext
        val pending = displayed.beginModeChange(mode) ?: return@withContext

        clearNotice()
        modeChange?.cancel()
        setConnection(pending)
        modeChange = scope.launch {
            val device = manager.device
            val confirmed = try {
                awaitHeadsetWidgetModeConfirmation(
                    mode = mode,
                    changes = manager.watchForChangeNotification,
                    readMode = { (device.setting(AMBIENT_SOUND_MODE_SETTING) as? Setting.SelectSetting)?.value },
                    writeMode = {
                        device.setSettingValues(listOf(SettingIdValuePair(AMBIENT_SOUND_MODE_SETTING, it.toValue())))
                    },
                )
            } catch (ex: OpenScq30Exception) {
                Log.w(TAG, "Could not change ambient sound mode", ex)
                false
            } catch (ex: IllegalStateException) {
                Log.w(TAG, "Headphones disconnected during mode change", ex)
                false
            }

            val current = mutableState.value.connection as? HeadsetWidgetConnection.Connected
            if (current != null && currentDevice() === manager && current.id == connectionId &&
                current.pendingMode == mode
            ) {
                setConnection(current.finishModeChange(confirmed))
                if (!confirmed) showNotice(HeadsetWidgetNotice.ModeFailed)
            }
        }
    }

    private fun currentDevice(): DeviceConnectionManager? =
        (serviceStatus?.value as? ConnectionStatus.Connected)?.deviceManager

    private fun publishDevice(manager: DeviceConnectionManager, settingIds: Set<String>) {
        if (currentDevice() !== manager) return
        val device = manager.device
        val previous = mutableState.value.connection as? HeadsetWidgetConnection.Connected
        setConnection(
            HeadsetWidgetConnection.Connected(
                id = manager.connectionId,
                name = translateDeviceModel(device.model()),
                controls = HeadsetWidgetControls.read(settingIds, device::setting),
                pendingMode = previous?.takeIf { it.id == manager.connectionId }?.pendingMode,
            ),
        )
    }

    private fun setConnection(connection: HeadsetWidgetConnection) {
        mutableState.update { it.copy(connection = connection) }
    }

    private fun clearNotice() {
        noticeExpiry?.cancel()
        mutableState.update { it.copy(notice = null) }
    }

    private fun showNotice(notice: HeadsetWidgetNotice) {
        noticeExpiry?.cancel()
        mutableState.update { it.copy(notice = notice) }
        noticeExpiry = scope.launch {
            delay(4_000)
            mutableState.update { it.copy(notice = null) }
        }
    }

    private companion object {
        const val TAG = "HeadsetWidget"
    }
}
