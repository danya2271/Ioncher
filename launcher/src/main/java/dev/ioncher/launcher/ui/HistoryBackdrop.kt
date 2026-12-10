package dev.ioncher.launcher.ui

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import dev.ioncher.launcher.HomeActivity
import dev.ioncher.launcher.motion.AnimationPreferences

/** HOME history alone uses an app-owned window so blur covers desktop and wallpaper. */
class HistoryBackdrop(private val activity: HomeActivity, private val parent: FrameLayout,
                      private val panel: RecentsPanel) {
    private var dialog: Dialog? = null
    private var radius = -1
    private var blurStrength = 1f
    fun show() {
        if (dialog != null || activity.isDestroyed || activity.isFinishing) return
        blurStrength = AnimationPreferences.current.blurOpacity()
        val overlay = Dialog(activity, dev.ioncher.launcher.R.style.Theme_Ioncher_Overview).apply {
            setCancelable(false)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDecorFitsSystemWindows(false)
                attributes = attributes.apply {
                    gravity = Gravity.FILL; windowAnimations = 0
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    setBlurBehindRadius(0)
                }
            }
        }
        parent.removeView(panel)
        try {
            overlay.setContentView(panel, FrameLayout.LayoutParams(-1, -1))
            overlay.show()
            overlay.window?.setLayout(-1, -1)
            overlay.window?.onBackInvokedDispatcher?.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { panel.closeOverview() }
            dialog = overlay; radius = 0
        } catch (error: RuntimeException) {
            (panel.parent as? android.view.ViewGroup)?.removeView(panel)
            parent.addView(panel, FrameLayout.LayoutParams(-1, -1))
            overlay.dismiss()
            android.util.Log.w("Ioncher", "HOME overview window unavailable", error)
        }
    }
    fun progress(value: Float) {
        val window = dialog?.window ?: return
        val next = (minOf(96f, 26f * activity.resources.displayMetrics.density) * blurStrength *
            dev.ioncher.launcher.motion.MotionTiming.reveal(value, 0f, 1f)).toInt()
        if (next == radius) return
        radius = next
        window.attributes = window.attributes.apply { setBlurBehindRadius(next) }
    }
    fun hide() {
        val previous = dialog ?: return
        dialog = null; radius = -1
        (panel.parent as? android.view.ViewGroup)?.removeView(panel)
        previous.dismiss()
        parent.addView(panel, FrameLayout.LayoutParams(-1, -1))
    }
    fun returningHome() { dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) }
}
