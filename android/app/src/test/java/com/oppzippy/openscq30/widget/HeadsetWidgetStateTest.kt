package com.oppzippy.openscq30.widget

import com.oppzippy.openscq30.lib.wrapper.PairedDevice
import com.oppzippy.openscq30.lib.wrapper.Select
import com.oppzippy.openscq30.lib.wrapper.Setting
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HeadsetWidgetStateTest {
    private val soundModes = Setting.SelectSetting(
        Select(
            listOf("NoiseCanceling", "Transparency", "Normal"),
            listOf("Шумозаглушення", "Прозорість", "Нормальний"),
        ),
        "NoiseCanceling",
    )

    @Test
    fun liberty5KeepsDeviceModeOrderAndReportsOnlyConnectedNamedSources() {
        val settings = mapOf(
            AMBIENT_SOUND_MODE_SETTING to soundModes,
            "dualConnections" to Setting.ToggleSetting(true),
            "dualConnectionsDevices" to Setting.MultiSelectWithRemoveSetting(
                Select(listOf("a", "b", "c"), listOf("Phone", "Spare", "Laptop")),
                listOf("c", "a"),
            ),
        )
        val controls = HeadsetWidgetControls.read(settings.keys, settings::get)

        assertEquals(soundModes.setting.options, controls.modes.map { it.id })
        assertEquals(soundModes.setting.localizedOptions, controls.modes.map { it.label })
        assertEquals("NoiseCanceling", controls.confirmedMode)
        assertEquals(HeadsetWidgetMultipoint(true, listOf("Phone", "Laptop")), controls.multipoint)
    }

    @Test
    fun noConnectedSourcesDoesNotRemoveMultipointSupport() {
        val controls = HeadsetWidgetControls.read(setOf("dualConnections")) { Setting.ToggleSetting(false) }
        assertEquals(HeadsetWidgetMultipoint(false, emptyList()), controls.multipoint)
    }

    @Test
    fun batteryReadingsRemainIndependentAndMissingIsNotZeroOrCombined() {
        val settings = mapOf(
            "batteryLevelLeft" to information("6/10"),
            "isChargingLeft" to information("Yes"),
            "isChargingRight" to null,
            "batteryLevelRight" to null,
            "caseBatteryLevel" to information("3/10"),
            "batteryLevel" to information("9/10"),
        )
        val controls = HeadsetWidgetControls.read(settings.keys, settings::get)

        assertEquals(
            listOf(
                HeadsetWidgetBattery(HeadsetWidgetBatteryKind.Left, HeadsetWidgetBatteryLevel(6, 10), true),
                HeadsetWidgetBattery(HeadsetWidgetBatteryKind.Right, null, false),
                HeadsetWidgetBattery(HeadsetWidgetBatteryKind.Case, HeadsetWidgetBatteryLevel(3, 10), false),
            ),
            controls.batteries,
        )

        val next = settings + mapOf(
            "batteryLevelRight" to information("0/10"),
            "isChargingLeft" to information("No"),
            "isChargingRight" to information("Yes"),
            "caseBatteryLevel" to information("255/10"),
        )
        val updated = HeadsetWidgetControls.read(next.keys, next::get)
        assertEquals(
            listOf(
                HeadsetWidgetBattery(HeadsetWidgetBatteryKind.Left, HeadsetWidgetBatteryLevel(6, 10), false),
                HeadsetWidgetBattery(HeadsetWidgetBatteryKind.Right, HeadsetWidgetBatteryLevel(0, 10), true),
                HeadsetWidgetBattery(HeadsetWidgetBatteryKind.Case, null, false),
            ),
            updated.batteries,
        )
    }

    @Test
    fun combinedBatteryAndMissingCapabilitiesDoNotInheritOtherModelsControls() {
        val settings = mapOf("batteryLevel" to information("3/5"))
        val controls = HeadsetWidgetControls.read(settings.keys, settings::get)

        assertTrue(controls.modes.isEmpty())
        assertNull(controls.confirmedMode)
        assertNull(controls.multipoint)
        assertEquals(
            listOf(HeadsetWidgetBattery(HeadsetWidgetBatteryKind.Combined, HeadsetWidgetBatteryLevel(3, 5), false)),
            controls.batteries,
        )
    }

    @Test
    fun connectionActionDependsOnNumberOfSavedPairs() {
        val first = PairedDevice("00:00:00:00:00:01", "A3957", true)
        val second = PairedDevice("00:00:00:00:00:02", "A3004", true)

        assertEquals(HeadsetWidgetConnectAction.AddHeadphones, headsetWidgetConnectAction(emptyList()))
        assertEquals(
            HeadsetWidgetConnectAction.ConnectDirectly(first.macAddress),
            headsetWidgetConnectAction(listOf(first)),
        )
        assertEquals(HeadsetWidgetConnectAction.ChooseHeadphones, headsetWidgetConnectAction(listOf(first, second)))
    }

    @Test
    fun modeChangeIsOptimisticAndRollsBackToLatestConfirmedModeOnFailure() {
        val current = connectedWithModes()
        assertNull(current.beginModeChange("Unsupported"))
        assertNull(current.beginModeChange("NoiseCanceling"))
        val pending = checkNotNull(current.beginModeChange("Transparency"))
        assertEquals("Transparency", pending.selectedMode)
        assertEquals("NoiseCanceling", pending.controls.confirmedMode)

        val updated = pending.copy(controls = pending.controls.copy(confirmedMode = "Normal"))
        assertEquals("Transparency", updated.selectedMode)
        assertEquals("Normal", updated.finishModeChange(confirmed = false).selectedMode)
        assertEquals("Transparency", updated.finishModeChange(confirmed = true).selectedMode)
    }

    @Test
    fun modeWriteCompletionAloneDoesNotConfirmTheSelection() = runTest {
        val changes = MutableStateFlow(0)
        var deviceMode = "NoiseCanceling"
        val confirmed = async {
            awaitHeadsetWidgetModeConfirmation(
                "Transparency",
                changes,
                readMode = { deviceMode },
                writeMode = { assertEquals("Transparency", it) },
            )
        }
        runCurrent()
        assertFalse(confirmed.isCompleted)

        changes.value++ // An unrelated battery/source update does not confirm the mode.
        runCurrent()
        assertFalse(confirmed.isCompleted)
        deviceMode = "Transparency"
        changes.value++
        assertTrue(confirmed.await())
    }

    @Test
    fun modeChangeTimesOutDuringEitherWriteOrConfirmation() = runTest {
        val changes = MutableStateFlow(0)
        assertFalse(
            awaitHeadsetWidgetModeConfirmation("Transparency", changes, { "Normal" }, { delay(10_000) }),
        )
        assertFalse(awaitHeadsetWidgetModeConfirmation("Transparency", changes, { "Normal" }, {}))
    }

    @Test
    fun failedWriteIsNotConfirmedEvenIfTheReadbackMatches() = runTest {
        val writeFailure = IllegalStateException("Connection closed")
        val result = runCatching {
            awaitHeadsetWidgetModeConfirmation(
                "Transparency",
                MutableStateFlow(0),
                readMode = { "Transparency" },
                writeMode = { throw writeFailure },
            )
        }
        val error = result.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(writeFailure.message, error?.message)
    }

    private fun connectedWithModes(): HeadsetWidgetConnection.Connected = HeadsetWidgetConnection.Connected(
        id = "liberty-5-connection",
        name = "Liberty 5",
        controls = HeadsetWidgetControls.read(setOf(AMBIENT_SOUND_MODE_SETTING)) { soundModes },
    )

    private fun information(value: String) = Setting.InformationSetting(value, "unused localized display value")
}
