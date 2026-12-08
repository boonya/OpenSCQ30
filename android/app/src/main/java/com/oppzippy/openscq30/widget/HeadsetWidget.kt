package com.oppzippy.openscq30.widget

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.RadioButton
import androidx.glance.appwidget.RadioButtonDefaults
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.action.actionStartService
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.selectableGroup
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.oppzippy.openscq30.R
import com.oppzippy.openscq30.features.soundcoredevice.service.DeviceService
import com.oppzippy.openscq30.ui.theme.OpenSCQ30GlanceTheme
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface HeadsetWidgetEntryPoint {
    fun headsetWidgetController(): HeadsetWidgetController
}

class HeadsetWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entryPoint = EntryPointAccessors.fromApplication<HeadsetWidgetEntryPoint>(context)
        val controller = entryPoint.headsetWidgetController()
        controller.refreshPairedDevices()

        provideContent {
            val state by controller.state.collectAsState()
            val dynamicColor by controller.dynamicColorFlow.collectAsState()
            OpenSCQ30GlanceTheme(dynamicColor = dynamicColor) {
                Scaffold(horizontalPadding = 12.dp) {
                    when (val connection = state.connection) {
                        is HeadsetWidgetConnection.Connected -> ConnectedHeadset(connection, state.notice)
                        else -> HeadsetConnectionButton(state)
                    }
                }
            }
        }
    }
}

class SelectHeadsetWidgetMode : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val connectionId = parameters[connectionIdKey] ?: return
        val mode = parameters[modeKey] ?: return
        EntryPointAccessors.fromApplication<HeadsetWidgetEntryPoint>(context)
            .headsetWidgetController().selectMode(connectionId, mode)
    }

    companion object {
        internal val connectionIdKey = ActionParameters.Key<String>("connectionId")
        internal val modeKey = ActionParameters.Key<String>("mode")
    }
}

@Composable
private fun HeadsetConnectionButton(state: HeadsetWidgetState) {
    val context = LocalContext.current
    val connecting = state.connection == HeadsetWidgetConnection.Connecting
    val connectAction = headsetWidgetConnectAction(state.pairedDevices)
    val action: Action = when (connectAction) {
        HeadsetWidgetConnectAction.AddHeadphones ->
            actionStartActivity(HeadsetWidgetDestination.AddHeadphones.toIntent(context))

        HeadsetWidgetConnectAction.ChooseHeadphones ->
            actionStartActivity(HeadsetWidgetDestination.ChooseHeadphones.toIntent(context))

        is HeadsetWidgetConnectAction.ConnectDirectly -> actionStartService(
            Intent(context, DeviceService::class.java).apply {
                action = DeviceService.ACTION_CONNECT_FROM_HEADSET_WIDGET
                putExtra(DeviceService.INTENT_EXTRA_MAC_ADDRESS, connectAction.macAddress)
            },
            isForegroundService = true,
        )
    }
    val buttonText = when {
        connecting -> R.string.headset_widget_connecting
        connectAction is HeadsetWidgetConnectAction.AddHeadphones -> R.string.headset_widget_add_headphones
        else -> R.string.headset_widget_connect
    }

    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Button(
                text = context.getString(buttonText),
                onClick = action,
                enabled = !connecting,
                colors = if (connecting) {
                    ButtonDefaults.buttonColors(GlanceTheme.colors.surfaceVariant, GlanceTheme.colors.onSurfaceVariant)
                } else {
                    ButtonDefaults.buttonColors()
                },
            )
            if (!connecting && state.notice == HeadsetWidgetNotice.ConnectionFailed) {
                Text(
                    context.getString(R.string.headset_widget_connection_failed),
                    style = TextStyle(color = GlanceTheme.colors.error, fontSize = 12.sp),
                )
            }
        }
    }
}

@Composable
private fun ConnectedHeadset(connection: HeadsetWidgetConnection.Connected, notice: HeadsetWidgetNotice?) {
    val context = LocalContext.current
    val size = LocalSize.current
    val fontScale = context.resources.configuration.fontScale
    val modes = connection.controls.modes
    val stackedModes = modes.any { soundModeIcon(it.id) == null } || size.width.value < 24 + modes.size * 48
    val showSourceNames = size.width >= 270.dp && fontScale <= 1.25f
    val scroll = stackedModes || size.height < 192.dp || fontScale > 1.25f
    val comfortable = size.height >= 208.dp && !scroll
    val sectionGap = if (comfortable) 8.dp else 4.dp
    val content: @Composable () -> Unit = {
        val layout = if (scroll) GlanceModifier.fillMaxWidth() else GlanceModifier.fillMaxSize()
        Column(layout.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val modeFailed = notice == HeadsetWidgetNotice.ModeFailed
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (modeFailed) context.getString(R.string.headset_widget_mode_failed) else connection.name,
                    modifier = GlanceModifier.defaultWeight(),
                    style = TextStyle(
                        color = if (modeFailed) GlanceTheme.colors.error else GlanceTheme.colors.onSurface,
                        fontSize = if (comfortable) 17.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = if (modeFailed) 2 else 1,
                )
                if (!modeFailed) {
                    Spacer(GlanceModifier.width(6.dp))
                    Box(
                        GlanceModifier.size(6.dp)
                            .cornerRadius(3.dp)
                            .background(GlanceTheme.colors.primary),
                    ) {}
                }
            }
            if (connection.controls.modes.isNotEmpty()) {
                Spacer(GlanceModifier.height(sectionGap))
                AmbientSoundModes(connection, stackedModes)
            }
            if (connection.controls.batteries.isNotEmpty()) {
                Spacer(GlanceModifier.height(sectionGap))
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    connection.controls.batteries.forEach { battery ->
                        BatteryIndicator(battery, GlanceModifier.defaultWeight(), comfortable)
                    }
                }
            }
            connection.controls.multipoint?.let { multipoint ->
                Spacer(GlanceModifier.height(sectionGap))
                Box(GlanceModifier.fillMaxWidth().height(1.dp).background(GlanceTheme.colors.surfaceVariant)) {}
                MultipointStatus(multipoint, connection.id, showSourceNames)
            }
        }
    }
    if (scroll) {
        LazyColumn(GlanceModifier.fillMaxSize()) { item { content() } }
    } else {
        content()
    }
}

private fun soundModeIcon(id: String): Int? = when (id) {
    "NoiseCanceling" -> R.drawable.widget_mode_noise_canceling
    "Transparency" -> R.drawable.widget_mode_transparency
    "Normal" -> R.drawable.widget_mode_normal
    else -> null
}

@Composable
private fun AmbientSoundModes(connection: HeadsetWidgetConnection.Connected, stacked: Boolean) {
    val modes = connection.controls.modes
    val modifier = GlanceModifier.fillMaxWidth()
        .selectableGroup()
        .cornerRadius(16.dp)
        .background(GlanceTheme.colors.surfaceVariant)
        .padding(3.dp)
    if (stacked) {
        Column(modifier) {
            modes.forEach { mode -> AmbientSoundMode(connection, mode, GlanceModifier.fillMaxWidth()) }
        }
    } else {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            modes.forEach { mode -> AmbientSoundMode(connection, mode, GlanceModifier.defaultWeight()) }
        }
    }
}

@Composable
private fun AmbientSoundMode(
    connection: HeadsetWidgetConnection.Connected,
    mode: HeadsetWidgetMode,
    modifier: GlanceModifier,
) {
    val context = LocalContext.current
    val selected = mode.id == connection.selectedMode
    val icon = soundModeIcon(mode.id)
    val foreground = if (selected) GlanceTheme.colors.onPrimary else GlanceTheme.colors.onSurfaceVariant
    // The launcher can reuse RemoteViews; omitting the background would leave the old fill in place.
    val background = modifier.cornerRadius(13.dp)
        .background(if (selected) GlanceTheme.colors.primary else GlanceTheme.colors.surfaceVariant)
    val label = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> mode.label
        selected -> context.getString(R.string.headset_widget_mode_selected, mode.label)
        else -> context.getString(R.string.headset_widget_mode_not_selected, mode.label)
    }
    val action = actionRunCallback<SelectHeadsetWidgetMode>(
        actionParametersOf(
            SelectHeadsetWidgetMode.connectionIdKey to connection.id,
            SelectHeadsetWidgetMode.modeKey to mode.id,
        ),
    )
    if (icon == null) {
        // A model-specific mode must remain identifiable even when it has no dedicated asset.
        RadioButton(
            checked = selected,
            onClick = action,
            modifier = background.semantics { contentDescription = label },
            text = mode.label,
            style = TextStyle(color = foreground, fontSize = 12.sp),
            colors = RadioButtonDefaults.colors(Color.Transparent, Color.Transparent),
        )
    } else {
        Box(background.height(48.dp), contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(icon),
                contentDescription = null,
                modifier = GlanceModifier.size(26.dp),
                colorFilter = ColorFilter.tint(foreground),
            )
            // Keep the focusable, checkable control and its action; only hide the stock glyph.
            // Exactly one segment's checked state comes from the widget's existing mode selection.
            RadioButton(
                checked = selected,
                onClick = action,
                modifier = GlanceModifier.fillMaxSize().semantics { contentDescription = label },
                colors = RadioButtonDefaults.colors(Color.Transparent, Color.Transparent),
            )
        }
    }
}

@Composable
private fun BatteryIndicator(battery: HeadsetWidgetBattery, modifier: GlanceModifier, comfortable: Boolean) {
    val context = LocalContext.current
    val label = context.getString(
        when (battery.kind) {
            HeadsetWidgetBatteryKind.Left -> R.string.headset_widget_battery_left
            HeadsetWidgetBatteryKind.Right -> R.string.headset_widget_battery_right
            HeadsetWidgetBatteryKind.Case -> R.string.headset_widget_battery_case
            HeadsetWidgetBatteryKind.Combined -> R.string.headset_widget_battery_combined
        },
    )
    val level = battery.level
    val description = if (level != null) {
        context.getString(R.string.headset_widget_battery_level, label, level.level, level.steps)
    } else {
        context.getString(R.string.headset_widget_battery_unavailable, label)
    }
    val batteryDescription = if (battery.charging) {
        context.getString(R.string.headset_widget_battery_charging, description)
    } else {
        description
    }
    val color = GlanceTheme.colors.onSurfaceVariant
    val glyphHeight = if (comfortable) 38.dp else 30.dp
    val glyphWidth = if (comfortable) 50.dp else 40.dp
    val outline = remember(battery.kind) { headsetBatteryGlyph(battery.kind) }
    val fill = remember(battery.kind, level) { level?.let { headsetBatteryGlyph(battery.kind, it) } }
    Column(
        modifier.semantics { contentDescription = batteryDescription },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(GlanceModifier.width(glyphWidth + 16.dp).height(glyphHeight), contentAlignment = Alignment.Center) {
            if (fill != null) {
                Image(
                    provider = ImageProvider(fill),
                    contentDescription = null,
                    alpha = .72f,
                    colorFilter = ColorFilter.tint(GlanceTheme.colors.primary),
                    modifier = GlanceModifier.width(glyphWidth).height(glyphHeight),
                )
            }
            Image(
                provider = ImageProvider(outline),
                contentDescription = null,
                colorFilter = ColorFilter.tint(color),
                modifier = GlanceModifier.width(glyphWidth).height(glyphHeight),
            )
            if (level == null || battery.charging) {
                Row(
                    GlanceModifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (level == null) {
                        Text("—", style = TextStyle(color = color, fontSize = 12.sp))
                    }
                    if (battery.charging) {
                        Image(
                            provider = ImageProvider(R.drawable.bolt_24px),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(GlanceTheme.colors.primary),
                            modifier = GlanceModifier.size(14.dp),
                        )
                    }
                }
            }
        }
        Spacer(GlanceModifier.height(2.dp))
        Text(label, style = TextStyle(color = color, fontSize = if (comfortable) 12.sp else 11.sp))
    }
}

@Composable
private fun MultipointStatus(multipoint: HeadsetWidgetMultipoint, connectionId: String, showSourceNames: Boolean) {
    val context = LocalContext.current
    val names = multipoint.connectedSources
    val showNames = names.isNotEmpty() && showSourceNames
    val status = when {
        names.isEmpty() && multipoint.enabled == false -> context.getString(R.string.headset_widget_multipoint_off)
        names.isEmpty() -> context.getString(R.string.headset_widget_no_sources)
        showNames -> names.joinToString(" · ")
        else -> context.resources.getQuantityString(R.plurals.headset_widget_source_count, names.size, names.size)
    }
    val statusDescription = if (showNames) {
        context.getString(R.string.headset_widget_connected_sources, names.joinToString(", "))
    } else {
        status
    }
    val color = GlanceTheme.colors.onSurfaceVariant
    val primary = GlanceTheme.colors.primary
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Image(
            provider = ImageProvider(R.drawable.devices_other_24px),
            contentDescription = null,
            modifier = GlanceModifier.size(19.dp),
            colorFilter = ColorFilter.tint(color),
        )
        Spacer(GlanceModifier.width(6.dp))
        Text(
            status,
            modifier = GlanceModifier.defaultWeight().semantics { contentDescription = statusDescription },
            style = TextStyle(color = color, fontSize = 12.sp),
            maxLines = 2,
        )
        Spacer(GlanceModifier.width(4.dp))
        Row(
            modifier = GlanceModifier.height(48.dp)
                .clickable(actionStartActivity(HeadsetWidgetDestination.Multipoint(connectionId).toIntent(context)))
                .padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                context.getString(R.string.headset_widget_manage),
                style = TextStyle(color = primary, fontSize = 12.sp, fontWeight = FontWeight.Bold),
            )
            Image(
                provider = ImageProvider(R.drawable.widget_manage_chevron),
                contentDescription = null,
                colorFilter = ColorFilter.tint(primary),
                modifier = GlanceModifier.size(15.dp),
            )
        }
    }
}
