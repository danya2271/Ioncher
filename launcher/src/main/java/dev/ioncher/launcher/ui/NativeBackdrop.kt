package dev.ioncher.launcher.ui

import android.content.Context
import android.opengl.GLSurfaceView
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class NativeBackdrop(context: Context) : GLSurfaceView(context), GLSurfaceView.Renderer {
    companion object { init { System.loadLibrary("ioncher") } }
    private var program = 0
    private var widthPx = 1
    private var heightPx = 1
    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) { program = createProgram() }
    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        widthPx = width
        heightPx = height
    }
    override fun onDrawFrame(gl: GL10?) { draw(program, widthPx, heightPx) }
    private external fun createProgram(): Int
    private external fun draw(program: Int, width: Int, height: Int)
}
