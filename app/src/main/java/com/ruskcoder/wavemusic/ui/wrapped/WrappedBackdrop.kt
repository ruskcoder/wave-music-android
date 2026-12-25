package com.ruskcoder.wavemusic.ui.wrapped

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES30
import android.util.Log
import android.view.TextureView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.ruskcoder.wavemusic.R

/** The numbers `wrapped_scenes.glsl` knows its scenes by. */
object Scene {
    const val RINGS = 0
    const val BLOBS = 1
    const val STREAKS = 2
    const val DROPS = 3
    const val HOOPS = 4
    const val RIPPLES = 5
    const val FEATHERS = 6
    const val EMBERS = 7
    const val ARCS = 8
    /** Rings with a planet between them; k dims the planet. */
    const val OPENER = 9
    const val WINDOW = 10
    /** k floods it with light from below. */
    const val FOLDS = 11
    /** k takes the planet from the middle of the page to the bottom. */
    const val PLANET = 12
    /** k goes from violet to lime. */
    const val WARP = 13
    const val LIME_RINGS = 14
    /** k is the hour of the day, plus how far it's turned (0.5 is straight ahead). */
    const val PLACE = 15
    const val BLANK = 16
    const val WHIRL = 17
}

/** What's behind one page; the page changes it as it goes. */
class Look(scene: Int, k: Float = 0f) {
    var scene by mutableIntStateOf(scene)
        private set
    var k by mutableFloatStateOf(k)
    /** When this scene began, on the page's clock: it blooms from dark over its first second. */
    var from by mutableFloatStateOf(0f)
        private set

    fun show(scene: Int, at: Float, k: Float = 0f) {
        if (this.scene == scene) return
        this.scene = scene
        this.k = k
        from = at
    }

    /** Back to how [page] starts, for coming to it again. */
    fun reset(page: WrappedPage) {
        scene = page.scene
        k = page.k
        from = 0f
    }
}

/** One frame: the page at the top of the screen and the one below it, meeting at [split]. */
class BackdropFrame(
    val split: Float = 0f,
    val sceneA: Int = Scene.BLANK, val timeA: Float = 0f, val kA: Float = 0f, val revealA: Float = 0f,
    val sceneB: Int = Scene.BLANK, val timeB: Float = 0f, val kB: Float = 0f, val revealB: Float = 0f,
)

/** Draws the pages' backgrounds on its own thread, below full size: they're all soft shapes. */
class WrappedBackdrop(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    @Volatile var frame = BackdropFrame()
    @Volatile private var running = true
    private var thread: RenderThread? = null

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        running = visibility == VISIBLE
    }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) = begin(st, width, height)

    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
        end()
        begin(st, width, height)
    }

    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
        end()
        return true
    }

    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit

    private fun begin(st: SurfaceTexture, width: Int, height: Int) {
        val w = (width * SCALE).toInt().coerceAtLeast(1)
        val h = (height * SCALE).toInt().coerceAtLeast(1)
        st.setDefaultBufferSize(w, h)
        thread = RenderThread(st, w, h).also { it.start() }
    }

    private fun end() {
        thread?.let {
            it.stop = true
            it.interrupt()
            it.join(500)
        }
        thread = null
    }

    private inner class RenderThread(private val st: SurfaceTexture, private val w: Int, private val h: Int) : Thread("wrapped-backdrop") {
        @Volatile var stop = false

        override fun run() {
            val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) return
            val configs = arrayOfNulls<EGLConfig>(1)
            val attrs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_NONE,
            )
            EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, IntArray(1), 0)
            val config = configs[0] ?: return
            val gl = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            val surface = runCatching { EGL14.eglCreateWindowSurface(display, config, st, intArrayOf(EGL14.EGL_NONE), 0) }.getOrNull()
            try {
                if (surface != null && EGL14.eglMakeCurrent(display, surface, surface, gl)) loop(display, surface)
            } catch (_: InterruptedException) {
                // Asked to stop.
            } catch (e: IllegalStateException) {
                Log.w("WaveWrapped", "The backdrop's surface went away", e)
            } finally {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != null) EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, gl)
            }
        }

        private fun loop(display: android.opengl.EGLDisplay, surface: android.opengl.EGLSurface) {
            val body = resources.openRawResource(R.raw.wrapped_scenes).bufferedReader().use { it.readText() }
            val program = link(VERTEX, HEAD + body + MAIN) ?: return
            GLES30.glUseProgram(program)
            fun at(name: String) = GLES30.glGetUniformLocation(program, name)
            val split = at("uSplit"); val id = at("uId"); val time = at("uT"); val k = at("uK"); val reveal = at("uReveal"); val clock = at("uClock")
            val res = at("uRes")
            val size = IntArray(2)
            val start = System.nanoTime()
            while (!stop) {
                val f = frame
                // The view puts its surface back to full size when it returns to the screen, without
                // saying so: ask for ours again, and fill whatever size this frame really has.
                st.setDefaultBufferSize(w, h)
                EGL14.eglQuerySurface(display, surface, EGL14.EGL_WIDTH, size, 0)
                EGL14.eglQuerySurface(display, surface, EGL14.EGL_HEIGHT, size, 1)
                GLES30.glViewport(0, 0, size[0], size[1])
                GLES30.glUniform2f(res, size[0].toFloat(), size[1].toFloat())
                GLES30.glUniform1f(split, f.split)
                GLES30.glUniform2i(id, f.sceneA, f.sceneB)
                GLES30.glUniform2f(time, f.timeA, f.timeB)
                GLES30.glUniform2f(k, f.kA, f.kB)
                GLES30.glUniform2f(reveal, f.revealA, f.revealB)
                GLES30.glUniform1f(clock, ((System.nanoTime() - start) / 1e9f) % 60f)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
                // Waits for the screen's next refresh.
                if (!EGL14.eglSwapBuffers(display, surface)) return
                while (!running && !stop) sleep(100)
            }
        }

        private fun link(vertex: String, fragment: String): Int? {
            fun compile(type: Int, source: String): Int? {
                val s = GLES30.glCreateShader(type)
                GLES30.glShaderSource(s, source)
                GLES30.glCompileShader(s)
                val ok = IntArray(1)
                GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
                if (ok[0] == 0) Log.e("WaveWrapped", "Shader: ${GLES30.glGetShaderInfoLog(s)}")
                return s.takeIf { ok[0] != 0 }
            }
            val p = GLES30.glCreateProgram()
            GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, vertex) ?: return null)
            GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fragment) ?: return null)
            GLES30.glLinkProgram(p)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) Log.e("WaveWrapped", "Program: ${GLES30.glGetProgramInfoLog(p)}")
            return p.takeIf { ok[0] != 0 }
        }
    }

    private companion object {
        const val SCALE = 0.4f

        // One triangle over the whole screen.
        const val VERTEX = "#version 300 es\nvoid main() { gl_Position = vec4(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0, 0.0, 1.0); }"
        const val HEAD = "#version 300 es\nprecision highp float;\nprecision highp int;\n" +
            "uniform vec2 uRes, uT, uK, uReveal;\nuniform ivec2 uId;\nuniform float uSplit, uClock;\nout vec4 color;\n"
        const val MAIN = """
void main() {
    vec2 uv = vec2(gl_FragCoord.x / uRes.x, 1.0 - gl_FragCoord.y / uRes.y);
    float asp = uRes.y / uRes.x, y = uv.y + uSplit;
    vec3 c = y < 1.0 ? scene(uId.x, vec2(uv.x, y), asp, uT.x, uK.x, uReveal.x)
                     : scene(uId.y, vec2(uv.x, y - 1.0), asp, uT.y, uK.y, uReveal.y);
    color = vec4(c + grain(gl_FragCoord.xy * 1.6, uClock), 1.0);
}
"""
    }
}
