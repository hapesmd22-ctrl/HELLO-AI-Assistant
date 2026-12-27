package com.hello.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class PermissionCenterActivity : Activity() {
    private lateinit var content: LinearLayout
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 20, 24, 24); setBackgroundColor(0xFF080615.toInt()) }
        root.addView(TextView(this).apply { text = "HELLO · Permission Center"; textSize = 22f; setTextColor(0xFFFFFFFF.toInt()) })
        root.addView(TextView(this).apply { text = "প্রতিটি সুবিধা প্রয়োজন হলে চালু করুন। Android কিছু অনুমতি আলাদা Settings থেকে নিতে বলে। কোনো অনুমতি না দিলেও সাধারণ AI Chat ব্যবহার করা যাবে।"; textSize = 14f; setTextColor(0xFFBDB5D8.toInt()); setPadding(0, 8, 0, 16) })
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root); render()
    }
    private fun render() {
        content.removeAllViews()
        section("সাধারণ অনুমতি")
        permission("Microphone · ভয়েস নির্দেশ ও Live Voice", Manifest.permission.RECORD_AUDIO)
        permission("Camera · ছবি ও ভিডিও", Manifest.permission.CAMERA)
        permission("Contacts · যোগাযোগের তথ্য", Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= 33) permission("Notifications · নোটিফিকেশন", Manifest.permission.POST_NOTIFICATIONS)
        section("বিশেষ Android সুবিধা")
        action("Accessibility · স্ক্রিনের লেখা বোঝা") { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        action("Display over other apps · Floating Hello") { if (Build.VERSION.SDK_INT >= 23) openSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName))) }
        action("Screen Sharing · স্ক্রিন শেয়ার") {
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(manager.createScreenCaptureIntent(), 82)
        }
        action("Battery · ব্যাকগ্রাউন্ড সীমাবদ্ধতা") {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (Build.VERSION.SDK_INT >= 23 && !pm.isIgnoringBatteryOptimizations(packageName)) openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            else Toast.makeText(this, "Hello-এর জন্য Battery optimization ছাড় দেওয়া আছে।", Toast.LENGTH_SHORT).show()
        }
        action("Notification Access · নোটিফিকেশন পড়া") { openSettings(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")) }
        section("সিস্টেম-নিয়ন্ত্রিত কাজ")
        note("SMS ও ফোন কলের মতো সংবেদনশীল কাজের জন্য Hello গোপনে কাজ করবে না। Android-এর system confirmation/chooser ব্যবহার করবে। কিছু অনুমতি Play policy বা ডিভাইসের সংস্করণ অনুযায়ী সীমিত হতে পারে।")
    }
    private fun section(title: String) { content.addView(TextView(this).apply { text = title; textSize = 16f; setTextColor(0xFFB77BFF.toInt()); setPadding(0, 16, 0, 6) }) }
    private fun permission(title: String, permission: String) {
        action(title) {
            if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) Toast.makeText(this, "অনুমতি আগে থেকেই চালু আছে।", Toast.LENGTH_SHORT).show()
            else requestPermissions(arrayOf(permission), 81)
        }
    }
    private fun action(title: String, run: () -> Unit) {
        content.addView(Button(this).apply { text = title; isAllCaps = false; gravity = Gravity.START or Gravity.CENTER_VERTICAL; setTextColor(0xFFFFFFFF.toInt()); setOnClickListener { run() } },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 6 })
    }
    private fun note(message: String) { content.addView(TextView(this).apply { text = message; textSize = 13f; setTextColor(0xFFFFD69A.toInt()); setPadding(4, 8, 4, 12) }) }
    private fun openSettings(intent: Intent) { runCatching { startActivity(intent) }.onFailure { Toast.makeText(this, "এই Settings পেজটি পাওয়া যায়নি।", Toast.LENGTH_LONG).show() } }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults); render()
        val granted = grantResults.count { it == PackageManager.PERMISSION_GRANTED }
        Toast.makeText(this, granted.toString() + "/" + grantResults.size + "টি অনুমতি দেওয়া হয়েছে।", Toast.LENGTH_SHORT).show()
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 82) Toast.makeText(this, if (resultCode == RESULT_OK && data != null) "Screen capture এই সেশনের জন্য অনুমোদিত হয়েছে।" else "Screen sharing অনুমোদিত হয়নি।", Toast.LENGTH_LONG).show()
    }
}
