package dev.ioncher.launcher.motion

import android.graphics.Rect
import kotlin.math.ceil
import kotlin.math.floor

internal fun Rect.motionRect() = MotionRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
internal fun SurfacePose.cropRect() = Rect(floor(cropLeft).toInt(), floor(cropTop).toInt(),
    ceil(cropRight).toInt(), ceil(cropBottom).toInt())
