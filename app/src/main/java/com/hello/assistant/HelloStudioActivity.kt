package com.hello.assistant

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.zip.ZipInputStream
import java.util.concurrent.Executors
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

class HelloStudioActivity : Activity() {
    private lateinit var office: GLSurfaceView
    private lateinit var status: TextView
    private val officeRenderer = HelloOfficeRenderer()
    private val inspector = Executors.newSingleThreadExecutor()
    private val departments = listOf(
        "Hello Coordinator" to "কাজের পরিকল্পনা ও সমন্বয়",
        "Design Department" to "UI, গ্রাফিক্স ও অভিজ্ঞতা",
        "Development Lab" to "কোড ও অ্যাপ উন্নয়ন",
        "Creator Studio" to "কনটেন্ট ও মিডিয়া",
        "Research Room" to "তথ্য যাচাই ও বিশ্লেষণ",
        "QA Laboratory" to "পরীক্ষা ও মান যাচাই"
    )
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(5, 3, 13)
        window.navigationBarColor = Color.rgb(5, 3, 13)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(5, 3, 13))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = "HELLO • CREATOR STUDIO"
            textSize = 19f; setTextColor(Color.WHITE); setTypeface(null, 1)
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(Button(this).apply { text = "ফিরে যান"; setOnClickListener { finish() } })
        root.addView(header)
        root.addView(TextView(this).apply {
            text = "LIVE OFFICE 3D  ·  বিভাগগুলো ভার্চুয়াল ভূমিকা; স্বয়ংক্রিয় কর্মী নয়"
            textSize = 11f; setTextColor(0xFFB7A7E8.toInt()); setPadding(0, dp(8), 0, dp(8))
        })
        office = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2)
            setRenderer(officeRenderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            var previousX = 0f
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { previousX = event.x; true }
                    MotionEvent.ACTION_MOVE -> {
                        officeRenderer.rotateBy((event.x - previousX) * 0.55f)
                        previousX = event.x
                        requestRender()
                        true
                    }
                    else -> true
                }
            }
        }
        root.addView(office, LinearLayout.LayoutParams(-1, dp(250)))
        val scrollContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scrollContent.addView(TextView(this).apply {
            text = "AI WORKSPACE"
            textSize = 14f; setTextColor(0xFF55D7FF.toInt()); setTypeface(null, 1)
            setPadding(0, dp(12), 0, dp(8))
        })
        departments.forEachIndexed { index, item ->
            val b = Button(this).apply {
                text = "✦  ${item.first}\n      ${item.second}"
                isAllCaps = false; textSize = 13f
                setOnClickListener {
                    status.text = "${item.first}: এই বিভাগটি একটি কাজের ভূমিকা হিসেবে দেখানো হয়েছে। বাস্তব কাজ শুরু হলে এখানে অগ্রগতি দেখাবে।"
                }
            }
            scrollContent.addView(b, LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(5) })
        }
        scrollContent.addView(TextView(this).apply {
            text = "CREATOR PROJECT IMPORT"
            textSize = 14f; setTextColor(0xFFB46CFF.toInt()); setTypeface(null, 1)
            setPadding(0, dp(14), 0, dp(6))
        })
        scrollContent.addView(Button(this).apply {
            text = "ZIP / Project ফাইল নির্বাচন করুন"; isAllCaps = false
            setOnClickListener { chooseProject() }
        })
        status = TextView(this).apply {
            text = "Hello Studio প্রস্তুত। 3D অফিস ঘোরাতে স্ক্রিনে আঙুল দিয়ে টানুন।"
            textSize = 12f; setTextColor(Color.WHITE); setPadding(dp(8), dp(10), dp(8), dp(12))
        }
        scrollContent.addView(status)
        val scroll = ScrollView(this).apply { addView(scrollContent) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }
    private fun chooseProject() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        }
        startActivityForResult(intent, 701)
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 701 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            var name = "নির্বাচিত ফাইল"
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0) ?: name
            }
            status.text = "Project ফাইল পরীক্ষা করা হচ্ছে: $name"
            inspectProjectArchive(uri, name)
        }
    }

    private fun inspectProjectArchive(uri: Uri, fileName: String) {
        inspector.execute {
            try {
                val entries = mutableListOf<String>()
                var totalBytes = 0L
                var count = 0
                contentResolver.openInputStream(uri).use { raw ->
                    requireNotNull(raw) { "ফাইলটি পড়া যাচ্ছে না" }
                    ZipInputStream(raw).use { zip ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            count++
                            if (count > 3000) error("ZIP-এ ৩০০০টির বেশি ফাইল আছে; নিরাপত্তার জন্য থামানো হয়েছে")
                            if (!entry.isDirectory) {
                                entries.add(entry.name)
                                while (true) {
                                    val n = zip.read(buffer)
                                    if (n < 0) break
                                    totalBytes += n
                                    if (totalBytes > 120L * 1024L * 1024L) error("ZIP-এর extracted content ১২০ MB ছাড়িয়েছে")
                                }
                            }
                            zip.closeEntry()
                        }
                    }
                }
                val sourceCount = entries.count { it.endsWith(".kt") || it.endsWith(".java") || it.endsWith(".xml") || it.endsWith(".gradle") || it.endsWith(".kts") }
                val assetCount = entries.count { it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".webp") || it.endsWith(".mp4") }
                val preview = entries.take(12).joinToString("\n") { "• $it" }
                runOnUiThread {
                    status.text = "ZIP পরীক্ষা সম্পন্ন: $fileName\nফাইল: $count | Source/config: $sourceCount | Media: $assetCount | Unpacked: \${totalBytes / 1024} KB\n\nপ্রথম ফাইলগুলো:\n$preview\n\nনোট: এটি নিরাপদে তালিকা তৈরি করেছে; এখনো কোড execute বা APK build করেনি।"
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Project ZIP পড়া যায়নি: \${e.message ?: "অজানা সমস্যা"}" }
            }
        }
    }

    override fun onResume() { super.onResume(); if (::office.isInitialized) office.onResume() }
    override fun onPause() { if (::office.isInitialized) office.onPause(); super.onPause() }
    override fun onDestroy() { inspector.shutdownNow(); super.onDestroy() }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

private class HelloOfficeRenderer : GLSurfaceView.Renderer {
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private var program = 0
    private var pos = 0
    private var matrix = 0
    private var color = 0
    private lateinit var cube: FloatBuffer
    private var angle = -28f
    fun rotateBy(delta: Float) { angle = (angle + delta).coerceIn(-120f, 120f) }
    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(.018f, .025f, .065f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        val vertex = "uniform mat4 uMvp; attribute vec3 aPosition; void main(){gl_Position=uMvp*vec4(aPosition,1.0);}"
        val fragment = "precision mediump float; uniform vec4 uColor; void main(){gl_FragColor=uColor;}"
        fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type); GLES20.glShaderSource(s, src); GLES20.glCompileShader(s)
            val ok = IntArray(1); GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] == GLES20.GL_TRUE) { GLES20.glGetShaderInfoLog(s) }
            return s
        }
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, vertex))
        GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, fragment))
        GLES20.glLinkProgram(program)
        pos = GLES20.glGetAttribLocation(program, "aPosition")
        matrix = GLES20.glGetUniformLocation(program, "uMvp")
        color = GLES20.glGetUniformLocation(program, "uColor")
        val v = floatArrayOf(
            -1f,-1f,1f, 1f,-1f,1f, 1f,1f,1f, -1f,-1f,1f, 1f,1f,1f, -1f,1f,1f,
            1f,-1f,-1f, -1f,-1f,-1f, -1f,1f,-1f, 1f,-1f,-1f, -1f,1f,-1f, 1f,1f,-1f,
            -1f,-1f,-1f, -1f,-1f,1f, -1f,1f,1f, -1f,-1f,-1f, -1f,1f,1f, -1f,1f,-1f,
            1f,-1f,1f, 1f,-1f,-1f, 1f,1f,-1f, 1f,-1f,1f, 1f,1f,-1f, 1f,1f,1f,
            -1f,1f,1f, 1f,1f,1f, 1f,1f,-1f, -1f,1f,1f, 1f,1f,-1f, -1f,1f,-1f,
            -1f,-1f,-1f, 1f,-1f,-1f, 1f,-1f,1f, -1f,-1f,-1f, 1f,-1f,1f, -1f,-1f,1f
        )
        cube = ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(v); position(0) }
    }
    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        Matrix.perspectiveM(projection, 0, 42f, width.toFloat() / height.coerceAtLeast(1), .1f, 70f)
    }
    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        Matrix.setLookAtM(view, 0, 0f, 8f, 15f, 0f, 0f, 0f, 0f, 1f, 0f)
        val vp = FloatArray(16); Matrix.multiplyMM(vp, 0, projection, 0, view, 0)
        val rot = FloatArray(16); Matrix.setRotateM(rot, 0, angle, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, vp, 0, rot, 0)
        GLES20.glUseProgram(program)
        box(vp, 0f, -.3f, 0f, 6.4f, .2f, 5f, floatArrayOf(.08f,.16f,.28f,1f))
        box(vp, 0f, 1.2f, -4.8f, 6.3f, 1.3f, .1f, floatArrayOf(.06f,.18f,.3f,1f))
        val colors = arrayOf(
            floatArrayOf(.1f,.8f,1f,1f), floatArrayOf(1f,.35f,.68f,1f),
            floatArrayOf(.55f,.42f,1f,1f), floatArrayOf(1f,.6f,.2f,1f),
            floatArrayOf(.2f,.8f,.55f,1f), floatArrayOf(.3f,.55f,1f,1f)
        )
        val coords = arrayOf(
            floatArrayOf(-4f,-2f), floatArrayOf(-1.7f,-2.4f), floatArrayOf(1.5f,-2f),
            floatArrayOf(-4f,2f), floatArrayOf(0f,2.5f), floatArrayOf(3.8f,2f)
        )
        for (i in coords.indices) {
            val x = coords[i][0]; val z = coords[i][1]; val c = colors[i]
            box(vp,x,.55f,z,.8f,.12f,.45f,floatArrayOf(.2f,.34f,.5f,1f))
            box(vp,x,.92f,z-.28f,.32f,.32f,.05f,c)
            box(vp,x,.28f,z+.55f,.24f,.3f,.2f,floatArrayOf(.1f,.18f,.3f,1f))
            box(vp,x,1.35f,z+.12f,.22f,.25f,.22f,floatArrayOf(.8f,.66f,.55f,1f))
            box(vp,x,1.02f,z+.12f,.28f,.32f,.18f,c)
        }
    }
    private fun box(vp: FloatArray,x:Float,y:Float,z:Float,sx:Float,sy:Float,sz:Float,c:FloatArray) {
        Matrix.setIdentityM(model,0); Matrix.translateM(model,0,x,y,z); Matrix.scaleM(model,0,sx,sy,sz)
        Matrix.multiplyMM(mvp,0,vp,0,model,0)
        cube.position(0); GLES20.glEnableVertexAttribArray(pos)
        GLES20.glVertexAttribPointer(pos,3,GLES20.GL_FLOAT,false,0,cube)
        GLES20.glUniformMatrix4fv(matrix,1,false,mvp,0); GLES20.glUniform4fv(color,1,c,0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,36); GLES20.glDisableVertexAttribArray(pos)
    }
}
