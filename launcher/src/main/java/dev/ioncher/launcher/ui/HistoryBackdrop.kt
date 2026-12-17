package dev.ioncher.launcher.ui

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.WindowManager
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import dev.ioncher.launcher.HomeActivity
import dev.ioncher.launcher.motion.AnimationPreferences
import dev.ioncher.launcher.motion.RecentsAnimation
import dev.ioncher.launcher.motion.afterOverviewFrame
import kotlin.math.roundToInt

/** An app-owned overview window blurs the desktop without blurring the cards. */
class HistoryBackdrop(private val activity: HomeActivity, private val parent: FrameLayout,
                      private val panel: RecentsPanel) : RecentsAnimation.OverviewBackdrop {
    private var dialog: Dialog? = null
    private var awaitingInput = false
    private var radius = -1
    private var blurStrength = 1f
    private val inputFlags = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
    fun show() {
        val existing = dialog
        if (existing == null) showWindow(true)
        else if (awaitingInput) {
            awaitingInput = false
            existing.window?.clearFlags(inputFlags)
        }
    }
    override fun prepare(): Boolean {
        if (dialog == null) showWindow(false)
        return dialog != null
    }
    private fun showWindow(interactive: Boolean) {
        if (dialog != null || activity.isDestroyed || activity.isFinishing) return
        blurStrength = AnimationPreferences.current.blurOpacity()
        val overlay = Dialog(activity, dev.ioncher.launcher.R.style.Theme_Ioncher_Overview).apply {
            setCancelable(false)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                if (!interactive) addFlags(inputFlags)
                setDecorFitsSystemWindows(false)
                setLayout(MATCH_PARENT, MATCH_PARENT)
                attributes = attributes.apply {
                    gravity = Gravity.FILL
                    fitInsetsTypes = 0
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            }
        }
        parent.removeView(panel)
        try {
            overlay.setContentView(panel, FrameLayout.LayoutParams(-1, -1))
            overlay.show()
            overlay.window?.onBackInvokedDispatcher?.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { panel.closeOverview() }
            dialog = overlay; awaitingInput = !interactive; radius = 0
        } catch (error: RuntimeException) {
            (panel.parent as? android.view.ViewGroup)?.removeView(panel)
            parent.addView(panel, FrameLayout.LayoutParams(-1, -1))
            overlay.dismiss()
            android.util.Log.w("Ioncher", "HOME overview window unavailable", error)
        }
    }
    override fun progress(value: Float) {
        val window = dialog?.window ?: return
        val next = (minOf(96, (26f * activity.resources.displayMetrics.density).roundToInt()) * blurStrength * value).roundToInt()
        if (next == radius) return
        radius = next
        // Submit blur with the overview buffer, not as a separately layered dim surface.
        window.setBackgroundBlurRadius(next)
    }
    fun exitFrame(completed: () -> Unit) {
        // The panel and desktop normally have distinct ViewRoots. Let both submit
        // their final frames, with the existing bounded fallback for detached roots.
        val overlay = dialog?.window?.decorView
        var awaiting = if (overlay == null) 1 else 2
        val submitted: (Boolean) -> Unit = { if (--awaiting == 0) completed() }
        parent.afterOverviewFrame(submitted)
        overlay?.afterOverviewFrame(submitted)
    }
    override fun hide() {
        val previous = dialog ?: return
        dialog = null; awaitingInput = false; radius = -1
        (panel.parent as? android.view.ViewGroup)?.removeView(panel)
        previous.dismiss()
        parent.addView(panel, FrameLayout.LayoutParams(-1, -1))
    }
    fun returningHome() { dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) }
}
