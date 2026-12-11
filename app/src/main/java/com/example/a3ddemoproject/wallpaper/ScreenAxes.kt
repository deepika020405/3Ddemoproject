package com.example.a3ddemoproject.wallpaper

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.Surface

/**
 * Rotates a sensor vector from the device's fixed axes into the axes of what is on
 * screen.
 *
 * Sensor axes are bolted to the chassis, so without this the tilt directions are wrong
 * whenever the surface being drawn isn't in the device's natural orientation.
 *
 * The rotation to pass is the *rendering surface's* — a portrait-locked launcher keeps
 * reporting [Surface.ROTATION_0] while the handset is physically turned, which is
 * correct: the wallpaper is still being drawn upright.
 */
object ScreenAxes {

    /** Current rotation of the default display, as a `Surface.ROTATION_*` constant. */
    fun displayRotation(context: Context): Int {
        val displays = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        return displays?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    }

    /** Component along the screen's horizontal axis, pointing right. */
    fun screenX(deviceX: Float, deviceY: Float, rotation: Int): Float = when (rotation) {
        Surface.ROTATION_90 -> -deviceY
        Surface.ROTATION_180 -> -deviceX
        Surface.ROTATION_270 -> deviceY
        else -> deviceX
    }

    /** Component along the screen's vertical axis, pointing up. */
    fun screenY(deviceX: Float, deviceY: Float, rotation: Int): Float = when (rotation) {
        Surface.ROTATION_90 -> deviceX
        Surface.ROTATION_180 -> -deviceY
        Surface.ROTATION_270 -> -deviceX
        else -> deviceY
    }
}
