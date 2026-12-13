package com.example.rubblelab

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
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
import android.widget.EditText
import android.text.InputType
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
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MainActivity : Activity() {
    private lateinit var renderer: CityRenderer
    private lateinit var glView: GLSurfaceView
    private val modelPickerRequest = 4102

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        renderer = CityRenderer()
        glView = GLSurfaceView(this).apply {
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
        root.addView(glView, FrameLayout.LayoutParams(-1, -1))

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

        val joystick = MoveJoystick(this) { x, y -> renderer.setMove(x, y) }
        val joystickParams = FrameLayout.LayoutParams(164, 164, Gravity.BOTTOM or Gravity.START)
        joystickParams.setMargins(18, 0, 0, 18)
        root.addView(joystick, joystickParams)

        val fire = Button(this).apply {
            text = "SHOOT"
            textSize = 19f
            alpha = 0.96f
            setOnClickListener { renderer.pulse() }
        }
        val fireParams = FrameLayout.LayoutParams(184, 84, Gravity.BOTTOM or Gravity.END)
        fireParams.setMargins(0, 0, 178, 22)
        root.addView(fire, fireParams)

        val heat = Button(this).apply {
            text = "HEAT FIELD"
            textSize = 12f
            setOnClickListener { renderer.ignite() }
        }
        val heatParams = FrameLayout.LayoutParams(142, 54, Gravity.BOTTOM or Gravity.END)
        heatParams.setMargins(0, 0, 18, 24)
        root.addView(heat, heatParams)

        val realBuildings = Button(this).apply {
            text = "LOAD REAL BUILDINGS"
            textSize = 10f
            setOnClickListener { showPlaceDialog() }
        }
        val realParams = FrameLayout.LayoutParams(164, 48, Gravity.TOP or Gravity.START)
        realParams.setMargins(12, 62, 0, 0)
        root.addView(realBuildings, realParams)

        val loadModel = Button(this).apply {
            text = "LOAD 3D MODEL"
            textSize = 11f
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "model/gltf-binary"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("model/gltf-binary", "application/octet-stream"))
                }
                startActivityForResult(intent, modelPickerRequest)
            }
        }
        val loadParams = FrameLayout.LayoutParams(150, 48, Gravity.TOP or Gravity.END)
        loadParams.setMargins(0, 62, 12, 0)
        root.addView(loadModel, loadParams)

        val hint = TextView(this).apply {
            text = "Drag screen to look  •  Drag joystick to move  •  FIRE uses a fictional pulse"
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

    private fun showPlaceDialog() {
        val input = EditText(this).apply {
            hint = "Example: downtown Austin"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Load real-world building shapes")
            .setMessage("Enter a city, neighborhood, or place. Footprints come from OpenStreetMap and are simplified into game blocks.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Load") { _, _ ->
                val place = input.text.toString().trim()
                if (place.isNotEmpty()) loadOpenStreetMapBuildings(place)
            }
            .show()
    }

    private fun loadOpenStreetMapBuildings(place: String) {
        android.widget.Toast.makeText(this, "Finding buildings…", android.widget.Toast.LENGTH_SHORT).show()
        Thread {
            try {
                fun request(urlText: String, postBody: String? = null): String {
                    val connection = URL(urlText).openConnection() as HttpURLConnection
                    connection.connectTimeout = 15000
                    connection.readTimeout = 25000
                    connection.setRequestProperty("User-Agent", "RubbleLab/0.1 Android demo")
                    if (postBody != null) {
                        connection.requestMethod = "POST"
                        connection.doOutput = true
                        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                        connection.outputStream.use { it.write(postBody.toByteArray(Charsets.UTF_8)) }
                    }
                    return try { connection.inputStream.bufferedReader().use { it.readText() } }
                    finally { connection.disconnect() }
                }
                val encoded = URLEncoder.encode(place, "UTF-8")
                val geo = org.json.JSONArray(request("https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=1"))
                if (geo.length() == 0) throw IllegalArgumentException("Place not found.")
                val first = geo.getJSONObject(0)
                val lat = first.getDouble("lat")
                val lon = first.getDouble("lon")
                val query = "[out:json][timeout:25];(way[building](around:450,$lat,$lon););out tags bb;"
                val body = "data=" + URLEncoder.encode(query, "UTF-8")
                val osm = org.json.JSONObject(request("https://overpass-api.de/api/interpreter", body))
                val elements = osm.optJSONArray("elements") ?: org.json.JSONArray()
                val found = ArrayList<RealBuilding>()
                val metersLon = 111320.0 * kotlin.math.cos(Math.toRadians(lat))
                for (i in 0 until elements.length()) {
                    val item = elements.getJSONObject(i)
                    val bounds = item.optJSONObject("bounds") ?: continue
                    val minLat = bounds.optDouble("minlat", lat)
                    val maxLat = bounds.optDouble("maxlat", lat)
                    val minLon = bounds.optDouble("minlon", lon)
                    val maxLon = bounds.optDouble("maxlon", lon)
                    val x = (((minLon + maxLon) * 0.5 - lon) * metersLon).toFloat() * 0.18f
                    val z = -(((minLat + maxLat) * 0.5 - lat) * 111320.0).toFloat() * 0.18f
                    val w = ((maxLon - minLon) * metersLon).toFloat() * 0.18f
                    val d = ((maxLat - minLat) * 111320.0).toFloat() * 0.18f
                    val tags = item.optJSONObject("tags") ?: org.json.JSONObject()
                    val levels = tags.optString("building:levels", "").toFloatOrNull()
                    val heightText = tags.optString("height", "").replace(Regex("[^0-9.]"), "")
                    val heightMeters = heightText.toFloatOrNull()
                    val floors = ((heightMeters?.div(3.2f)) ?: levels ?: 3f).coerceIn(1f, 24f)
                    if (w > 0.25f && d > 0.25f) found.add(RealBuilding(x, z, w.coerceAtMost(18f), d.coerceAtMost(18f), (floors * 0.58f).coerceIn(0.7f, 14f)))
                    if (found.size >= 100) break
                }
                runOnUiThread {
                    if (found.isEmpty()) {
                        android.widget.Toast.makeText(this, "No mapped building footprints found nearby.", android.widget.Toast.LENGTH_LONG).show()
                    } else {
                        renderer.setRealBuildings(found)
                        android.widget.Toast.makeText(this, "Loaded ${found.size} OpenStreetMap buildings.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    android.widget.Toast.makeText(this, "Could not load buildings: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        if (::glView.isInitialized) glView.onResume()
    }

    override fun onPause() {
        if (::glView.isInitialized) glView.onPause()
        super.onPause()
    }

    @Deprecated("Deprecated in Android, retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == modelPickerRequest && resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            Thread {
                try {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalArgumentException("Could not read that file.")
                    val meshes = GlbLoader.load(bytes)
                    runOnUiThread {
                        renderer.setImportedModel(meshes)
                        android.widget.Toast.makeText(this, "Analyzed ${meshes.size} separate building parts", android.widget.Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        android.widget.Toast.makeText(this, "Could not load GLB: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
    }
}

private class MoveJoystick(context: android.content.Context, val onMove: (Float, Float) -> Unit) : View(context) {
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x77445566 }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE4EDF5.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF43A5E8.toInt() }
    private var dx = 0f
    private var dy = 0f
    private var active = false

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) * 0.43f
        canvas.drawCircle(cx, cy, radius, basePaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawCircle(cx + dx * radius, cy + dy * radius, radius * 0.34f, knobPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val radius = minOf(width, height) * 0.43f
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                active = true
                var x = (event.x - width / 2f) / radius
                var y = (event.y - height / 2f) / radius
                val length = kotlin.math.sqrt(x * x + y * y)
                if (length > 1f) { x /= length; y /= length }
                dx = x
                dy = y
                onMove(dx, -dy)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                active = false
                dx = 0f
                dy = 0f
                onMove(0f, 0f)
                invalidate()
                return true
            }
        }
        return true
    }
}

private data class ImportedPart(val name: String, val vertices: FloatArray, val color: FloatArray, val width: Float, val height: Float, val depth: Float)
private data class RealBuilding(val x: Float, val z: Float, val width: Float, val depth: Float, val height: Float)

private data class Block(
    var x: Float, var y: Float, var z: Float, val color: FloatArray,
    var stress: Float = 0f, var heat: Float = 0f, var strength: Float = 100f,
    val mass: Float = 1f, var tension: Float = 0f, var fallVelocity: Float = 0f, var velocityX: Float = 0f, var velocityZ: Float = 0f, var hasSupport: Boolean = false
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
    @Volatile private var importedParts: List<ImportedPart> = emptyList()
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
    private var structuralTimer = 0f

    fun setMove(x: Float, z: Float) { moveX = x; moveZ = z }

    fun setImportedModel(meshes: List<GlbPart>) {
        if (meshes.isEmpty()) return
        val all = meshes.flatMap { it.vertices.asIterable() }
        val minX = all.filterIndexed { i, _ -> i % 3 == 0 }.minOrNull() ?: 0f
        val maxX = all.filterIndexed { i, _ -> i % 3 == 0 }.maxOrNull() ?: 1f
        val minY = all.filterIndexed { i, _ -> i % 3 == 1 }.minOrNull() ?: 0f
        val maxY = all.filterIndexed { i, _ -> i % 3 == 1 }.maxOrNull() ?: 1f
        val minZ = all.filterIndexed { i, _ -> i % 3 == 2 }.minOrNull() ?: 0f
        val maxZ = all.filterIndexed { i, _ -> i % 3 == 2 }.maxOrNull() ?: 1f
        val scale = 7f / maxOf(maxX - minX, maxY - minY, maxZ - minZ, 0.001f)
        val cell = 0.72f
        val shades = arrayOf(floatArrayOf(0.68f,0.73f,0.79f,1f), floatArrayOf(0.53f,0.61f,0.70f,1f), floatArrayOf(0.78f,0.81f,0.85f,1f))
        synchronized(blocks) {
            blocks.clear()
            importedParts = emptyList()
            var count = 0
            for ((index, part) in meshes.withIndex()) {
                var x0 = Float.POSITIVE_INFINITY; var y0 = Float.POSITIVE_INFINITY; var z0 = Float.POSITIVE_INFINITY
                var x1 = Float.NEGATIVE_INFINITY; var y1 = Float.NEGATIVE_INFINITY; var z1 = Float.NEGATIVE_INFINITY
                var i = 0
                while (i + 2 < part.vertices.size) {
                    val x = (part.vertices[i] - (minX + maxX) * 0.5f) * scale
                    val y = (part.vertices[i + 1] - (minY + maxY) * 0.5f) * scale
                    val z = (part.vertices[i + 2] - (minZ + maxZ) * 0.5f) * scale
                    x0 = min(x0, x); x1 = max(x1, x)
                    y0 = min(y0, y); y1 = max(y1, y)
                    z0 = min(z0, z); z1 = max(z1, z)
                    i += 3
                }
                if (!x0.isFinite() || !y0.isFinite() || !z0.isFinite()) continue
                val color = shades[index % shades.size]
                var y = y0
                while (y <= y1 && count < 900) {
                    var x = x0
                    while (x <= x1 && count < 900) {
                        var z = z0
                        while (z <= z1 && count < 900) {
                            blocks.add(Block(x + cell * 0.5f, y + cell * 0.5f, z + cell * 0.5f - 7f, color))
                            count++
                            z += cell
                        }
                        x += cell
                    }
                    y += cell
                }
            }
        }
    }

    fun setRealBuildings(buildings: List<RealBuilding>) {
        val palette = arrayOf(floatArrayOf(0.72f,0.75f,0.78f,1f), floatArrayOf(0.82f,0.63f,0.43f,1f), floatArrayOf(0.55f,0.68f,0.73f,1f), floatArrayOf(0.78f,0.78f,0.68f,1f))
        synchronized(blocks) {
            blocks.clear()
            debris.clear()
            val cell = 0.72f
            var made = 0
            for ((index, building) in buildings.withIndex()) {
                val nx = (building.width / cell).toInt().coerceIn(1, 18)
                val nz = (building.depth / cell).toInt().coerceIn(1, 18)
                val ny = (building.height / cell).toInt().coerceIn(1, 20)
                val color = palette[index % palette.size]
                for (iy in 0 until ny) for (ix in 0 until nx) for (iz in 0 until nz) {
                    if (made >= 1800) break
                    val x = building.x + (ix - (nx - 1) * 0.5f) * cell
                    val z = building.z + (iz - (nz - 1) * 0.5f) * cell
                    blocks.add(Block(x, 0.35f + iy * cell, z, color))
                    made++
                }
            }
        }
    }

    fun targetStatus(): String {
        val b = findTarget() ?: return "Aim at a block to inspect it"
        return "Mass: ${"%.1f".format(b.mass)}  •  Tension: ${b.tension.toInt()}  •  Stress: ${b.stress.toInt()}  •  Strength: ${b.strength.toInt()}%"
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

        drawCube(0f, -0.35f, -2f, 80f, 0.5f, 80f, floatArrayOf(0.29f,0.31f,0.32f,1f))
        synchronized(blocks) {
            // Cheap real-time contact shadows: each shadow follows its block and
            // stretches slightly with height to suggest a consistent light direction.
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            GLES20.glDepthMask(false)
            blocks.forEach {
                val shadowSize = (0.72f + it.y * 0.055f).coerceIn(0.72f, 1.65f)
                val shadowX = it.x + it.y * 0.16f
                val shadowZ = it.z + it.y * 0.10f
                drawCube(shadowX, -0.085f, shadowZ, shadowSize, 0.012f, shadowSize * 0.78f, floatArrayOf(0.025f,0.028f,0.03f,0.30f))
            }
            GLES20.glDepthMask(true)
            GLES20.glDisable(GLES20.GL_BLEND)
            blocks.forEach {
                val glow = (it.heat / 100f).coerceIn(0f, 1f)
                val loadGlow = ((it.tension - 1f) / 9f).coerceIn(0f, 1f)
                val tint = floatArrayOf(
                    (it.color[0] + 0.55f * glow + 0.42f * loadGlow).coerceAtMost(1f),
                    (it.color[1] * (1f - 0.45f * glow) * (1f - 0.58f * loadGlow)).coerceAtLeast(0.08f),
                    (it.color[2] * (1f - 0.75f * glow) * (1f - 0.7f * loadGlow)).coerceAtLeast(0.06f),
                    1f
                )
                drawCube(it.x, it.y, it.z, 0.96f, 1f, 0.96f, tint)
            }
            debris.forEach { drawCube(it.x, it.y, it.z, 0.28f, 0.28f, 0.28f, it.color) }
        }
        importedParts.forEach { drawImportedMesh(it.vertices, it.color) }
    }

    private fun drawImportedMesh(vertices: FloatArray, color: FloatArray) {
        val buffer = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(vertices).position(0)
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, 0f, 0.05f, -7f)
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(matrixHandle, 1, false, mvp, 0)
        GLES20.glUniform4fv(colorHandle, 1, color, 0)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 12, buffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertices.size / 3)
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
            structuralTimer += dt
            if (structuralTimer >= 0.18f) { recalculateTension(); structuralTimer = 0f }
            val blockIterator = blocks.iterator()
            while (blockIterator.hasNext()) {
                val b = blockIterator.next()
                if (b.heat > 0f) {
                    b.heat = (b.heat - 7f * dt).coerceAtLeast(0f)
                    b.strength = (b.strength - b.heat * 0.055f * dt).coerceAtLeast(0f)
                    b.stress = (b.stress + b.heat * 0.018f * dt).coerceAtMost(120f)
                }
                if (b.tension > 8.5f) b.stress = (b.stress + (b.tension - 8.5f) * 2.8f * dt).coerceAtMost(120f)
                if (b.stress >= 100f || b.strength <= 0f) { blockIterator.remove(); spawnDebris(b) }
            }
            // Integrate block motion with gravity, air damping, and ground contact.
            for (b in blocks) {
                if (!b.hasSupport) {
                    b.fallVelocity = (b.fallVelocity - 9.8f * dt).coerceAtLeast(-18f)
                    b.y += b.fallVelocity * dt
                    b.x += b.velocityX * dt
                    b.z += b.velocityZ * dt
                    b.velocityX *= kotlin.math.exp(-1.8f * dt)
                    b.velocityZ *= kotlin.math.exp(-1.8f * dt)
                    if (b.y < 0.5f) {
                        b.y = 0.5f
                        if (b.fallVelocity < -1.0f) {
                            b.fallVelocity *= -0.12f
                            b.velocityX *= 0.72f
                            b.velocityZ *= 0.72f
                        } else b.fallVelocity = 0f
                    }
                } else {
                    b.fallVelocity = 0f
                    b.velocityX *= kotlin.math.exp(-5f * dt)
                    b.velocityZ *= kotlin.math.exp(-5f * dt)
                }
            }
            resolveBlockCollisions()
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

    // Spatial buckets keep block collision checks efficient on large scenes.
    private fun resolveBlockCollisions() {
        if (blocks.size < 2) return
        val buckets = HashMap<Long, MutableList<Int>>()
        fun key(x: Int, z: Int): Long = (x.toLong() shl 32) xor (z.toLong() and 0xffffffffL)
        for (i in blocks.indices) {
            val b = blocks[i]
            val gx = kotlin.math.floor(b.x).toInt()
            val gz = kotlin.math.floor(b.z).toInt()
            buckets.getOrPut(key(gx, gz)) { ArrayList() }.add(i)
        }
        for (i in blocks.indices) {
            val a = blocks[i]
            val gx = kotlin.math.floor(a.x).toInt()
            val gz = kotlin.math.floor(a.z).toInt()
            for (ox in -1..1) for (oz in -1..1) {
                val nearby = buckets[key(gx + ox, gz + oz)] ?: continue
                for (j in nearby) {
                    if (j <= i) continue
                    val b = blocks[j]
                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    val dz = b.z - a.z
                    val overlapX = 0.96f - kotlin.math.abs(dx)
                    val overlapY = 1.0f - kotlin.math.abs(dy)
                    val overlapZ = 0.96f - kotlin.math.abs(dz)
                    if (overlapX <= 0f || overlapY <= 0f || overlapZ <= 0f) continue

                    // Resolve along the shallowest overlap axis, like two solid boxes.
                    val invA = if (a.y <= 0.55f) 0f else if (a.hasSupport && a.fallVelocity == 0f) 0.12f else 1f
                    val invB = if (b.y <= 0.55f) 0f else if (b.hasSupport && b.fallVelocity == 0f) 0.12f else 1f
                    val invSum = invA + invB
                    if (invSum <= 0f) continue
                    if (overlapY <= overlapX && overlapY <= overlapZ) {
                        val sign = if (dy >= 0f) 1f else -1f
                        val correction = overlapY + 0.001f
                        a.y -= sign * correction * (invA / invSum)
                        b.y += sign * correction * (invB / invSum)
                        val relative = (b.fallVelocity - a.fallVelocity) * sign
                        if (relative < 0f) {
                            val impulse = -(1.12f * relative) / invSum
                            a.fallVelocity -= sign * impulse * invA
                            b.fallVelocity += sign * impulse * invB
                        }
                        if (kotlin.math.abs(a.fallVelocity) < 0.35f) a.fallVelocity = 0f
                        if (kotlin.math.abs(b.fallVelocity) < 0.35f) b.fallVelocity = 0f
                    } else if (overlapX <= overlapZ) {
                        val sign = if (dx >= 0f) 1f else -1f
                        val correction = overlapX + 0.001f
                        a.x -= sign * correction * (invA / invSum)
                        b.x += sign * correction * (invB / invSum)
                        val relative = (b.velocityX - a.velocityX) * sign
                        if (relative < 0f) {
                            val impulse = -(1.08f * relative) / invSum
                            a.velocityX -= sign * impulse * invA
                            b.velocityX += sign * impulse * invB
                        }
                        a.velocityZ *= 0.94f
                        b.velocityZ *= 0.94f
                    } else {
                        val sign = if (dz >= 0f) 1f else -1f
                        val correction = overlapZ + 0.001f
                        a.z -= sign * correction * (invA / invSum)
                        b.z += sign * correction * (invB / invSum)
                        val relative = (b.velocityZ - a.velocityZ) * sign
                        if (relative < 0f) {
                            val impulse = -(1.08f * relative) / invSum
                            a.velocityZ -= sign * impulse * invA
                            b.velocityZ += sign * impulse * invB
                        }
                        a.velocityX *= 0.94f
                        b.velocityX *= 0.94f
                    }
                }
            }
        }
    }

    private fun recalculateTension() {
        val ascending = blocks.sortedBy { it.y }
        for (block in ascending) {
            block.hasSupport = block.y <= 0.58f || ascending.any { lower ->
                lower !== block && lower.y < block.y && block.y - lower.y in 0.55f..1.3f &&
                    kotlin.math.abs(lower.x - block.x) < 0.88f &&
                    kotlin.math.abs(lower.z - block.z) < 0.88f && lower.hasSupport
            }
            block.tension = block.mass
        }
        val loads = java.util.IdentityHashMap<Block, Float>()
        for (upper in ascending.asReversed()) {
            val carried = (loads[upper] ?: 0f) + upper.mass
            upper.tension = carried
            val supports = ascending.filter { lower ->
                lower !== upper && lower.y < upper.y && upper.y - lower.y in 0.55f..1.3f &&
                    kotlin.math.abs(lower.x - upper.x) < 0.88f &&
                    kotlin.math.abs(lower.z - upper.z) < 0.88f && lower.hasSupport
            }
            if (supports.isNotEmpty()) {
                val share = carried / supports.size
                for (support in supports) loads[support] = (loads[support] ?: 0f) + share
            }
        }
    }

    private fun spawnDebris(b: Block) {
        repeat(7) {
            debris.add(Debris(b.x + (Math.random().toFloat() - 0.5f) * 0.7f,
                b.y + (Math.random().toFloat() - 0.5f) * 0.7f,
                b.z + (Math.random().toFloat() - 0.5f) * 0.7f,
                (Math.random().toFloat() - 0.5f) * 5f, Math.random().toFloat() * 4f,
                (Math.random().toFloat() - 0.5f) * 5f, 2.5f, b.color.copyOf()))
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
