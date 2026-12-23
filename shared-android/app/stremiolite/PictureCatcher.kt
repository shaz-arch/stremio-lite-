package app.stremiolite

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * A decoder's pictures, shrunk to [w] by [h] by the graphics chip, never seen on screen. The decoder keeps its own
 * format and the full-size picture is never copied, which is what makes previews light enough for an old stick.
 * Made, used and released on one thread.
 */
internal class PictureCatcher(private val w: Int, private val h: Int) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: android.opengl.EGLContext
    private val target: android.opengl.EGLSurface
    private val program: Int
    private val texture: SurfaceTexture
    private val waiter = HandlerThread("preview frames").apply { start() }
    private val came = Semaphore(0)
    val surface: Surface

    init {
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "no graphics" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE), 0, configs, 0, 1, n, 0)
        check(n[0] > 0) { "no graphics set-up" }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        target = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE), 0)
        check(EGL14.eglMakeCurrent(display, target, target, context)) { "no graphics surface" }
        program = GLES20.glCreateProgram()
        for ((kind, code) in listOf(GLES20.GL_VERTEX_SHADER to "attribute vec2 p; attribute vec2 t; uniform mat4 m; varying vec2 c; void main(){ gl_Position=vec4(p,0.0,1.0); c=(m*vec4(t,0.0,1.0)).xy; }",
            GLES20.GL_FRAGMENT_SHADER to "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 c; uniform samplerExternalOES s; void main(){ gl_FragColor=texture2D(s,c); }")) {
            val sh = GLES20.glCreateShader(kind)
            GLES20.glShaderSource(sh, code); GLES20.glCompileShader(sh); GLES20.glAttachShader(program, sh)
        }
        GLES20.glLinkProgram(program)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] == GLES20.GL_TRUE) { "no graphics program" }
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        texture = SurfaceTexture(id[0])
        texture.setOnFrameAvailableListener({ came.release() }, Handler(waiter.looper))
        surface = Surface(texture)
    }

    /** Before a picture is sent: any left over from the last one is let go. */
    fun ready() { while (came.tryAcquire()) runCatching { texture.updateTexImage() } }

    /** The picture just sent to [surface], small; null if none came. */
    fun take(): Bitmap? {
        if (!came.tryAcquire(1_500, TimeUnit.MILLISECONDS)) return null
        texture.updateTexImage()
        val m = FloatArray(16)
        texture.getTransformMatrix(m)
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(program)
        // Drawn upside down, since pixels are read from the bottom up.
        fun corners(vararg f: Float) = ByteBuffer.allocateDirect(f.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(f); position(0) }
        val p = GLES20.glGetAttribLocation(program, "p")
        val t = GLES20.glGetAttribLocation(program, "t")
        GLES20.glEnableVertexAttribArray(p); GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 0, corners(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        GLES20.glEnableVertexAttribArray(t); GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 0, corners(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "m"), 1, false, m, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        val px = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px)
        px.position(0)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(px) }
    }

    fun release() {
        runCatching { surface.release() }; runCatching { texture.release() }
        runCatching {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, target); EGL14.eglDestroyContext(display, context)
        }
        waiter.quitSafely()
    }
}
