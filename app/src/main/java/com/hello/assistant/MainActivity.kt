package com.hello.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private lateinit var pageContainer: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var heardText: TextView
    private lateinit var micButton: Button
    private var ttsReady = false
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var voiceSessionActive = false
    @Volatile private var listeningNow = false
    @Volatile private var geminiLiveClient: GeminiLiveVoiceClient? = null
    private val worker = Executors.newFixedThreadPool(3)
    private val secureKeys = SecureKeyStore()
    private val aiClient = AiProviderClient()
    private val history = mutableListOf<Pair<String, String>>()
    private val prefs by lazy { getSharedPreferences("hello_ai_settings", MODE_PRIVATE) }

    private var activeProvider: AiProvider
        get() = runCatching { AiProvider.valueOf(prefs.getString("provider", "GEMINI") ?: "GEMINI") }.getOrDefault(AiProvider.GEMINI)
        set(value) { prefs.edit().putString("provider", value.name).apply() }

    private fun keyFor(provider: AiProvider): String {
        val stored = prefs.getString(if (provider == AiProvider.GEMINI) "gemini_key" else "groq_key", "") ?: ""
        return secureKeys.decrypt(stored)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(5, 3, 13)
        window.navigationBarColor = Color.rgb(5, 3, 13)
        window.decorView.systemUiVisibility = 0
        textToSpeech = TextToSpeech(this, this)
        restoreHistory()
        buildShell()
        if (!prefs.getBoolean("permission_center_seen", false)) {
            prefs.edit().putBoolean("permission_center_seen", true).apply()
            mainHandler.post { startActivity(Intent(this, PermissionCenterActivity::class.java)) }
        }
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(recognitionListener)
        }
    }

    private fun buildShell() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(10))
        }
        val logo = ImageView(this).apply { setImageResource(R.drawable.hello_icon); scaleType = ImageView.ScaleType.CENTER_CROP }
        header.addView(logo, LinearLayout.LayoutParams(dp(46), dp(46)))
        val brand = column().apply {
            addView(label("Hello", 21f, Color.WHITE, true))
            addView(label("YOUR PERSONAL AI ASSISTANT", 9f, muted, false))
        }
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) })
        header.addView(button("⚙", true) { showPage("settings") }, LinearLayout.LayoutParams(dp(48), dp(44)))
        root.addView(header)
        root.addView(View(this).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(-1, dp(1)))
        pageContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(pageContainer, LinearLayout.LayoutParams(-1, 0, 1f))
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(dp(4), dp(6), dp(4), dp(8))
            background = panelBackground(0xFF09071A.toInt(), 0xFF28205B.toInt(), 18)
        }
        listOf(Triple("⌂", "হোম", "home"), Triple("▤", "চ্যাট", "chat"),
            Triple("◉", "ভয়েস", "voice"), Triple("◷", "ইতিহাস", "history"),
            Triple("⚙", "সেটিংস", "settings")).forEach { (symbol, title, page) ->
            val item = column().apply {
                gravity = Gravity.CENTER
                addView(label(symbol, 21f, if (page == "home") blue else muted, true).apply { gravity = Gravity.CENTER })
                addView(label(title, 10f, if (page == "home") violet else muted, false).apply { gravity = Gravity.CENTER })
                setOnClickListener { showPage(page) }; isClickable = true
            }
            nav.addView(item, LinearLayout.LayoutParams(0, dp(54), 1f))
        }
        root.addView(nav, LinearLayout.LayoutParams(-1, dp(64)).apply {
            leftMargin = dp(10); rightMargin = dp(10); bottomMargin = dp(8)
        })
        setContentView(root)
        showPage("home")
    }

    private fun showPage(page: String) {
        pageContainer.removeAllViews()
        when (page) {
            "home" -> showHome()
            "chat" -> showChat()
            "voice" -> showVoice()
            "history" -> showHistory()
            "settings" -> showSettingsPage()
            "system" -> showSystem()
            else -> showHome()
        }
    }

    private fun scrollPage(): LinearLayout {
        val content = column().apply { setPadding(dp(18), dp(14), dp(18), dp(18)) }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(content) }
        pageContainer.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        return content
    }

    private fun showHome() {
        val c = scrollPage()
        c.addView(label("আপনার AI Command Center", 14f, muted, false))
        val hero = column().apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(8)) }
        val avatar = ImageView(this).apply {
            setImageResource(R.drawable.hello_icon); scaleType = ImageView.ScaleType.CENTER_CROP
            background = panelBackground(0xFF08051A.toInt(), violet, 100); clipToOutline = true; elevation = dp(12).toFloat()
        }
        hero.addView(avatar, LinearLayout.LayoutParams(dp(224), dp(224)).apply { gravity = Gravity.CENTER })
        hero.addView(label("HELLO AI CORE", 19f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
        hero.addView(label("আপনার ব্যক্তিগত AI সহকারী", 13f, muted, false).apply { gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) })
        statusText = label("আমি Hello। কথা বলুন, আমি শুনছি।", 15f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(dp(4), dp(12), dp(4), dp(4))
        }
        hero.addView(statusText)
        heardText = label("আপনার কথাগুলো এখানে দেখা যাবে", 12f, muted, false).apply {
            gravity = Gravity.CENTER; setPadding(dp(4), dp(5), dp(4), dp(8))
        }
        hero.addView(heardText)
        micButton = button("☎  হ্যান্ডস-ফ্রি কথা বলুন", false) { beginListening() }
        hero.addView(micButton, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(8) })
        hero.addView(label("▂ ▅ ▇ ▄ ▆ ▃ ▇ ▅ ▂", 22f, violet, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(4)) })
        c.addView(hero, LinearLayout.LayoutParams(-1, -2))
        val grid = column()
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(infoCard("✧", "AI PROVIDER", activeProvider.name, violet) { showPage("settings") }, LinearLayout.LayoutParams(0, -2, 1f))
        row1.addView(infoCard("✓", "SYSTEM STATUS", "সক্রিয়", cyan) { showPage("system") }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        grid.addView(row1)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val time = SimpleDateFormat("hh:mm a", Locale("bn", "BD")).format(Date())
        row2.addView(infoCard("◷", "সময়", time, violet) { speak("এখন সময় $time") }, LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(infoCard("⚡", "QUICK ACTIONS", "ফোন সেটিংস", cyan) {
            startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        grid.addView(row2)
        c.addView(grid)
        c.addView(cardColumn().apply {
            addView(label("HELLO CREATOR STUDIO", 13f, violet, true))
            addView(label("3D Live Office · Design · Development · Creator · Research · QA", 12f, Color.WHITE, false))
            addView(button("Studio খুলুন", false) { startActivity(Intent(this@MainActivity, HelloStudioActivity::class.java)) })
        })
        c.addView(label("আপনার AI, আপনার নিয়ন্ত্রণ", 12f, muted, false).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) })
    }

    private fun showVoice() {
        val c = scrollPage(); c.gravity = Gravity.CENTER
        val avatar = ImageView(this).apply { setImageResource(R.drawable.hello_icon); scaleType = ImageView.ScaleType.CENTER_CROP }
        c.addView(avatar, LinearLayout.LayoutParams(dp(250), dp(250)).apply { gravity = Gravity.CENTER })
        c.addView(label("HELLO HANDS-FREE VOICE", 12f, violet, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
        statusText = label(if (voiceSessionActive) "হ্যান্ডস-ফ্রি সেশন চালু" else "কথা বলার জন্য প্রস্তুত", 23f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8)) }
        c.addView(statusText)
        heardText = label("এটি পালাক্রমে কাজ করে: আপনি বলবেন, Hello উত্তর দেবে, তারপর আবার শুনবে। এটি এখনো পূর্ণ রিয়েল-টাইম Live API নয়।", 13f, muted, false).apply { gravity = Gravity.CENTER }
        c.addView(heardText)
        micButton = button(if (voiceSessionActive) "●  সেশন চলছে" else "☎  হ্যান্ডস-ফ্রি সেশন শুরু", false) { beginListening() }
        c.addView(micButton, LinearLayout.LayoutParams(-1, dp(58)).apply { topMargin = dp(24) })
        c.addView(button("■  কল শেষ করুন", true) { stopVoiceSession() },
            LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(10) })
        c.addView(button("🔊  ভয়েস সেটিংস", true) { openVoiceSettings() },
            LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })
    }

    private fun showChat() {
        val c = scrollPage()
        c.addView(label("AI Chat", 23f, Color.WHITE, true))
        c.addView(label("Gemini অথবা Groq-এর সঙ্গে কথা বলুন", 12f, muted, false).apply { setPadding(0, 0, 0, dp(14)) })
        val transcript = column()
        if (history.isEmpty()) transcript.addView(chatBubble("Hello", "আমি প্রস্তুত। আপনার প্রশ্ন লিখুন অথবা ভয়েস ব্যবহার করুন।", false))
        history.forEach { (q, a) -> transcript.addView(chatBubble("আপনি", q, true)); transcript.addView(chatBubble("Hello", a, false)) }
        c.addView(transcript)
        val prompt = EditText(this).apply {
            hint = "এখানে লিখুন…"; setHintTextColor(muted); setTextColor(Color.WHITE); textSize = 15f
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = panelBackground(0xFF100D2B.toInt(), 0xFF5140A0.toInt(), 16)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; minLines = 2
        }
        c.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(button("পাঠান  ➤", false) {
            val question = prompt.text.toString().trim()
            if (question.isNotBlank()) {
                history.add(question to "উত্তর তৈরি হচ্ছে…")
                val historyIndex = history.lastIndex
                persistHistory()
                showPage("chat")
                askActiveProvider(question) { answer ->
                    if (historyIndex in history.indices) {
                        history[historyIndex] = question to answer
                        persistHistory()
                    }
                    showPage("chat")
                }
            }
        }, LinearLayout.LayoutParams(0, dp(50), 1f))
        actions.addView(button("🎙", true) { showPage("voice") }, LinearLayout.LayoutParams(dp(64), dp(50)).apply { leftMargin = dp(8) })
        c.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun showHistory() {
        val c = scrollPage(); c.addView(label("কথোপকথনের ইতিহাস", 22f, Color.WHITE, true))
        if (history.isEmpty()) c.addView(label("এখনো কোনো কথোপকথন নেই।", 14f, muted, false).apply { setPadding(0, dp(24), 0, 0) })
        history.forEachIndexed { index, item ->
            val card = cardColumn()
            card.addView(label("প্রশ্ন ${index + 1}", 11f, violet, true))
            card.addView(label(item.first, 14f, Color.WHITE, false))
            card.addView(label("Hello", 11f, cyan, true).apply { setPadding(0, dp(8), 0, 0) })
            card.addView(label(item.second, 13f, muted, false))
            c.addView(card)
        }
        if (history.isNotEmpty()) c.addView(button("ইতিহাস মুছুন", true) {
            history.clear(); persistHistory(); showPage("history")
        })
    }

    private fun showSettingsPage() {
        val c = scrollPage()
        c.addView(label("সেটিংস", 23f, Color.WHITE, true))
        c.addView(label("AI Model Providers", 13f, muted, false).apply { setPadding(0, dp(12), 0, dp(8)) })
        val providers = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        providers.addView(infoCard("G", "GOOGLE GEMINI", if (keyFor(AiProvider.GEMINI).isNotBlank()) "Key সংরক্ষিত" else "Key যোগ করুন", cyan) {
            showProviderSettings()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        providers.addView(infoCard("g", "GROQ", if (keyFor(AiProvider.GROQ).isNotBlank()) "Key সংরক্ষিত" else "Key যোগ করুন", violet) {
            showProviderSettings()
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        c.addView(providers)
        c.addView(cardColumn().apply {
            addView(label("ডিফল্ট AI Provider", 14f, Color.WHITE, true))
            addView(label(activeProvider.name, 13f, cyan, false))
            addView(button("Provider ও API Key পরিচালনা", false) { showProviderSettings() })
        })
        c.addView(cardColumn().apply {
            addView(label("HELLO VOICE STUDIO", 13f, violet, true))
            addView(label("হ্যান্ডস-ফ্রি কথোপকথন এবং ফোনে থাকা সেরা বাংলা TTS ভয়েস ব্যবহার", 13f, Color.WHITE, false))
            addView(button("ভয়েস পরীক্ষা ও কণ্ঠ সেটিংস", false) { openVoiceSettings() })
        })
        c.addView(button("ভয়েস ও ভাষা", true) {
            AlertDialog.Builder(this).setTitle("ভয়েস ও ভাষা")
                .setMessage("Speech Recognition: বাংলা (bn-BD)\nText-to-Speech: ফোনে থাকা সর্বোচ্চ মানের বাংলা ভয়েস স্বয়ংক্রিয়ভাবে বেছে নেওয়া হবে। আরও স্বাভাবিক কণ্ঠ পেতে ফোনের Text-to-Speech সেটিংসে বাংলা voice data ইনস্টল করুন।")
                .setPositiveButton("ভয়েস সেটিংস", { _, _ -> openVoiceSettings() })
                .setNegativeButton("বন্ধ করুন", null).show()
        })
        c.addView(button("নিরাপত্তা ও অনুমতি", true) {
            AlertDialog.Builder(this).setTitle("নিরাপত্তা")
                .setMessage("API Key Android Keystore-ভিত্তিক encryption দিয়ে ডিভাইসে সংরক্ষিত হয়। Microphone permission শুধু ভয়েস ব্যবহারের সময় চাওয়া হয়।")
                .setPositiveButton("ঠিক আছে", null).show()
        })
        c.addView(cardColumn().apply {
            addView(label("HELLO PERSONALIZATION", 13f, violet, true))
            addView(label("কথোপকথনের ধরন এবং Android Permission", 12f, Color.WHITE, false))
            addView(button("Mood নির্বাচন", false) { showMoodSettings() })
            addView(button("Permission Center খুলুন", true) {
                startActivity(Intent(this@MainActivity, PermissionCenterActivity::class.java))
            })
        })
        c.addView(button("ফোনের Settings খুলুন", true) { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) })
    }

    private fun showSystem() {
        val c = scrollPage(); c.addView(label("সিস্টেম ড্যাশবোর্ড", 22f, Color.WHITE, true))
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
        c.addView(infoCard("◈", "ANDROID VERSION", android.os.Build.VERSION.RELEASE ?: "অজানা", cyan))
        c.addView(infoCard("▰", "BATTERY", if (percent >= 0) "$percent%" else "তথ্য পাওয়া যায়নি", violet))
        c.addView(infoCard("✓", "HELLO STATUS", "অ্যাপ চালু আছে", cyan))
        c.addView(label("ডিভাইসের তথ্য", 14f, Color.WHITE, true).apply { setPadding(0, dp(12), 0, dp(6)) })
        c.addView(label("মডেল: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\nAndroid API: ${android.os.Build.VERSION.SDK_INT}", 13f, muted, false))
        c.addView(button("Wi-Fi Settings খুলুন", true) { startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) })
    }

    private fun chatBubble(who: String, message: String, user: Boolean): View =
        cardColumn().apply {
            addView(label(who, 11f, if (user) violet else cyan, true))
            addView(label(message, 14f, Color.WHITE, false))
            gravity = if (user) Gravity.END else Gravity.START
        }

    private fun infoCard(symbol: String, title: String, value: String, accent: Int, click: (() -> Unit)? = null): LinearLayout =
        cardColumn().apply {
            orientation = LinearLayout.VERTICAL
            addView(label(symbol, 22f, accent, true))
            addView(label(title, 10f, muted, true))
            addView(label(value, 14f, Color.WHITE, true))
            if (click != null) setOnClickListener { click() }
        }

    private fun cardColumn() = column().apply {
        background = panelBackground(0xFF100D2B.toInt(), 0xFF3D2C83.toInt(), 18)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
    }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun label(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color)
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    private fun button(title: String, secondary: Boolean, action: () -> Unit) = Button(this).apply {
        text = title; textSize = 14f; isAllCaps = false; setTextColor(Color.WHITE)
        background = if (secondary) panelBackground(0xFF15102F.toInt(), 0xFF4B369C.toInt(), 24)
        else GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF145CEB.toInt(), 0xFF831DE0.toInt())).apply { cornerRadius = dp(28).toFloat() }
        setOnClickListener { action() }
    }
    private fun panelBackground(fill: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(radius).toFloat(); setStroke(dp(1), stroke)
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun showProviderSettings() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 12, 36, 8) }
        panel.addView(TextView(this).apply {
            text = "API Key এই ডিভাইসে Android Keystore-ভিত্তিক encryption দিয়ে সংরক্ষিত হবে।"
            textSize = 14f; setTextColor(Color.DKGRAY)
        })
        val gemini = EditText(this).apply { hint = "Gemini API Key"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setSingleLine(true) }
        val groq = EditText(this).apply { hint = "Groq API Key"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD; setSingleLine(true) }
        panel.addView(gemini); panel.addView(groq)
        panel.addView(TextView(this).apply { text = "Default AI Provider"; setTextColor(Color.DKGRAY); setPadding(0, 16, 0, 4) })
        val choices = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        choices.addView(RadioButton(this).apply { text = "Google Gemini"; id = 101 })
        choices.addView(RadioButton(this).apply { text = "Groq"; id = 102 })
        choices.check(if (activeProvider == AiProvider.GEMINI) 101 else 102); panel.addView(choices)
        val dialog = AlertDialog.Builder(this).setTitle("Hello • AI Settings").setView(panel)
            .setNegativeButton("বন্ধ করুন", null).setNeutralButton("সংযোগ পরীক্ষা", null)
            .setPositiveButton("সংরক্ষণ", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                saveProviderSettings(gemini.text.toString().trim(), groq.text.toString().trim(),
                    if (choices.checkedRadioButtonId == 102) AiProvider.GROQ else AiProvider.GEMINI)
                Toast.makeText(this, "সেটিংস সংরক্ষিত হয়েছে", Toast.LENGTH_SHORT).show()
                showPage("settings"); dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val provider = if (choices.checkedRadioButtonId == 102) AiProvider.GROQ else AiProvider.GEMINI
                val entered = if (provider == AiProvider.GEMINI) gemini.text.toString().trim() else groq.text.toString().trim()
                val key = entered.ifBlank { keyFor(provider) }
                if (key.isBlank()) Toast.makeText(this, "আগে API Key দিন", Toast.LENGTH_LONG).show()
                else runProviderTest(provider, key)
            }
        }
        dialog.show()
    }

    private fun saveProviderSettings(geminiKey: String, groqKey: String, provider: AiProvider) {
        val editor = prefs.edit()
        if (geminiKey.isNotBlank()) editor.putString("gemini_key", secureKeys.encrypt(geminiKey))
        if (groqKey.isNotBlank()) editor.putString("groq_key", secureKeys.encrypt(groqKey))
        editor.putString("provider", provider.name).apply()
    }
    private fun runProviderTest(provider: AiProvider, key: String) {
        worker.execute {
            try {
                aiClient.generate(provider, key, "শুধু লিখুন: Hello সংযোগ সফল।")
                runOnUiThread { Toast.makeText(this, "${provider.name} সংযোগ সফল", Toast.LENGTH_LONG).show() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "সংযোগ ব্যর্থ: ${e.message ?: "অজানা সমস্যা"}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun beginListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 40); return
        }
        if (activeProvider == AiProvider.GEMINI) {
            val apiKey = keyFor(AiProvider.GEMINI)
            if (apiKey.isBlank()) {
                AlertDialog.Builder(this).setTitle("Gemini API Key প্রয়োজন")
                    .setMessage("Gemini Live চালু করতে Settings থেকে আপনার Gemini API Key যোগ করুন।")
                    .setPositiveButton("Settings") { _, _ -> showProviderSettings() }
                    .setNegativeButton("বন্ধ", null).show()
                return
            }
            startGeminiLiveSession(apiKey)
            return
        }
        if (speechRecognizer == null) {
            Toast.makeText(this, "এই ডিভাইসে Speech Recognition নেই", Toast.LENGTH_LONG).show(); return
        }
        voiceSessionActive = true
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        startListeningTurn()
    }

    private fun startGeminiLiveSession(apiKey: String) {
        if (geminiLiveClient != null) return
        voiceSessionActive = true
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (::statusText.isInitialized) statusText.text = "Gemini Live সংযোগ তৈরি হচ্ছে…"
        if (::heardText.isInitialized) heardText.text = "মাইক্রোফোন চালু আছে। বন্ধ করতে End Session চাপুন।"
        if (::micButton.isInitialized) micButton.text = "●  Gemini Live চলছে"
        val live = GeminiLiveVoiceClient(this, object : GeminiLiveVoiceClient.Listener {
            override fun onStatus(message: String) {
                runOnUiThread { if (voiceSessionActive && ::statusText.isInitialized) statusText.text = message }
            }
            override fun onTranscript(text: String, fromUser: Boolean) {
                runOnUiThread {
                    if (::heardText.isInitialized) heardText.text = (if (fromUser) "আপনি: " else "Hello: ") + text
                }
            }
            override fun onError(message: String) {
                runOnUiThread {
                    voiceSessionActive = false
                    geminiLiveClient = null
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (::statusText.isInitialized) statusText.text = "Gemini Live সংযোগ হয়নি"
                    if (::heardText.isInitialized) heardText.text = message
                    if (::micButton.isInitialized) micButton.text = "☎  হ্যান্ডস-ফ্রি সেশন শুরু"
                }
            }
        })
        geminiLiveClient = live
        live.start(apiKey)
    }

    private fun startListeningTurn() {
        if (!voiceSessionActive || listeningNow || isFinishing) return
        if (textToSpeech?.isSpeaking == true) {
            scheduleListening(500); return
        }
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Hello-কে বাংলায় বলুন")
            }
            listeningNow = true
            if (::statusText.isInitialized) statusText.text = "আমি শুনছি… কথা বলুন"
            if (::heardText.isInitialized) heardText.text = "কথা শেষ হলে Hello উত্তর দেবে—আবার মাইক চাপতে হবে না।"
            if (::micButton.isInitialized) micButton.text = "●  শুনছি…"
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            listeningNow = false
            if (::statusText.isInitialized) statusText.text = "মাইক্রোফোন চালু করা যায়নি"
            scheduleListening(1200)
        }
    }

    private fun scheduleListening(delayMs: Long = 450) {
        mainHandler.removeCallbacksAndMessages(null)
        if (!voiceSessionActive) return
        mainHandler.postDelayed({ startListeningTurn() }, delayMs)
    }

    private fun stopVoiceSession() {
        voiceSessionActive = false
        listeningNow = false
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { speechRecognizer?.cancel() }
        geminiLiveClient?.close()
        geminiLiveClient = null
        textToSpeech?.stop()
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (::statusText.isInitialized) statusText.text = "কথোপকথন শেষ হয়েছে"
        if (::heardText.isInitialized) heardText.text = "আবার কথা বলতে হ্যান্ডস-ফ্রি সেশন শুরু করুন।"
        if (::micButton.isInitialized) micButton.text = "☎  হ্যান্ডস-ফ্রি সেশন শুরু"
    }

    private fun openVoiceSettings() {
        val tts = textToSpeech
        val installed = tts?.voices.orEmpty()
            .filter { it.locale.language.equals("bn", ignoreCase = true) && !it.features.contains("notInstalled") }
            .sortedByDescending { it.quality }
        val voiceNames = installed.map { voice ->
            "${voice.name} • ${if (voice.quality >= Voice.QUALITY_HIGH) "উচ্চ মান" else "সাধারণ মান"}"
        }.toTypedArray()
        val currentVoice = prefs.getString("voice_name", "") ?: ""
        val selectedVoice = installed.indexOfFirst { it.name == currentVoice }.let { if (it >= 0) it else 0 }
        val voicePicker = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                if (voiceNames.isNotEmpty()) voiceNames else arrayOf("ফোনের ডিফল্ট বাংলা কণ্ঠ"))
            if (voiceNames.isNotEmpty()) setSelection(selectedVoice)
            isEnabled = voiceNames.isNotEmpty()
        }
        val rate = SeekBar(this).apply { max = 100; progress = (prefs.getFloat("voice_rate", 0.94f) * 100).toInt().coerceIn(65, 130) }
        val pitch = SeekBar(this).apply { max = 100; progress = (prefs.getFloat("voice_pitch", 1f) * 50).toInt().coerceIn(30, 85) }
        val panel = column().apply {
            setPadding(dp(20), dp(8), dp(20), dp(4))
            addView(label("বাংলা কণ্ঠ", 13f, Color.WHITE, true))
            addView(voicePicker)
            addView(label("কথার গতি", 12f, muted, true).apply { setPadding(0, dp(12), 0, 0) })
            addView(rate)
            addView(label("কণ্ঠের Pitch", 12f, muted, true).apply { setPadding(0, dp(8), 0, 0) })
            addView(pitch)
            addView(label(if (installed.isEmpty()) "এই ফোনে আলাদা বাংলা ভয়েস পাওয়া যায়নি। TTS সেটিংস থেকে বাংলা ভয়েস ডেটা যোগ করুন।" else "পরিবর্তনগুলো সংরক্ষণ করে নমুনা শুনতে পারবেন।", 11f, muted, false))
        }
        val dialog = AlertDialog.Builder(this).setTitle("Hello • Voice Studio")
            .setView(panel)
            .setPositiveButton("সংরক্ষণ ও পরীক্ষা", null)
            .setNeutralButton("TTS সেটিংস", null)
            .setNegativeButton("বন্ধ", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val speed = (rate.progress / 100f).coerceIn(0.65f, 1.3f)
                val tone = (pitch.progress / 50f).coerceIn(0.6f, 1.7f)
                prefs.edit().putFloat("voice_rate", speed).putFloat("voice_pitch", tone)
                    .putString("voice_name", installed.getOrNull(voicePicker.selectedItemPosition)?.name ?: "").apply()
                applyVoicePreferences()
                speak("আসসালামু আলাইকুম। আমি Hello। ভয়েস সেটিংস সংরক্ষণ হয়েছে।")
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                runCatching { startActivity(Intent("android.settings.TTS_SETTINGS")) }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun applyVoicePreferences() {
        val tts = textToSpeech ?: return
        tts.setSpeechRate(prefs.getFloat("voice_rate", 0.94f))
        tts.setPitch(prefs.getFloat("voice_pitch", 1.0f))
        val wanted = prefs.getString("voice_name", "") ?: ""
        val selected = tts.voices?.firstOrNull { it.name == wanted && !it.features.contains("notInstalled") }
            ?: tts.voices?.filter { it.locale.language.equals("bn", true) && !it.features.contains("notInstalled") }
                ?.maxByOrNull { it.quality }
        if (selected != null) tts.voice = selected
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { if (::statusText.isInitialized) statusText.text = "আমি মনোযোগ দিয়ে শুনছি" }
        override fun onBeginningOfSpeech() { if (::statusText.isInitialized) statusText.text = "বলুন, আমি শুনছি…" }
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { listeningNow = false; if (::statusText.isInitialized) statusText.text = "আপনার কথা বুঝছি…" }
        override fun onError(error: Int) {
            listeningNow = false
            if (voiceSessionActive) {
                if (::statusText.isInitialized) statusText.text = if (error == SpeechRecognizer.ERROR_NO_MATCH) "কথা পরিষ্কার শোনা যায়নি—আবার শুনছি…" else "ভয়েস সংযোগ পুনরায় চালু করছি…"
                scheduleListening(if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) 350 else 1100)
            } else {
                if (::statusText.isInitialized) statusText.text = "কথাটি বুঝতে পারিনি। আবার চেষ্টা করুন।"
                if (::micButton.isInitialized) micButton.text = "☎  হ্যান্ডস-ফ্রি সেশন শুরু"
            }
        }
        override fun onResults(results: Bundle?) {
            listeningNow = false
            val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (::heardText.isInitialized) heardText.text = if (spoken.isBlank()) "কোনো কথা পাওয়া যায়নি" else "আপনি বলেছেন: $spoken"
            if (spoken.isNotBlank()) handleCommand(spoken) else scheduleListening(350)
        }
        override fun onPartialResults(partialResults: Bundle?) {
            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!partial.isNullOrBlank() && ::heardText.isInitialized) heardText.text = "শুনছি: $partial"
        }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handleCommand(raw: String) {
        val command = raw.lowercase(Locale.forLanguageTag("bn-BD"))
        when {
            command.contains("বন্ধুত্বপূর্ণ মুড") || command.contains("friendly mode") -> setMoodFromVoice("বন্ধুত্বপূর্ণ")
            command.contains("হাসিখুশি মুড") || command.contains("funny mode") -> setMoodFromVoice("হাসিখুশি")
            command.contains("যত্নশীল মুড") || command.contains("caring mode") -> setMoodFromVoice("যত্নশীল")
            command.contains("শিক্ষক মুড") || command.contains("teacher mode") -> setMoodFromVoice("শিক্ষকসুলভ")
            command.contains("পেশাদার মুড") || command.contains("professional mode") -> setMoodFromVoice("পেশাদার")
            command.contains("গম্ভীর মুড") || command.contains("serious mode") -> setMoodFromVoice("গম্ভীর")
            command.contains("companion mode") || command.contains("সঙ্গী মুড") -> setMoodFromVoice("Companion")
            command.contains("স্বাভাবিক মুড") || command.contains("normal mode") -> setMoodFromVoice("স্বাভাবিক")
            command.contains("ইউটিউব") || command.contains("youtube") -> openPlatform("YouTube", "com.google.android.youtube", "https://www.youtube.com")
            command.contains("ফেসবুক") || command.contains("facebook") -> openPlatform("Facebook", "com.facebook.katana", "https://www.facebook.com")
            command.contains("টিকটক") || command.contains("tiktok") -> openPlatform("TikTok", "com.zhiliaoapp.musically", "https://www.tiktok.com")
            command.contains("ভিডিও শেয়ার") || command.contains("ভিডিও আপলোড") || command.contains("share video") -> {
                val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type = "video/*"; addCategory(Intent.CATEGORY_OPENABLE) }
                startActivityForResult(pick, 97)
                speak("শেয়ার করার ভিডিওটি নির্বাচন করুন। এরপর Android-এর শেয়ার মেনু থেকে প্ল্যাটফর্ম বেছে নিতে পারবেন।")
            }
            command.contains("হোমে যাও") || command.contains("home screen") -> {
                if (HelloAccessibilityService.active?.goHome() == true) speak("হোম স্ক্রিনে যাচ্ছি।")
                else speak("এই কাজের জন্য Permission Center থেকে Accessibility চালু করুন।")
            }
            command.contains("পেছনে যাও") || command == "ব্যাক" || command.contains("go back") -> {
                if (HelloAccessibilityService.active?.goBack() == true) speak("পেছনে যাচ্ছি।")
                else speak("এই কাজের জন্য Accessibility চালু করুন।")
            }
            command.contains("সাম্প্রতিক অ্যাপ") || command.contains("recent apps") -> {
                if (HelloAccessibilityService.active?.showRecents() == true) speak("সাম্প্রতিক অ্যাপ দেখাচ্ছি।")
                else speak("এই কাজের জন্য Accessibility চালু করুন।")
            }
            command.startsWith("ক্লিক ") || command.startsWith("চাপো ") -> {
                val target = raw.substringAfter(" ").trim()
                val clicked = HelloAccessibilityService.active?.clickVisibleText(target) == true
                speak(if (clicked) target + " চাপা হয়েছে।" else "স্ক্রিনে " + target + " নামে দৃশ্যমান বোতাম পাইনি।")
            }
            command.contains("স্ক্রিনে কি আছে") || command.contains("স্ক্রিনে কী আছে") || command.contains("read screen") -> {
                val screenText = getSharedPreferences("hello_accessibility", MODE_PRIVATE).getString("last_visible_text", "").orEmpty()
                if (screenText.isBlank()) speak("স্ক্রিনের লেখা পড়তে আগে Permission Center থেকে Accessibility চালু করুন এবং স্ক্রিনে ফিরে আসুন।")
                else askActiveProvider("বর্তমান স্ক্রিনে দৃশ্যমান লেখাগুলো হলো:\n" + screenText + "\nএগুলো সংক্ষেপে বুঝিয়ে দাও।")
            }
            command.contains("গ্রক") || command.contains("groq") -> {
                if (keyFor(AiProvider.GROQ).isBlank()) speak("Groq API Key সেটিংসে যোগ করা নেই।")
                else { activeProvider = AiProvider.GROQ; speak("ডিফল্ট AI Provider এখন Groq।") }
            }
            command.contains("জেমিনি") || command.contains("gemini") -> {
                if (keyFor(AiProvider.GEMINI).isBlank()) speak("Gemini API Key সেটিংসে যোগ করা নেই।")
                else { activeProvider = AiProvider.GEMINI; speak("ডিফল্ট AI Provider এখন Gemini।") }
            }
            command.contains("ওয়াইফাই") || command.contains("ওয়াইফাই") || command.contains("wifi") -> {
                speak("Wi-Fi সেটিংস খুলছি।"); startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))
            }
            command.contains("সেটিংস") || command.contains("settings") -> {
                speak("ফোনের সেটিংস খুলছি।"); startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
            }
            command.contains("সময়") || command.contains("কটা বাজে") -> {
                val time = SimpleDateFormat("hh:mm a", Locale("bn", "BD")).format(Date()); speak("এখন সময় $time")
            }
            command.contains("তোমার নাম") || command.contains("কে তুমি") ->
                speak("আমি Hello। নাঈম ভাইয়ের তৈরি আপনার ব্যক্তিগত ভয়েস AI সহকারী।")
            else -> askActiveProvider(raw)
        }
    }

    private fun showMoodSettings() {
        val moods = arrayOf("স্বাভাবিক", "বন্ধুত্বপূর্ণ", "হাসিখুশি", "যত্নশীল", "শিক্ষকসুলভ", "পেশাদার", "গম্ভীর", "Companion")
        val current = prefs.getString("hello_mood", "স্বাভাবিক") ?: "স্বাভাবিক"
        val selected = moods.indexOf(current).coerceAtLeast(0)
        AlertDialog.Builder(this).setTitle("Hello Mood")
            .setSingleChoiceItems(moods, selected) { dialog, which ->
                prefs.edit().putString("hello_mood", moods[which]).apply()
                speak("Hello-এর কথোপকথনের ধরন এখন " + moods[which])
                dialog.dismiss()
            }.setNegativeButton("বন্ধ", null).show()
    }

    private fun openPlatform(title: String, packageName: String, webUrl: String) {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            startActivity(launch)
            speak(title + " খুলছি।")
        } else {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(webUrl))) }
                .onSuccess { speak(title + " ওয়েবসাইট খুলছি।") }
                .onFailure { speak(title + " খোলা যায়নি।") }
        }
    }

    private fun setMoodFromVoice(mood: String) {
        prefs.edit().putString("hello_mood", mood).apply()
        speak("Hello-এর Mood এখন " + mood)
    }

    private fun askActiveProvider(prompt: String, onAnswer: ((String) -> Unit)? = null) {
        val mood = prefs.getString("hello_mood", "স্বাভাবিক") ?: "স্বাভাবিক"
        val moodInstruction = when (mood) {
            "বন্ধুত্বপূর্ণ" -> "কথা বলার ধরন বন্ধুত্বপূর্ণ, সহজ ও সম্মানজনক রাখো।"
            "হাসিখুশি" -> "উপযুক্ত জায়গায় হালকা হাস্যরস ও প্রাণবন্ত ভঙ্গি ব্যবহার করো।"
            "যত্নশীল" -> "সহানুভূতিশীল, শান্ত ও যত্নশীল ভাষায় উত্তর দাও; বাস্তব সম্পর্কের বিকল্প দাবি করো না।"
            "শিক্ষকসুলভ" -> "ধাপে ধাপে সহজ উদাহরণ দিয়ে শিক্ষকসুলভভাবে বোঝাও।"
            "পেশাদার" -> "সংক্ষিপ্ত, নির্ভুল ও পেশাদার ভাষা ব্যবহার করো।"
            "গম্ভীর" -> "গম্ভীর, সরাসরি ও তথ্যনির্ভর ভাষায় উত্তর দাও।"
            "Companion" -> "উষ্ণ ও সহায়ক Companion ভঙ্গিতে কথা বলো; বাস্তব প্রেমের সম্পর্কের দাবি করো না।"
            else -> "স্বাভাবিক ও প্রাসঙ্গিক ভাষায় উত্তর দাও।"
        }
        val effectivePrompt = "Hello mood: " + mood + ". " + moodInstruction + "\n\n" + prompt
        val provider = activeProvider
        val key = keyFor(provider)
        val backupProvider = if (provider == AiProvider.GEMINI) AiProvider.GROQ else AiProvider.GEMINI
        val backupKey = keyFor(backupProvider)
        if (key.isBlank()) {
            val message = "AI ব্যবহার করতে Settings থেকে Gemini অথবা Groq API Key যোগ করুন।"
            if (onAnswer != null) onAnswer(message) else speak(message)
            return
        }
        if (::statusText.isInitialized) statusText.text = "${provider.name} দ্রুত উত্তর তৈরি করছে…"
        worker.execute {
            try {
                val (answer, usedProvider) = aiClient.generateWithFallback(provider, key, backupProvider, backupKey, effectivePrompt)
                runOnUiThread {
                    if (onAnswer != null) onAnswer(if (usedProvider != provider) "(${usedProvider.name} বিকল্প সংযোগ)\n\n$answer" else answer)
                    else { history.add(prompt to answer); persistHistory(); speak(answer) }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    val message = "AI সংযোগে সমস্যা: ${e.message ?: "নেটওয়ার্ক পরীক্ষা করে আবার চেষ্টা করুন"}"
                    if (onAnswer != null) onAnswer(message) else speak(message)
                }
            }
        }
    }


    private fun restoreHistory() {
        try {
            val saved = JSONArray(prefs.getString("conversation_history", "[]") ?: "[]")
            for (i in 0 until saved.length()) {
                val item = saved.optJSONObject(i) ?: continue
                history.add(item.optString("question") to item.optString("answer"))
            }
        } catch (_: Exception) {
            history.clear()
        }
    }

    private fun persistHistory() {
        val saved = JSONArray()
        history.forEach { (question, answer) ->
            saved.put(JSONObject().put("question", question).put("answer", answer))
        }
        prefs.edit().putString("conversation_history", saved.toString()).apply()
    }

    private fun speak(message: String) {
        if (::statusText.isInitialized) statusText.text = message
        if (ttsReady) {
            textToSpeech?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "hello-response")
        } else {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            scheduleListening(900)
        }
    }
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = textToSpeech?.setLanguage(Locale("bn", "BD"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ttsReady) {
                val fallback = textToSpeech?.setLanguage(Locale("bn"))
                ttsReady = fallback != TextToSpeech.LANG_MISSING_DATA && fallback != TextToSpeech.LANG_NOT_SUPPORTED
            }
            if (ttsReady) {
                // Prefer the best-quality installed Bengali voice on this phone.
                applyVoicePreferences()
            }
            textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { if (voiceSessionActive) scheduleListening(500) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { if (voiceSessionActive) scheduleListening(900) }
                override fun onError(utteranceId: String?, errorCode: Int) { if (voiceSessionActive) scheduleListening(900) }
            })
        }
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 97 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "video/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(share, "ভিডিও কোন অ্যাপে শেয়ার করবেন?"))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 40 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) beginListening()
        else if (requestCode == 40) statusText.text = "ভয়েস ব্যবহারের জন্য Microphone Permission প্রয়োজন।"
    }
    override fun onDestroy() {
        voiceSessionActive = false; mainHandler.removeCallbacksAndMessages(null); geminiLiveClient?.close(); geminiLiveClient = null; speechRecognizer?.destroy(); textToSpeech?.stop(); textToSpeech?.shutdown(); worker.shutdownNow()
        super.onDestroy()
    }
    companion object {
        private const val bg = 0xFF05030D.toInt()
        private const val muted = 0xFFAAA2C8.toInt()
        private const val line = 0xFF282044.toInt()
        private const val blue = 0xFF36B8FF.toInt()
        private const val cyan = 0xFF35C9FF.toInt()
        private const val violet = 0xFFB46CFF.toInt()
    }
}