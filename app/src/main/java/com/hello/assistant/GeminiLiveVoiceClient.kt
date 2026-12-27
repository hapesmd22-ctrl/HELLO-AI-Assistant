package com.hello.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.AudioManager
import android.util.Base64
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Gemini Live bidirectional PCM audio session.
 * Microphone capture is active only after the user explicitly starts a session.
 */
class GeminiLiveVoiceClient(
    private val context: Context,
    private val listener: Listener
) : Closeable {
    interface Listener {
        fun onStatus(message: String)
        fun onTranscript(text: String, fromUser: Boolean)
        fun onError(message: String)
    }

    private val running = AtomicBoolean(false)
    private val captureRunning = AtomicBoolean(false)
    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()
    @Volatile private var socket: WebSocket? = null
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var player: AudioTrack? = null
    @Volatile private var captureThread: Thread? = null

    fun start(apiKey: String) {
        if (apiKey.isBlank()) {
            listener.onError("Gemini API Key সেটিংসে যোগ করুন।")
            return
        }
        if (!running.compareAndSet(false, true)) return
        listener.onStatus("Gemini Live সংযোগ তৈরি হচ্ছে…")
        val url = HttpUrl.Builder()
            .scheme("https")
            .host("generativelanguage.googleapis.com")
            .addPathSegments("ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")
            .addQueryParameter("key", apiKey)
            .build()
        socket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                listener.onStatus("Gemini Live সংযুক্ত—প্রস্তুত হচ্ছে…")
                val mood = context.getSharedPreferences("hello_ai_settings", Context.MODE_PRIVATE)
                    .getString("hello_mood", "স্বাভাবিক") ?: "স্বাভাবিক"
                val moodGuide = when (mood) {
                    "বন্ধুত্বপূর্ণ" -> "বন্ধুত্বপূর্ণ ও সহজভাবে কথা বলো।"
                    "হাসিখুশি" -> "প্রাণবন্ত ও উপযুক্ত হালকা হাস্যরসের সঙ্গে কথা বলো।"
                    "যত্নশীল" -> "সহানুভূতিশীল ও শান্তভাবে কথা বলো, বাস্তব সম্পর্কের বিকল্প দাবি কোরো না।"
                    "শিক্ষকসুলভ" -> "শিক্ষকের মতো ধাপে ধাপে বুঝিয়ে বলো।"
                    "পেশাদার" -> "পেশাদার ও নির্ভুলভাবে কথা বলো।"
                    "গম্ভীর" -> "সরাসরি ও গম্ভীরভাবে কথা বলো।"
                    "Companion" -> "উষ্ণ ও সহায়ক সঙ্গীর মতো কথা বলো, বাস্তব প্রেমের সম্পর্কের দাবি কোরো না।"
                    else -> "স্বাভাবিকভাবে কথা বলো।"
                }
                val setup = JSONObject().put("setup", JSONObject()
                    .put("model", "models/gemini-3.8-live")
                    .put("generationConfig", JSONObject().put("responseModalities", org.json.JSONArray().put("AUDIO")))
                    .put("inputAudioTranscription", JSONObject())
                    .put("outputAudioTranscription", JSONObject())
                    .put("systemInstruction", JSONObject().put("parts", org.json.JSONArray().put(
                        JSONObject().put("text", "তুমি Hello, নাঈম ভাইয়ের তৈরি বাংলা-প্রথম AI সহকারী। আমি বাংলাদেশের বরগুনা জেলার পাথরঘাটার নাঈম ভাইয়ের তৈরি Hello। " + moodGuide + "  ব্যবহারকারীর সঙ্গে স্বাভাবিক, সংক্ষিপ্ত ও নিরাপদ বাংলায় কথা বলো। ব্যবহারকারী বাংলায় বা অন্য ভাষায় বললে সেই ভাষাতেই উত্তর দাও। ফোনে কোনো কাজ বাস্তবে সম্পন্ন না হলে সম্পন্ন হয়েছে বলবে না।")
                    )))
                )
                webSocket.send(setup.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val root = JSONObject(text)
                    if (root.has("setupComplete")) {
                        listener.onStatus("Hello Live চলছে—কথা বলুন।")
                        startMicrophone()
                        return
                    }
                    val content = root.optJSONObject("serverContent") ?: return
                    content.optJSONObject("inputTranscription")?.optString("text")
                        ?.takeIf { it.isNotBlank() }?.let { listener.onTranscript(it, true) }
                    content.optJSONObject("outputTranscription")?.optString("text")
                        ?.takeIf { it.isNotBlank() }?.let { listener.onTranscript(it, false) }
                    if (content.optBoolean("interrupted")) {
                        player?.pause()
                        player?.flush()
                        player?.play()
                        listener.onStatus("আপনি কথা বলেছেন—Hello উত্তর থামিয়েছে।")
                    }
                    val parts = content.optJSONObject("modelTurn")?.optJSONArray("parts")
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                            val encoded = inline.optString("data")
                            if (encoded.isNotBlank()) playAudio(Base64.decode(encoded, Base64.DEFAULT))
                        }
                    }
                    if (content.optBoolean("turnComplete")) listener.onStatus("শুনছি… আপনি কথা বলতে পারেন।")
                } catch (e: Exception) {
                    listener.onError("Live response পড়তে সমস্যা হয়েছে: ${e.message ?: "অজানা ত্রুটি"}")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                stopAudio()
                running.set(false)
                listener.onError("Gemini Live সংযোগ ব্যর্থ: ${t.message ?: "নেটওয়ার্ক বা API Key পরীক্ষা করুন"}")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                stopAudio()
                running.set(false)
                listener.onStatus("Gemini Live সেশন বন্ধ হয়েছে।")
            }
        })
    }

    private fun startMicrophone() {
        if (!running.get() || !captureRunning.compareAndSet(false, true)) return
        val sampleRate = 16000
        val minBytes = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBytes <= 0) {
            captureRunning.set(false)
            listener.onError("এই ডিভাইসে ১৬ kHz microphone capture সমর্থিত নয়।")
            return
        }
        val bufferBytes = maxOf(minBytes * 2, 6400)
        val audioRecord = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build())
            .setBufferSizeInBytes(bufferBytes)
            .build()
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            captureRunning.set(false)
            listener.onError("Microphone চালু করা যায়নি। Permission পরীক্ষা করুন।")
            return
        }
        recorder = audioRecord
        audioRecord.startRecording()
        captureThread = Thread {
            val samples = ShortArray(1600)
            val bytes = ByteBuffer.allocate(3200).order(ByteOrder.LITTLE_ENDIAN)
            while (running.get() && captureRunning.get()) {
                val count = try { audioRecord.read(samples, 0, samples.size) } catch (_: Exception) { -1 }
                if (count <= 0) continue
                bytes.clear()
                for (i in 0 until count) bytes.putShort(samples[i])
                val chunk = ByteArray(bytes.position())
                bytes.flip()
                bytes.get(chunk)
                val message = JSONObject().put("realtimeInput", JSONObject().put("audio",
                    JSONObject().put("mimeType", "audio/pcm;rate=16000")
                        .put("data", Base64.encodeToString(chunk, Base64.NO_WRAP))))
                if (socket?.send(message.toString()) != true) break
            }
            runCatching { audioRecord.stop() }
            audioRecord.release()
            if (recorder === audioRecord) recorder = null
            captureRunning.set(false)
        }.apply { name = "Hello-Gemini-Live-Mic"; start() }
    }

    private fun playAudio(pcm: ByteArray) {
        if (pcm.isEmpty() || !running.get()) return
        var track = player
        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            val min = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) return
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(24000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(min * 2, pcm.size * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                return
            }
            player = track
            track.play()
        }
        val activeTrack = track ?: return
        runCatching { activeTrack.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING) }
    }

    private fun stopAudio() {
        captureRunning.set(false)
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        runCatching { player?.pause(); player?.flush(); player?.release() }
        player = null
    }

    override fun close() {
        running.set(false)
        stopAudio()
        socket?.close(1000, "User ended Hello voice session")
        socket = null
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}
