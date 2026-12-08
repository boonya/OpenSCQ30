package com.oppzippy.openscq30.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.PathParser

// Draw vector geometry into masks so Glance can tint the outline and fill independently,
// including when the launcher changes its day/night theme without recomposing the widget.
private const val BUD = "M25,2 C17.6,2 14,5.4 14,10.6 C14,14.1 16.1,15.9 19.7,17 " +
    "L19.6,32.3 C19.6,34.8 21,36.3 23.4,36.3 C25.7,36.3 27.3,34.7 27.3,32.3 V17.3 " +
    "C31.5,16.7 34.7,13.6 34.7,9.5 C34.7,4.7 31,2 25,2 Z"
private const val CASE = "M14,4 H36 Q46,4 46,14 V25 Q46,35 36,35 H14 Q4,35 4,25 V14 Q4,4 14,4 Z"
private const val HEADPHONES = "M10,19 V16 A15,15 0,0 1,40 16 V19 H37 V16 A12,12 0,0 0,13 16 V19 Z " +
    "M10,18 H13 Q17,18 17,22 V33 Q17,37 13,37 H10 Q6,37 6,33 V22 Q6,18 10,18 Z " +
    "M37,18 H40 Q44,18 44,22 V33 Q44,37 40,37 H37 Q33,37 33,33 V22 Q33,18 37,18 Z"

internal fun headsetBatteryGlyph(kind: HeadsetWidgetBatteryKind, level: HeadsetWidgetBatteryLevel? = null): Bitmap {
    val path = PathParser.createPathFromPathData(
        when (kind) {
            HeadsetWidgetBatteryKind.Left, HeadsetWidgetBatteryKind.Right -> BUD
            HeadsetWidgetBatteryKind.Case -> CASE
            HeadsetWidgetBatteryKind.Combined -> HEADPHONES
        },
    )
    val bitmap = Bitmap.createBitmap(150, 114, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap).apply {
        scale(3f, 3f)
        if (kind == HeadsetWidgetBatteryKind.Right) {
            translate(50f, 0f)
            scale(-1f, 1f)
        }
    }
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.65f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    if (level != null) {
        val bounds = RectF()
        path.computeBounds(bounds, true)
        val fillTop = bounds.bottom - bounds.height() * level.level / level.steps
        canvas.clipRect(bounds.left, fillTop, bounds.right, bounds.bottom)
        canvas.drawPath(path, paint)
    } else {
        paint.style = Paint.Style.STROKE
        canvas.drawPath(path, paint)
        when (kind) {
            HeadsetWidgetBatteryKind.Left, HeadsetWidgetBatteryKind.Right ->
                canvas.drawLine(30f, 6f, 30f, 10.5f, paint)

            HeadsetWidgetBatteryKind.Case -> {
                canvas.drawLine(4f, 14f, 46f, 14f, paint)
                canvas.drawLine(23f, 24f, 27f, 24f, paint)
            }

            HeadsetWidgetBatteryKind.Combined -> Unit
        }
    }
    return bitmap
}
