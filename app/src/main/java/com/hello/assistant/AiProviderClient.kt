package com.hello.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

enum class AiProvider { GEMINI, GROQ }

class AiProviderClient {
    fun generate(provider: AiProvider, apiKey: String, prompt: String): String {
        require(apiKey.isNotBlank()) { "এই AI Provider-এর API Key সেটিংসে যোগ করুন।" }
        return when (provider) {
            AiProvider.GEMINI -> callGemini(apiKey, prompt)
            AiProvider.GROQ -> callGroq(apiKey, prompt)
        }
    }

    fun generateWithFallback(provider: AiProvider, apiKey: String, backupProvider: AiProvider, backupKey: String, prompt: String): Pair<String, AiProvider> {
        try {
            return generate(provider, apiKey, prompt) to provider
        } catch (first: Exception) {
            if (!isTemporaryFailure(first) || backupKey.isBlank()) throw first
            return generate(backupProvider, backupKey, prompt) to backupProvider
        }
    }

    private fun isTemporaryFailure(error: Throwable): Boolean =
        error is SocketTimeoutException || error is IOException || error is RetryableAiException

    private fun callGemini(apiKey: String, prompt: String): String {
        val model = "gemini-3.8-flash"
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(
                JSONObject().put("text", "তুমি Hello, একটি সহায়ক বাংলা ব্যক্তিগত AI assistant। স্বাভাবিক, নিরাপদ ও সংক্ষিপ্ত বাংলায় উত্তর দাও। ব্যবহারকারী বিস্তারিত না চাইলে দ্রুত, সরাসরি ২-৫ বাক্যে উত্তর দাও। ফোনে কোনো কাজ সম্পন্ন হয়েছে বলে দাবি করবে না, যদি অ্যাপ সেটি বাস্তবে না করে থাকে।")
            )))
            .put("contents", JSONArray().put(
                JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            ))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 768)
                .put("thinkingConfig", JSONObject().put("thinkingLevel", "LOW")))
        val response = request(url, "x-goog-api-key", apiKey, body)
        val parts = response.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        val answer = parts?.optJSONObject(0)?.optString("text").orEmpty()
        if (answer.isBlank()) throw IllegalStateException("Gemini থেকে কোনো উত্তর পাওয়া যায়নি।")
        return answer
    }

    private fun callGroq(apiKey: String, prompt: String): String {
        val url = URL("https://api.groq.com/openai/v1/chat/completions")
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content",
                "তুমি Hello, একটি সহায়ক বাংলা ব্যক্তিগত AI assistant। স্বাভাবিক, নিরাপদ ও সংক্ষিপ্ত বাংলায় উত্তর দাও। ব্যবহারকারী বিস্তারিত না চাইলে দ্রুত, সরাসরি ২-৫ বাক্যে উত্তর দাও। ফোনে কোনো কাজ সম্পন্ন হয়েছে বলে দাবি করবে না, যদি অ্যাপ সেটি বাস্তবে না করে থাকে।"))
            .put(JSONObject().put("role", "user").put("content", prompt))
        val body = JSONObject()
            .put("model", "openai/gpt-oss-120b")
            .put("messages", messages)
            .put("temperature", 0.6)
            .put("max_completion_tokens", 768)
        val response = request(url, "Authorization", "Bearer $apiKey", body)
        val answer = response.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
        if (answer.isBlank()) throw IllegalStateException("Groq থেকে কোনো উত্তর পাওয়া যায়নি।")
        return answer
    }

    private fun request(url: URL, headerName: String, headerValue: String, body: JSONObject): JSONObject {
        var lastError: Exception? = null
        for (attempt in 0..1) {
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty(headerName, headerValue)
            }
            try {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val detail = try { JSONObject(text).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                    val message = detail?.takeIf { it.isNotBlank() } ?: "AI Provider অনুরোধ গ্রহণ করেনি (HTTP $code)।"
                    if (code == 429 || code in 500..599) throw RetryableAiException(message)
                    throw IllegalStateException(message)
                }
                return JSONObject(text)
            } catch (e: SocketTimeoutException) {
                lastError = e
            } catch (e: RetryableAiException) {
                lastError = e
            } catch (e: IOException) {
                lastError = e
            } finally {
                connection.disconnect()
            }
            if (attempt == 0) Thread.sleep(500)
        }
        throw lastError ?: IOException("নেটওয়ার্কে সমস্যা হয়েছে। আবার চেষ্টা করুন।")
    }

    private class RetryableAiException(message: String) : IOException(message)
}
