package com.example.rubblelab

import android.app.Activity
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class MainActivity : Activity() {
    private lateinit var renderer: CityRenderer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderer = CityRenderer()
        val gl = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> true
                    MotionEvent.ACTION_MOVE -> {
                        if (event.historySize > 0) {
                            val dx = event.x - event.getHistoricalX(0)
                            val dy = event.y - event.getHistoricalY(0)
                            renderer.look(dx * 0.18f, dy * 0.14f)
                        }
                        true
                    }
                    else -> true
                }
            }
        }

        val root = FrameLayout(this)
        root.addView(gl, FrameLayout.LayoutParams(-1, -1))

        val title = TextView(this).apply {
            text = "RUBBLE LAB  •  SANDBOX"
            textSize = 15f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(18, 12, 18, 12)
            setBackgroundColor(0x990D1722.toInt())
        }
        root.addView(title, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))

        val crosshair = TextView(this).apply {
            text = "+"
            textSize = 28f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(crosshair, FrameLayout.LayoutParams(48, 48, Gravity.CENTER))

        val stats = TextView(this).apply {
            text = "Aim at a block to inspect it"
            textSize = 12f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(12, 8, 12, 8)
            setBackgroundColor(0x990D1722.toInt())
        }
        val statsParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END)
        statsParams.setMargins(0, 12, 12, 0)
        root.addView(stats, statsParams)
        val hudHandler = Handler(Looper.getMainLooper())
        val hudUpdate = object : Runnable {
            override fun run() {
                stats.text = renderer.targetStatus()
                hudHandler.postDelayed(this, 150)
            }
        }
        hudHandler.post(hudUpdate)

        fun control(label: String, x: Int, y: Int, moveX: Float, moveZ: Float) {
            val b = Button(this).apply {
                text = label
                textSize = 11f
                alpha = 0.82f
                setOnTouchListener { _, e ->
                    when (e.action) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> renderer.setMove(moveX, moveZ)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> renderer.setMove(0f, 0f)
                    }
                    true
                }
            }
            val p = FrameLayout.LayoutParams(76, 58, Gravity.BOTTOM or Gravity.START)
            p.leftMargin = x
            p.bottomMargin = y
            root.addView(b, p)
        }
        control("FORWARD", 86, 126, 0f, 1f)
        control("BACK", 86, 8, 0f, -1f)
        control("LEFT", 8, 67, -1f, 0f)
        control("RIGHT", 164, 67, 1f, 0f)

        val pulse = Button(this).apply {
            text = "STRESS PULSE"
            textSize = 12f
            setOnClickListener { renderer.pulse() }
        }
        val pulseParams = FrameLayout.LayoutParams(150, 58, Gravity.BOTTOM or Gravity.END)
        pulseParams.setMargins(0, 0, 18, 84)
        root.addView(pulse, pulseParams)

        val heat = Button(this).apply {
            text = "HEAT FIELD"
            textSize = 12f
            setOnClickListener { renderer.ignite() }
        }
        val heatParams = FrameLayout.LayoutParams(150, 58, Gravity.BOTTOM or Gravity.END)
        heatParams.setMargins(0, 0, 18, 18)
        root.addView(heat, heatParams)

        val hint = TextView(this).apply {
            text = "Drag screen to look around  •  Move with pad  •  Pulse breaks nearby blocks"
            textSize = 11f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(12, 8, 12, 8)
            setBackgroundColor(0x880D1722.toInt())
        }
        val hintParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        hintParams.topMargin = 12
        root.addView(hint, hintParams)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (::renderer.isInitialized) (window.decorView as? View)?.let { }
    }
}

private data class Block(
    var x: Float, var y: Float, var z: Float, val color: FloatArray,
    var stress: Float = 0f, var heat: Float = 0f, var strength: Float = 100f
)
private data class Debris(var x: Float, var y: Float, var z: Float, var vx: Float, var vy: Float, var vz: Float, var life: Float, val color: FloatArray)

private class CityRenderer : GLSurfaceView.Renderer {
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val vp = FloatArray(16)
    private val mvp = FloatArray(16)
    private var program = 0
    private var positionHandle = 0
    private var matrixHandle = 0
    private var colorHandle = 0
    private lateinit var cube: FloatBuffer
    private val blocks = mutableListOf<Block>()
    private val debris = mutableListOf<Debris>()
    private var width = 1
    private var height = 1
    private var px = 0f
    private var py = 1.65f
    private var pz = 8f
    private var yaw = 0f
    private var pitch = 0f
    @Volatile private var moveX = 0f
    @Volatile private var moveZ = 0f
    private var lastTime = System.nanoTime()

    fun setMove(x: Float, z: Float) { moveX = x; moveZ = z }

    fun targetStatus(): String {
        val b = findTarget() ?: return "Aim at a block to inspect it"
        return "Stress: ${b.stress.toInt()}/100  •  Heat: ${b.heat.toInt()}%  •  Strength: ${b.strength.toInt()}%"
    }

    fun look(dx: Float, dy: Float) {
        yaw += dx
        pitch = (pitch - dy).coerceIn(-75f, 75f)
    }

    private fun findTarget(maxDistance: Float = 24f): Block? {
        val fx = sin(Math.toRadians(yaw.toDouble())).toFloat()
        val fz = -cos(Math.toRadians(yaw.toDouble())).toFloat()
        val cp = cos(Math.toRadians(pitch.toDouble())).toFloat()
        val dx = fx * cp
        val dy = sin(Math.toRadians(pitch.toDouble())).toFloat()
        val dz = fz * cp
        var chosen: Block? = null
        var bestAlong = maxDistance
        synchronized(blocks) {
            for (b in blocks) {
                val rx = b.x - px
                val ry = b.y - py
                val rz = b.z - pz
                val along = rx * dx + ry * dy + rz * dz
                if (along in 0.5f..bestAlong) {
                    val ox = rx - dx * along
                    val oy = ry - dy * along
                    val oz = rz - dz * along
                    if (ox * ox + oy * oy + oz * oz < 1.15f) {
                        bestAlong = along
                        chosen = b
                    }
                }
            }
        }
        return chosen
    }

    fun pulse() {
        val target = findTarget() ?: return
        synchronized(blocks) {
            target.stress = (target.stress + 68f).coerceAtMost(140f)
            target.strength = (target.strength - 18f).coerceAtLeast(0f)
            if (target.stress >= 100f || target.strength <= 0f) breakBlock(target)
        }
    }

    fun ignite() {
        val target = findTarget() ?: return
        synchronized(blocks) {
            // Fictional gameplay heat field; values are not real material data.
            for (b in blocks) {
                val dx = b.x - target.x
                val dy = b.y - target.y
                val dz = b.z - target.z
                val distance = sqrt(dx * dx + dy * dy + dz * dz)
                if (distance < 3.2f) {
                    b.heat = max(b.heat, (100f - distance * 22f).coerceAtLeast(25f))
                }
            }
        }
    }

    private fun breakBlock(block: Block) {
        if (!blocks.remove(block)) return
        repeat(7) {
            debris.add(Debris(
                block.x + (Math.random().toFloat() - 0.5f) * 0.7f,
                block.y + (Math.random().toFloat() - 0.5f) * 0.7f,
                block.z + (Math.random().toFloat() - 0.5f) * 0.7f,
                (Math.random().toFloat() - 0.5f) * 5f,
                Math.random().toFloat() * 4f,
                (Math.random().toFloat() - 0.5f) * 5f,
                2.5f, block.color.copyOf()
            ))
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.48f, 0.68f, 0.82f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        val vertices = floatArrayOf(
            // front
            -0.5f,-0.5f,0.5f, 0.5f,-0.5f,0.5f, 0.5f,0.5f,0.5f,
            -0.5f,-0.5f,0.5f, 0.5f,0.5f,0.5f, -0.5f,0.5f,0.5f,
            // back
            0.5f,-0.5f,-0.5f, -0.5f,-0.5f,-0.5f, -0.5f,0.5f,-0.5f,
            0.5f,-0.5f,-0.5f, -0.5f,0.5f,-0.5f, 0.5f,0.5f,-0.5f,
            // left
            -0.5f,-0.5f,-0.5f, -0.5f,-0.5f,0.5f, -0.5f,0.5f,0.5f,
            -0.5f,-0.5f,-0.5f, -0.5f,0.5f,0.5f, -0.5f,0.5f,-0.5f,
            // right
            0.5f,-0.5f,0.5f, 0.5f,-0.5f,-0.5f, 0.5f,0.5f,-0.5f,
            0.5f,-0.5f,0.5f, 0.5f,0.5f,-0.5f, 0.5f,0.5f,0.5f,
            // top
            -0.5f,0.5f,0.5f, 0.5f,0.5f,0.5f, 0.5f,0.5f,-0.5f,
            -0.5f,0.5f,0.5f, 0.5f,0.5f,-0.5f, -0.5f,0.5f,-0.5f,
            // bottom
            -0.5f,-0.5f,-0.5f, 0.5f,-0.5f,-0.5f, 0.5f,-0.5f,0.5f,
            -0.5f,-0.5f,-0.5f, 0.5f,-0.5f,0.5f, -0.5f,-0.5f,0.5f
        )
        cube = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        cube.put(vertices).position(0)
        val vertexShader = """
            attribute vec4 aPosition;
            uniform mat4 uMvp;
            void main() { gl_Position = uMvp * aPosition; }
        """
        val fragmentShader = """
            precision mediump float;
            uniform vec4 uColor;
            void main() { gl_FragColor = uColor; }
        """
        program = GLES20.glCreateProgram().also {
            val vs = compile(GLES20.GL_VERTEX_SHADER, vertexShader)
            val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragmentShader)
            GLES20.glAttachShader(it, vs)
            GLES20.glAttachShader(it, fs)
            GLES20.glLinkProgram(it)
        }
        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        matrixHandle = GLES20.glGetUniformLocation(program, "uMvp")
        colorHandle = GLES20.glGetUniformLocation(program, "uColor")
        buildCity()
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        return shader
    }

    private fun buildCity() {
        synchronized(blocks) {
            blocks.clear()
            val palette = arrayOf(
                floatArrayOf(0.72f,0.75f,0.78f,1f),
                floatArrayOf(0.82f,0.63f,0.43f,1f),
                floatArrayOf(0.55f,0.68f,0.73f,1f),
                floatArrayOf(0.78f,0.78f,0.68f,1f)
            )
            val sites = listOf(
                Pair(-5f,-9f), Pair(0f,-13f), Pair(5f,-9f),
                Pair(-8f,-3f), Pair(8f,-3f), Pair(-6f,5f), Pair(6f,5f)
            )
            for ((index, site) in sites.withIndex()) {
                val floors = 3 + index % 4
                for (floor in 0 until floors) {
                    for (cx in -1..1) for (cz in -1..1) {
                        if (floor == floors - 1 && (cx != 0 || cz != 0)) continue
                        blocks.add(Block(site.first + cx * 0.95f, 0.55f + floor * 1.05f, site.second + cz * 0.95f, palette[index % palette.size]))
                    }
                }
            }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = max(1, w); height = max(1, h)
        GLES20.glViewport(0, 0, width, height)
        Matrix.perspectiveM(projection, 0, 70f, width.toFloat() / height, 0.1f, 100f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = min(0.05f, (now - lastTime) / 1_000_000_000f)
        lastTime = now
        update(dt)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glUseProgram(program)
        val yr = Math.toRadians(yaw.toDouble())
        val pr = Math.toRadians(pitch.toDouble())
        val fx = (sin(yr) * cos(pr)).toFloat()
        val fy = sin(pr).toFloat()
        val fz = (-cos(yr) * cos(pr)).toFloat()
        Matrix.setLookAtM(view, 0, px, py, pz, px + fx, py + fy, pz + fz, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, projection, 0, view, 0)

        drawCube(0f, -0.35f, -2f, 80f, 0.5f, 80f, floatArrayOf(0.34f,0.37f,0.38f,1f))
        synchronized(blocks) {
            blocks.forEach {
                val glow = (it.heat / 100f).coerceIn(0f, 1f)
                val tint = floatArrayOf(
                    (it.color[0] + 0.45f * glow).coerceAtMost(1f),
                    (it.color[1] * (1f - 0.45f * glow)).coerceAtLeast(0.12f),
                    (it.color[2] * (1f - 0.75f * glow)).coerceAtLeast(0.08f),
                    1f
                )
                drawCube(it.x, it.y, it.z, 0.96f, 1f, 0.96f, tint)
            }
            debris.forEach { drawCube(it.x, it.y, it.z, 0.28f, 0.28f, 0.28f, it.color) }
        }
    }

    private fun update(dt: Float) {
        val length = sqrt(moveX * moveX + moveZ * moveZ).coerceAtLeast(1f)
        val forward = moveZ / length
        val side = moveX / length
        val yr = Math.toRadians(yaw.toDouble())
        val speed = 5f * dt
        px += (sin(yr).toFloat() * forward + cos(yr).toFloat() * side) * speed
        pz += (-cos(yr).toFloat() * forward + sin(yr).toFloat() * side) * speed
        synchronized(blocks) {
            val blockIterator = blocks.iterator()
            while (blockIterator.hasNext()) {
                val b = blockIterator.next()
                if (b.heat > 0f) {
                    b.heat = (b.heat - 7f * dt).coerceAtLeast(0f)
                    // Abstract heat gradually weakens the block in this game.
                    b.strength = (b.strength - b.heat * 0.055f * dt).coerceAtLeast(0f)
                    b.stress = (b.stress + b.heat * 0.018f * dt).coerceAtMost(120f)
                }
                if (b.stress >= 100f || b.strength <= 0f) {
                    blockIterator.remove()
                    repeat(7) {
                        debris.add(Debris(
                            b.x + (Math.random().toFloat() - 0.5f) * 0.7f,
                            b.y + (Math.random().toFloat() - 0.5f) * 0.7f,
                            b.z + (Math.random().toFloat() - 0.5f) * 0.7f,
                            (Math.random().toFloat() - 0.5f) * 5f,
                            Math.random().toFloat() * 4f,
                            (Math.random().toFloat() - 0.5f) * 5f,
                            2.5f, b.color.copyOf()
                        ))
                    }
                }
            }
            val iterator = debris.iterator()
            while (iterator.hasNext()) {
                val d = iterator.next()
                d.vy -= 9.8f * dt
                d.x += d.vx * dt; d.y += d.vy * dt; d.z += d.vz * dt
                if (d.y < 0.15f) { d.y = 0.15f; d.vy *= -0.28f; d.vx *= 0.75f; d.vz *= 0.75f }
                d.life -= dt
                if (d.life <= 0f) iterator.remove()
            }
        }
    }

    private fun drawCube(x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float, color: FloatArray) {
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, y, z)
        Matrix.scaleM(model, 0, sx, sy, sz)
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(matrixHandle, 1, false, mvp, 0)
        GLES20.glUniform4fv(colorHandle, 1, color, 0)
        cube.position(0)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 12, cube)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 36)
    }
}
