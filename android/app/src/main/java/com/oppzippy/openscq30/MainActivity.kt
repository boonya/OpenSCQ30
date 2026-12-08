package com.oppzippy.openscq30

import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.os.BundleCompat
import androidx.lifecycle.lifecycleScope
import com.oppzippy.openscq30.features.preferences.Preferences
import com.oppzippy.openscq30.lib.bindings.OpenScq30Session
import com.oppzippy.openscq30.ui.OpenSCQ30Root
import com.oppzippy.openscq30.ui.theme.ThemeType
import com.oppzippy.openscq30.widget.HeadsetWidgetController
import com.oppzippy.openscq30.widget.HeadsetWidgetDestination
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    companion object {
        private const val PENDING_WIDGET_DESTINATION = "pendingWidgetDestination"

        // HACK: On android versions <33, CompanionDeviceManager.Callback lacks onAssociationCreated, so we rely on
        // onActivityResult. The problem is, I'm not sure the proper way of passing data to the activity from
        // onDeviceFound, so we set this global callback as a workaround.
        var onPaired: (() -> Unit)? = null
    }

    @Inject
    lateinit var session: OpenScq30Session

    @Inject
    lateinit var preferences: Preferences

    @Inject
    internal lateinit var headsetWidgetController: HeadsetWidgetController

    private val widgetDestination = MutableStateFlow<HeadsetWidgetDestination?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetDestination.value = if (savedInstanceState == null) {
            HeadsetWidgetDestination.fromIntent(intent)
        } else {
            BundleCompat.getParcelable(savedInstanceState, PENDING_WIDGET_DESTINATION, Intent::class.java)
                ?.let { HeadsetWidgetDestination.fromIntent(it) }
        }
        enableEdgeToEdge()

        lifecycleScope.launch {
            // Update status bar color when we change the theme via in app settings
            preferences.themeFlow.collectLatest { theme ->
                val detectDarkMode = { resources: Resources ->
                    when (theme) {
                        null -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                            Configuration.UI_MODE_NIGHT_YES

                        ThemeType.Light -> false

                        ThemeType.Dark -> true
                    }
                }
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT,
                        detectDarkMode,
                    ),
                    navigationBarStyle = SystemBarStyle.auto(
                        // from the default value for enableEdgeToEdge
                        Color.argb(0xe6, 0xFF, 0xFF, 0xFF),
                        Color.argb(0x80, 0x1b, 0x1b, 0x1b),
                        detectDarkMode,
                    ),
                )
            }
        }
        setContent {
            OpenSCQ30Root(
                widgetDestinations = widgetDestination,
                isCurrentConnection = headsetWidgetController::isCurrentConnection,
                onWidgetDestinationHandled = { widgetDestination.compareAndSet(it, null) },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        widgetDestination.value = HeadsetWidgetDestination.fromIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        widgetDestination.value?.let { outState.putParcelable(PENDING_WIDGET_DESTINATION, it.toIntent(this)) }
    }

    @Deprecated(
        "Deprecated in Java",
        ReplaceWith(
            "super.onActivityResult(requestCode, resultCode, data)",
            "androidx.activity.ComponentActivity",
        ),
    )
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        // only used when CompanionDeviceManager.Callback::onAssociationCreated isn't supported
        if (requestCode == 0 && resultCode == RESULT_OK && data != null &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ) {
            lifecycleScope.launch {
                onPaired?.let { it() }
            }
        }
    }
}
