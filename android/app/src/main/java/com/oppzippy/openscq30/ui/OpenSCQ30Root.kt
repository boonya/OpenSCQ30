package com.oppzippy.openscq30.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.oppzippy.openscq30.R
import com.oppzippy.openscq30.features.preferences.prefersDarkTheme
import com.oppzippy.openscq30.features.preferences.prefersDynamicColor
import com.oppzippy.openscq30.features.soundcoredevice.service.ConnectionStatus
import com.oppzippy.openscq30.ui.deviceselection.DeviceSelectionScreen
import com.oppzippy.openscq30.ui.devicesettings.DeviceSettingsScreen
import com.oppzippy.openscq30.ui.theme.OpenSCQ30Theme
import com.oppzippy.openscq30.ui.utils.Loading
import com.oppzippy.openscq30.widget.HeadsetWidgetDestination
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun OpenSCQ30Root(
    widgetDestinations: StateFlow<HeadsetWidgetDestination?>,
    isCurrentConnection: (String) -> Boolean,
    onWidgetDestinationHandled: (HeadsetWidgetDestination) -> Unit,
    viewModel: OpenSCQ30RootViewModel = hiltViewModel(),
) {
    viewModel.toastHandler.Show()
    OpenSCQ30Theme(
        darkTheme = prefersDarkTheme(),
        dynamicColor = prefersDynamicColor(),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(Modifier.safeDrawingPadding()) {
                if (viewModel.version2BreakingChangesMessage.shouldShow.collectAsState(false).value) {
                    WhatsNew(
                        messageHtml = stringResource(R.string.version_2_breaking_changes),
                        onClose = { viewModel.version2BreakingChangesMessage.setShown() },
                    )
                }

                val connectionStatus by viewModel.connectionStatusFlow.collectAsState()
                val widgetDestination by widgetDestinations.collectAsState()
                val multipointRequest = widgetDestination as? HeadsetWidgetDestination.Multipoint
                val selectionRequest = widgetDestination.takeUnless { it is HeadsetWidgetDestination.Multipoint }
                val isConnected =
                    connectionStatus is ConnectionStatus.Connected || connectionStatus is ConnectionStatus.Connecting
                LaunchedEffect(widgetDestination, connectionStatus) {
                    val request = widgetDestination ?: return@LaunchedEffect
                    if (request is HeadsetWidgetDestination.Multipoint) {
                        if (!isCurrentConnection(request.connectionId)) {
                            viewModel.toastHandler.add(
                                R.string.headset_widget_multipoint_unavailable,
                                Toast.LENGTH_SHORT,
                            )
                            onWidgetDestinationHandled(request)
                        }
                    } else if (isConnected) {
                        // A selection shortcut never disconnects headphones that connected in the meantime.
                        onWidgetDestinationHandled(request)
                    }
                }
                BackHandler(enabled = isConnected) {
                    viewModel.stopDeviceService()
                }
                AnimatedContent(
                    targetState = isConnected,
                    transitionSpec = {
                        val widthDivisor = if (targetState) 2 else -2
                        slideInHorizontally { width -> width / widthDivisor } + fadeIn() togetherWith
                            slideOutHorizontally { width -> width / -widthDivisor } + fadeOut() using
                            SizeTransform(
                                clip = false,
                            )
                    },
                    label = "Selection to Settings animation",
                ) { animationIsConnected ->
                    if (animationIsConnected) {
                        val deviceSettings = viewModel.deviceSettingsManager.collectAsState().value
                        if (deviceSettings != null) {
                            DeviceSettingsScreen(
                                connectionStatus = connectionStatus,
                                multipointRequest = multipointRequest,
                                onMultipointRequestHandled = onWidgetDestinationHandled,
                                onBack = { viewModel.stopDeviceService() },
                                setSettingValues = { deviceSettings.setSettingValues(it) },
                                allSettingsFlow = deviceSettings.allSettingsFlow,
                                categoryIdsFlow = deviceSettings.categoryIdsFlow,
                                getSettingsInCategoryFlow = { deviceSettings.getSettingsInCategoryFlow(it) },
                                quickPresetSlotsFlow = deviceSettings.quickPresetSlots,
                                onQuickPresetSlotChange = { index, name ->
                                    deviceSettings.setQuickPresetSlot(index, name)
                                },
                                quickPresetsFlow = deviceSettings.quickPresetsFlow,
                                activateQuickPreset = { deviceSettings.activateQuickPreset(it) },
                                createQuickPreset = { deviceSettings.createQuickPreset(it) },
                                deleteQuickPreset = { deviceSettings.deleteQuickPreset(it) },
                                toggleQuickPresetSetting = { name: String, settingId: String, enabled: Boolean ->
                                    deviceSettings.toggleQuickPresetSetting(name, settingId, enabled)
                                },
                                featuredSettingSlotsFlow = deviceSettings.featuredSettingSlots,
                                onFeaturedSettingSlotChange = { index, name ->
                                    deviceSettings.setFeaturedSettingSlot(index, name)
                                },
                                onQuickPresetLoadCurrentSettings = { deviceSettings.createQuickPreset(it) },
                                legacyEqualizerProfilesFlow = deviceSettings.legacyEqualizerProfilesFlow,
                                onMigrateLegacyEqualizerProfile = { deviceSettings.migrateLegacyEqualizerProfile(it) },
                            )
                        } else {
                            Loading()
                        }
                    } else {
                        DeviceSelectionScreen(
                            onDeviceSelected = { viewModel.selectDevice(it.macAddress) },
                            widgetDestination = if (isConnected) null else selectionRequest,
                            onWidgetDestinationHandled = onWidgetDestinationHandled,
                        )
                    }
                }
            }
        }
    }
}
