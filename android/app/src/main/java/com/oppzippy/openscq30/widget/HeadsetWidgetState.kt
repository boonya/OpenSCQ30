package com.oppzippy.openscq30.widget

import com.oppzippy.openscq30.lib.wrapper.PairedDevice
import com.oppzippy.openscq30.lib.wrapper.Setting
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal const val AMBIENT_SOUND_MODE_SETTING = "ambientSoundMode"
internal const val MULTIPOINT_CATEGORY = "dualConnections"
private const val MULTIPOINT_ENABLED_SETTING = "dualConnections"
private const val MULTIPOINT_DEVICES_SETTING = "dualConnectionsDevices"

internal data class HeadsetWidgetState(
    val connection: HeadsetWidgetConnection = HeadsetWidgetConnection.Disconnected,
    val pairedDevices: List<PairedDevice> = emptyList(),
    val notice: HeadsetWidgetNotice? = null,
)

internal sealed interface HeadsetWidgetConnection {
    data object Disconnected : HeadsetWidgetConnection
    data object Connecting : HeadsetWidgetConnection
    data class Connected(
        val id: String,
        val name: String,
        val controls: HeadsetWidgetControls,
        val pendingMode: String? = null,
    ) : HeadsetWidgetConnection {
        val selectedMode: String?
            get() = pendingMode?.takeIf { id -> controls.modes.any { it.id == id } } ?: controls.confirmedMode

        fun beginModeChange(mode: String): Connected? =
            if (mode == selectedMode || controls.modes.none { it.id == mode }) null else copy(pendingMode = mode)

        fun finishModeChange(confirmed: Boolean): Connected = copy(
            pendingMode = null,
            controls = if (confirmed) controls.copy(confirmedMode = pendingMode) else controls,
        )
    }
}

internal enum class HeadsetWidgetNotice { ModeFailed, ConnectionFailed }

internal sealed interface HeadsetWidgetConnectAction {
    data object AddHeadphones : HeadsetWidgetConnectAction
    data class ConnectDirectly(val macAddress: String) : HeadsetWidgetConnectAction
    data object ChooseHeadphones : HeadsetWidgetConnectAction
}

internal fun headsetWidgetConnectAction(pairedDevices: List<PairedDevice>): HeadsetWidgetConnectAction =
    when (pairedDevices.size) {
        0 -> HeadsetWidgetConnectAction.AddHeadphones
        1 -> HeadsetWidgetConnectAction.ConnectDirectly(pairedDevices.single().macAddress)
        else -> HeadsetWidgetConnectAction.ChooseHeadphones
    }

internal data class HeadsetWidgetMode(val id: String, val label: String)

internal data class HeadsetWidgetMultipoint(val enabled: Boolean?, val connectedSources: List<String>)

internal enum class HeadsetWidgetBatteryKind(val levelId: String, val chargingId: String? = null) {
    Left("batteryLevelLeft", "isChargingLeft"),
    Right("batteryLevelRight", "isChargingRight"),
    Case("caseBatteryLevel"),
    Combined("batteryLevel"),
}

internal data class HeadsetWidgetBatteryLevel(val level: Int, val steps: Int)

internal data class HeadsetWidgetBattery(
    val kind: HeadsetWidgetBatteryKind,
    val level: HeadsetWidgetBatteryLevel?,
    val charging: Boolean,
)

internal data class HeadsetWidgetControls(
    val modes: List<HeadsetWidgetMode>,
    val confirmedMode: String?,
    val batteries: List<HeadsetWidgetBattery>,
    val multipoint: HeadsetWidgetMultipoint?,
) {
    companion object {
        fun read(settingIds: Set<String>, setting: (String) -> Setting?): HeadsetWidgetControls {
            val ambientSound = if (AMBIENT_SOUND_MODE_SETTING in settingIds) {
                setting(AMBIENT_SOUND_MODE_SETTING) as? Setting.SelectSetting
            } else {
                null
            }
            val modes = ambientSound?.setting?.let { select ->
                select.options.zip(select.localizedOptions, ::HeadsetWidgetMode)
            }.orEmpty()

            // Supported IDs are distinct from current values: a bud or case can report no reading.
            val hasSeparateBudLevels = HeadsetWidgetBatteryKind.Left.levelId in settingIds ||
                HeadsetWidgetBatteryKind.Right.levelId in settingIds
            val batteries = HeadsetWidgetBatteryKind.entries.mapNotNull { kind ->
                val duplicatesBudLevels = kind == HeadsetWidgetBatteryKind.Combined && hasSeparateBudLevels
                if (kind.levelId !in settingIds || duplicatesBudLevels) return@mapNotNull null
                val level = (setting(kind.levelId) as? Setting.InformationSetting)?.value?.toBatteryLevel()
                val charging = kind.chargingId?.let { setting(it) as? Setting.InformationSetting }?.value == "Yes"
                HeadsetWidgetBattery(kind, level, charging)
            }

            val multipoint = if (MULTIPOINT_ENABLED_SETTING in settingIds || MULTIPOINT_DEVICES_SETTING in settingIds) {
                val toggle = setting(MULTIPOINT_ENABLED_SETTING) as? Setting.ToggleSetting
                val devices = setting(MULTIPOINT_DEVICES_SETTING) as? Setting.MultiSelectWithRemoveSetting
                val connectedIds = devices?.values.orEmpty().toSet()
                val names = devices?.setting?.let { select ->
                    select.options.mapIndexedNotNull { index, id ->
                        id.takeIf { it in connectedIds }?.let {
                            select.localizedOptions.getOrNull(index)?.takeUnless(String::isBlank) ?: id
                        }
                    }
                }.orEmpty()
                HeadsetWidgetMultipoint(toggle?.value, names)
            } else {
                null
            }

            return HeadsetWidgetControls(modes, ambientSound?.value, batteries, multipoint)
        }
    }
}

private fun String.toBatteryLevel(): HeadsetWidgetBatteryLevel? {
    val parts = split('/', limit = 2)
    val level = parts[0].toIntOrNull() ?: return null
    val steps = parts.getOrNull(1)?.toIntOrNull() ?: return null
    return if (steps > 0 && level in 0..steps) HeadsetWidgetBatteryLevel(level, steps) else null
}

internal suspend fun awaitHeadsetWidgetModeConfirmation(
    mode: String,
    changes: StateFlow<Int>,
    readMode: () -> String?,
    writeMode: suspend (String) -> Unit,
    timeoutMillis: Long = 5_000,
): Boolean = withTimeoutOrNull(timeoutMillis) {
    writeMode(mode)
    changes.first { readMode() == mode }
    true
} ?: false
