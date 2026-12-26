package com.hello.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private lateinit var statusText: TextView
    private lateinit var heardText: TextView
    private lateinit var micButton: Button
    private var ttsReady = false
    private val worker = Executors.newSingleThreadExecutor()
    private val secureKeys = SecureKeyStore()
    private val aiClient = AiProviderClient()
    private val prefs by lazy { getSharedPreferences("hello_ai_settings", MODE_PRIVATE) }

    private var activeProvider: AiProvider
        get() = runCatching { AiProvider.valueOf(prefs.getString("provider", "GEMINI") ?: "GEMINI") }
            .getOrDefault(AiProvider.GEMINI)
        set(value) { prefs.edit().putString("provider", value.name).apply() }

    private fun keyFor(provider: AiProvider): String {
        val stored = prefs.getString(if (provider == AiProvider.GEMINI) "gemini_key" else "groq_key", "") ?: ""
        return secureKeys.decrypt(stored)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(5, 3, 13)
        window.navigationBarColor = Color.rgb(5, 3, 13)
        textToSpeech = TextToSpeech(this, this)
        buildInterface()
        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(recognitionListener)
        } else {
            statusText.text = "এই ডিভাইসে Speech Recognition পাওয়া যায়নি।"
            micButton.isEnabled = false
        }
    }

    private fun buildInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 28)
            setBackgroundColor(Color.rgb(5, 3, 13))
        }
        val brand = TextView(this).apply {
            text = "HELLO"
            textSize = 30f
            letterSpacing = 0.18f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        root.addView(brand, matchWrap())
        val subtitle = TextView(this).apply {
            text = "আপনার ব্যক্তিগত ভয়েস AI"
            textSize = 15f
            setTextColor(Color.rgb(184, 163, 230))
            gravity = Gravity.CENTER
        }
        root.addView(subtitle, matchWrap())
        val orb = TextView(this).apply {
            text = "H"
            textSize = 76f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-light", Typeface.BOLD)
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(28, 91, 245), Color.rgb(126, 35, 220), Color.rgb(28, 15, 75))
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(3, Color.rgb(117, 198, 255))
            }
            elevation = 22f
        }
        root.addView(orb, LinearLayout.LayoutParams(230, 230).apply {
            topMargin = 54
            bottomMargin = 34
            gravity = Gravity.CENTER
        })
        statusText = TextView(this).apply {
            text = "আমি Hello। কথা বলুন, আমি শুনছি।"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(statusText, matchWrap())
        heardText = TextView(this).apply {
            text = "আপনার কথাগুলো এখানে দেখা যাবে"
            textSize = 14f
            setTextColor(Color.rgb(176, 170, 196))
            gravity = Gravity.CENTER
            setPadding(8, 18, 8, 18)
        }
        root.addView(heardText, matchWrap())
        micButton = Button(this).apply {
            text = "🎙  কথা বলুন"
            textSize = 17f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(34, 112, 245), Color.rgb(132, 47, 220))
            ).apply { cornerRadius = 48f }
            setOnClickListener { beginListening() }
        }
        root.addView(micButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 60
        ).apply { topMargin = 20 })

        val settingsButton = Button(this).apply {
            text = "⚙  AI Provider Settings"
            isAllCaps = false
            setTextColor(Color.rgb(220, 205, 255))
            setOnClickListener { showProviderSettings() }
        }
        root.addView(settingsButton, matchWrap())
        val providerLabel = TextView(this).apply {
            text = "বর্তমান AI: ${activeProvider.name}"
            textSize = 12f
            setTextColor(Color.rgb(145, 130, 180))
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 0)
        }
        root.addView(providerLabel, matchWrap())
        val footer = TextView(this).apply {
            text = "নাঈম ভাইয়ের তৈরি Hello • বাংলা Voice Assistant"
            textSize = 11f
            setTextColor(Color.rgb(116, 105, 145))
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 0)
        }
        root.addView(footer, matchWrap())
        setContentView(root)
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun showProviderSettings() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 12, 36, 8)
        }
        val intro = TextView(this).apply {
            text = "নিজের API Key যোগ করুন। Key এই ডিভাইসে Android Keystore-ভিত্তিক encryption দিয়ে সংরক্ষিত হবে।"
            textSize = 14f
            setTextColor(Color.DKGRAY)
        }
        panel.addView(intro, matchWrap())
        val gemini = EditText(this).apply {
            hint = "Gemini API Key (ফাঁকা রাখলে আগেরটি থাকবে)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        panel.addView(gemini, matchWrap())
        val groq = EditText(this).apply {
            hint = "Groq API Key (ফাঁকা রাখলে আগেরটি থাকবে)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        panel.addView(groq, matchWrap())
        val providerTitle = TextView(this).apply {
            text = "Default AI Provider"
            setTextColor(Color.DKGRAY)
            textSize = 15f
            setPadding(0, 18, 0, 4)
        }
        panel.addView(providerTitle, matchWrap())
        val choices = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val geminiChoice = RadioButton(this).apply { text = "Google Gemini"; id = 101 }
        val groqChoice = RadioButton(this).apply { text = "Groq"; id = 102 }
        choices.addView(geminiChoice)
        choices.addView(groqChoice)
        choices.check(if (activeProvider == AiProvider.GEMINI) 101 else 102)
        panel.addView(choices, matchWrap())
        val keyStatus = TextView(this).apply {
            text = "Gemini: ${if (keyFor(AiProvider.GEMINI).isNotBlank()) "Key সংরক্ষিত" else "Key নেই"}  •  Groq: ${if (keyFor(AiProvider.GROQ).isNotBlank()) "Key সংরক্ষিত" else "Key নেই"}"
            textSize = 12f
            setTextColor(Color.DKGRAY)
            setPadding(0, 10, 0, 0)
        }
        panel.addView(keyStatus, matchWrap())

        val dialog = AlertDialog.Builder(this)
            .setTitle("Hello • AI Provider Settings")
            .setView(panel)
            .setNegativeButton("বন্ধ করুন", null)
            .setNeutralButton("নির্বাচিত Provider পরীক্ষা", null)
            .setPositiveButton("সংরক্ষণ", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                saveProviderSettings(gemini.text.toString().trim(), groq.text.toString().trim(),
                    if (choices.checkedRadioButtonId == 102) AiProvider.GROQ else AiProvider.GEMINI)
                Toast.makeText(this, "AI Provider Settings সংরক্ষিত হয়েছে", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val provider = if (choices.checkedRadioButtonId == 102) AiProvider.GROQ else AiProvider.GEMINI
                val entered = if (provider == AiProvider.GEMINI) gemini.text.toString().trim() else groq.text.toString().trim()
                val key = entered.ifBlank { keyFor(provider) }
                if (key.isBlank()) {
                    Toast.makeText(this, "আগে এই Provider-এর API Key দিন অথবা সংরক্ষণ করুন।", Toast.LENGTH_LONG).show()
                } else {
                    runProviderTest(provider, key)
                }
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
        statusText.text = "${provider.name} সংযোগ পরীক্ষা করছি…"
        worker.execute {
            try {
                aiClient.generate(provider, key, "শুধু লিখুন: Hello সংযোগ সফল।")
                runOnUiThread {
                    statusText.text = "${provider.name} সংযোগ সফল হয়েছে।"
                    Toast.makeText(this, "${provider.name} Connected", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "সংযোগ ব্যর্থ: ${e.message ?: "অজানা সমস্যা"}"
                    Toast.makeText(this, "API সংযোগ পরীক্ষা ব্যর্থ হয়েছে", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun beginListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 40)
            return
        }
        if (speechRecognizer == null) return
        try {
            statusText.text = "শুনছি…"
            heardText.text = "এখন বাংলায় কথা বলুন"
            micButton.text = "শোনা হচ্ছে…"
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Hello-কে বাংলায় নির্দেশ দিন")
            }
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            statusText.text = "ভয়েস চালু করা যায়নি। আবার চেষ্টা করুন।"
            micButton.text = "🎙  কথা বলুন"
        }
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { statusText.text = "আমি মনোযোগ দিয়ে শুনছি" }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { statusText.text = "আপনার কথা বুঝছি…" }
        override fun onError(error: Int) {
            statusText.text = "কথাটি বুঝতে পারিনি। আবার বলুন।"
            micButton.text = "🎙  কথা বলুন"
        }
        override fun onResults(results: Bundle?) {
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val spoken = matches?.firstOrNull().orEmpty()
            heardText.text = if (spoken.isBlank()) "কোনো কথা পাওয়া যায়নি" else "আপনি বলেছেন: $spoken"
            micButton.text = "🎙  কথা বলুন"
            if (spoken.isNotBlank()) handleCommand(spoken)
        }
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun handleCommand(raw: String) {
        val command = raw.lowercase(Locale.forLanguageTag("bn-BD"))
        when {
            command.contains("গ্রক") || command.contains("groq") -> {
                if (keyFor(AiProvider.GROQ).isBlank()) {
                    speak("Groq API Key সেটিংসে যোগ করা নেই। আগে সেটিংসে Key যোগ করুন।")
                } else {
                    activeProvider = AiProvider.GROQ
                    speak("ডিফল্ট AI Provider এখন Groq।")
                }
            }
            command.contains("জেমিনি") || command.contains("gemini") -> {
                if (keyFor(AiProvider.GEMINI).isBlank()) {
                    speak("Gemini API Key সেটিংসে যোগ করা নেই। আগে সেটিংসে Key যোগ করুন।")
                } else {
                    activeProvider = AiProvider.GEMINI
                    speak("ডিফল্ট AI Provider এখন Gemini।")
                }
            }
            command.contains("ওয়াইফাই") || command.contains("ওয়াইফাই") ||
                command.contains("wifi") || command.contains("wi-fi") -> {
                speak("ওয়াইফাই সেটিংস খুলছি। প্রয়োজন হলে আপনি সেখান থেকে পরিবর্তন করুন।")
                startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))
            }
            command.contains("সেটিংস") || command.contains("settings") -> {
                speak("ফোনের সেটিংস খুলছি।")
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
            }
            command.contains("সময়") || command.contains("কটা বাজে") -> {
                val time = SimpleDateFormat("hh:mm a", Locale("bn", "BD")).format(Date())
                speak("এখন সময় $time")
            }
            command.contains("তোমার নাম") || command.contains("কে তুমি") -> {
                speak("আমি Hello। নাঈম ভাইয়ের তৈরি আপনার ব্যক্তিগত ভয়েস AI সহকারী।")
            }
            else -> askActiveProvider(raw)
        }
    }

    private fun askActiveProvider(prompt: String) {
        val provider = activeProvider
        val key = keyFor(provider)
        if (key.isBlank()) {
            speak("AI ব্যবহার করতে Settings থেকে Gemini অথবা Groq API Key যোগ করুন।")
            return
        }
        statusText.text = "${provider.name} ভাবছে…"
        worker.execute {
            try {
                val answer = aiClient.generate(provider, key, prompt)
                runOnUiThread { speak(answer) }
            } catch (e: Exception) {
                runOnUiThread {
                    speak("AI সংযোগে সমস্যা হয়েছে: ${e.message ?: "আবার চেষ্টা করুন"}")
                }
            }
        }
    }

    private fun speak(message: String) {
        statusText.text = message
        if (ttsReady) textToSpeech?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "hello-response")
        else Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = textToSpeech?.setLanguage(Locale("bn", "BD"))
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ttsReady) {
                val fallback = textToSpeech?.setLanguage(Locale("bn"))
                ttsReady = fallback != TextToSpeech.LANG_MISSING_DATA && fallback != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 40 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            beginListening()
        } else if (requestCode == 40) {
            statusText.text = "ভয়েস ব্যবহারের জন্য Microphone Permission প্রয়োজন।"
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        worker.shutdownNow()
        super.onDestroy()
    }
}
