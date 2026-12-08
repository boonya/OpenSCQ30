package com.oppzippy.openscq30.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.oppzippy.openscq30.MainActivity

internal sealed interface HeadsetWidgetDestination {
    data object AddHeadphones : HeadsetWidgetDestination
    data object ChooseHeadphones : HeadsetWidgetDestination
    data class Multipoint(val connectionId: String) : HeadsetWidgetDestination

    fun toIntent(context: Context): Intent = Intent(context, MainActivity::class.java).apply {
        when (val destination = this@HeadsetWidgetDestination) {
            AddHeadphones -> action = ACTION_ADD_HEADPHONES

            ChooseHeadphones -> action = ACTION_CHOOSE_HEADPHONES

            is Multipoint -> {
                action = ACTION_MULTIPOINT
                // PendingIntent identity must include the connection, not just an intent extra.
                data = Uri.Builder().scheme("openscq30-widget").authority("multipoint")
                    .appendPath(destination.connectionId).build()
            }
        }
    }

    companion object {
        private const val ACTION_ADD_HEADPHONES = "com.oppzippy.openscq30.widget.ADD_HEADPHONES"
        private const val ACTION_CHOOSE_HEADPHONES = "com.oppzippy.openscq30.widget.CHOOSE_HEADPHONES"
        private const val ACTION_MULTIPOINT = "com.oppzippy.openscq30.widget.MULTIPOINT"

        fun fromIntent(intent: Intent): HeadsetWidgetDestination? = when (intent.action) {
            ACTION_ADD_HEADPHONES -> AddHeadphones
            ACTION_CHOOSE_HEADPHONES -> ChooseHeadphones
            ACTION_MULTIPOINT -> intent.data?.lastPathSegment?.let(::Multipoint)
            else -> null
        }
    }
}
