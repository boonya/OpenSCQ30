package com.oppzippy.openscq30.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.util.TypedValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
    val stackedModes = fontScale > 1.25f || modesNeedMoreWidth(context, size.width.value, connection.controls.modes)
    val showSourceNames = size.width >= 270.dp && fontScale <= 1.25f
    val scroll = stackedModes || size.height < 126.dp
    val comfortable = size.width >= 270.dp && size.height >= 178.dp && fontScale <= 1.15f && !scroll
    val sectionGap = if (comfortable) 8.dp else 3.dp
    val content: @Composable () -> Unit = {
        val layout = if (scroll) GlanceModifier.fillMaxWidth() else GlanceModifier.fillMaxSize()
        Column(layout.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val modeFailed = notice == HeadsetWidgetNotice.ModeFailed
            Text(
                if (modeFailed) context.getString(R.string.headset_widget_mode_failed) else connection.name,
                style = TextStyle(
                    color = if (modeFailed) GlanceTheme.colors.error else GlanceTheme.colors.onSurface,
                    fontSize = if (comfortable) 16.sp else 14.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = if (modeFailed && stackedModes) 2 else 1,
            )
            if (connection.controls.modes.isNotEmpty()) {
                Spacer(GlanceModifier.height(sectionGap))
                AmbientSoundModes(connection, stackedModes, comfortable)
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
                MultipointStatus(multipoint, connection.id, showSourceNames, comfortable)
            }
        }
    }
    if (scroll) {
        LazyColumn(GlanceModifier.fillMaxSize()) { item { content() } }
    } else {
        content()
    }
}

private fun modesNeedMoreWidth(context: Context, widthDp: Float, modes: List<HeadsetWidgetMode>): Boolean {
    if (modes.isEmpty()) return false
    if (modes.size > 3) return true
    val metrics = context.resources.displayMetrics
    val paint = Paint().apply { textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, metrics) }
    // Reserve room for widget padding, gaps between buttons, and the native radio glyph.
    val labelWidth = ((widthDp - 24 - (modes.size - 1) * 4) / modes.size - 36) * metrics.density
    return modes.any { paint.measureText(it.label) > labelWidth * 2.7f }
}

@Composable
private fun AmbientSoundModes(connection: HeadsetWidgetConnection.Connected, stacked: Boolean, comfortable: Boolean) {
    val modes = connection.controls.modes
    val modifier = GlanceModifier.fillMaxWidth().selectableGroup()
    if (stacked) {
        Column(modifier) {
            modes.forEach { mode -> AmbientSoundMode(connection, mode, GlanceModifier.fillMaxWidth()) }
        }
    } else {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            modes.forEachIndexed { index, mode ->
                if (index > 0) Spacer(GlanceModifier.width(4.dp))
                val button = GlanceModifier.defaultWeight()
                AmbientSoundMode(connection, mode, if (comfortable) button.height(48.dp) else button)
            }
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
    val accessibleModifier = if (selected && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        // Glance represents radio buttons with an icon and text on older Android versions.
        val selectedLabel = context.getString(R.string.headset_widget_mode_selected, mode.label)
        modifier.semantics { contentDescription = selectedLabel }
    } else {
        modifier
    }
    RadioButton(
        checked = selected,
        onClick = actionRunCallback<SelectHeadsetWidgetMode>(
            actionParametersOf(
                SelectHeadsetWidgetMode.connectionIdKey to connection.id,
                SelectHeadsetWidgetMode.modeKey to mode.id,
            ),
        ),
        modifier = accessibleModifier
            .cornerRadius(12.dp)
            .background(if (selected) GlanceTheme.colors.primaryContainer else GlanceTheme.colors.surfaceVariant),
        text = mode.label,
        style = TextStyle(
            color = if (selected) GlanceTheme.colors.onPrimaryContainer else GlanceTheme.colors.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        ),
        // Glance's radio tint does not accept resource-backed providers (system colors).
        colors = RadioButtonDefaults.colors(
            checkedColor = GlanceTheme.colors.onPrimaryContainer.getColor(context),
            uncheckedColor = GlanceTheme.colors.onSurfaceVariant.getColor(context),
        ),
        maxLines = 3,
    )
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
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
        if (level != null) {
            Image(
                provider = ImageProvider(batteryIcon(level)),
                contentDescription = batteryDescription,
                colorFilter = ColorFilter.tint(color),
                modifier = GlanceModifier
                    .width(if (comfortable) 24.dp else 20.dp)
                    .height(if (comfortable) 17.dp else 14.dp),
            )
        } else {
            Text(
                "—",
                modifier = GlanceModifier.semantics { contentDescription = batteryDescription },
                style = TextStyle(color = color, fontSize = 12.sp),
            )
        }
        if (battery.charging) {
            Image(
                provider = ImageProvider(R.drawable.bolt_24px),
                contentDescription = null,
                colorFilter = ColorFilter.tint(GlanceTheme.colors.primary),
                modifier = GlanceModifier.size(12.dp),
            )
        }
        Spacer(GlanceModifier.width(2.dp))
        Text(label, style = TextStyle(color = color, fontSize = if (comfortable) 12.sp else 11.sp))
    }
}

private fun batteryIcon(level: HeadsetWidgetBatteryLevel): Bitmap =
    Bitmap.createBitmap(60, 42, Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(2f, 9f, 53f, 33f, 4f, 4f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawRect(54f, 16f, 59f, 26f, paint)
        canvas.drawRect(6f, 13f, 6f + 43f * level.level / level.steps, 29f, paint)
    }

@Composable
private fun MultipointStatus(
    multipoint: HeadsetWidgetMultipoint,
    connectionId: String,
    showSourceNames: Boolean,
    comfortable: Boolean,
) {
    val context = LocalContext.current
    val names = multipoint.connectedSources
    val status = when {
        names.isEmpty() && multipoint.enabled == false -> context.getString(R.string.headset_widget_multipoint_off)
        names.isEmpty() -> context.getString(R.string.headset_widget_no_sources)
        showSourceNames -> context.getString(R.string.headset_widget_connected_sources, names.joinToString(", "))
        else -> context.resources.getQuantityString(R.plurals.headset_widget_source_count, names.size, names.size)
    }
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            status,
            modifier = GlanceModifier.defaultWeight(),
            style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
            maxLines = 2,
        )
        Spacer(GlanceModifier.width(4.dp))
        val button = GlanceModifier.padding(horizontal = 10.dp, vertical = 6.dp)
        Button(
            text = context.getString(R.string.headset_widget_manage),
            onClick = actionStartActivity(HeadsetWidgetDestination.Multipoint(connectionId).toIntent(context)),
            modifier = if (comfortable) button.height(48.dp) else button,
            style = TextStyle(fontSize = 12.sp),
            colors = ButtonDefaults.buttonColors(
                GlanceTheme.colors.secondaryContainer,
                GlanceTheme.colors.onSecondaryContainer,
            ),
        )
    }
}
