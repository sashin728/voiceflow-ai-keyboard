package com.voiceflow.keyboard.data.gemini

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

data class GeminiTranscriptionResult(
    val text: String,
    val usedFilesApi: Boolean
)

data class GeminiKeyTestResult(
    val success: Boolean,
    val message: String,
    val latencyMs: Long = 0L
)

class GeminiApiException(
    message: String,
    val httpCode: Int? = null,
    cause: Throwable? = null
) : IOException(message, cause)

class GeminiApiClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val inlineThresholdBytes: Long = INLINE_MAX_BYTES,
    private val okHttpClient: OkHttpClient = defaultOkHttpClient()
) {

    suspend fun transcribeAudio(
        apiKey: String,
        model: String,
        audioFile: File,
        targetLanguage: String,
        tone: String,
        whisperBoostUsed: Boolean = false
    ): GeminiTranscriptionResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw GeminiApiException("Gemini API key is missing. Add it in Settings.")
        }
        val cleanModel = model.trim()
        if (cleanModel.isEmpty()) {
            throw GeminiApiException("Gemini model ID is missing.")
        }
        if (!audioFile.exists() || audioFile.length() == 0L) {
            throw GeminiApiException("Saved audio file is missing or empty.")
        }

        val systemInstruction = GeminiPromptBuilder.buildSystemInstruction(
            targetLanguage = targetLanguage,
            toneKey = tone,
            whisperBoostUsed = whisperBoostUsed
        )
        val userPrompt = GeminiPromptBuilder.buildUserPrompt(
            targetLanguage = targetLanguage,
            toneKey = tone,
            whisperBoostUsed = whisperBoostUsed
        )

        if (audioFile.length() <= inlineThresholdBytes) {
            val text = generateWithInlineAudio(
                apiKey = cleanKey,
                model = cleanModel,
                audioFile = audioFile,
                systemInstruction = systemInstruction,
                userPrompt = userPrompt
            )
            GeminiTranscriptionResult(text = text, usedFilesApi = false)
        } else {
            val uploaded = uploadFileResumable(cleanKey, audioFile)
            waitUntilFileActive(cleanKey, uploaded.name)
            val text = generateWithFileUri(
                apiKey = cleanKey,
                model = cleanModel,
                fileUri = uploaded.uri,
                systemInstruction = systemInstruction,
                userPrompt = userPrompt
            )
            // Requirement: delete remote uploaded file after transcription succeeds.
            deleteRemoteFileQuietly(cleanKey, uploaded.name)
            GeminiTranscriptionResult(text = text, usedFilesApi = true)
        }
    }

    suspend fun summarizeMeetingAudio(
        apiKey: String,
        model: String,
        audioFile: File,
        targetLanguage: String,
        whisperBoostUsed: Boolean = false
    ): MeetingNotesResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw GeminiApiException("Gemini API key is missing. Add it in Settings.")
        }
        val cleanModel = model.trim()
        if (cleanModel.isEmpty()) {
            throw GeminiApiException("Gemini model ID is missing.")
        }
        if (!audioFile.exists() || audioFile.length() == 0L) {
            throw GeminiApiException("Saved meeting audio file is missing or empty.")
        }

        val systemInstruction = GeminiPromptBuilder.buildMeetingSystemInstruction(
            targetLanguage = targetLanguage,
            whisperBoostUsed = whisperBoostUsed
        )
        val userPrompt = GeminiPromptBuilder.buildMeetingUserPrompt(
            targetLanguage = targetLanguage,
            whisperBoostUsed = whisperBoostUsed
        )

        val rawResponse = if (audioFile.length() <= inlineThresholdBytes) {
            generateWithInlineAudio(
                apiKey = cleanKey,
                model = cleanModel,
                audioFile = audioFile,
                systemInstruction = systemInstruction,
                userPrompt = userPrompt
            )
        } else {
            val uploaded = uploadFileResumable(cleanKey, audioFile)
            waitUntilFileActive(cleanKey, uploaded.name)
            val text = generateWithFileUri(
                apiKey = cleanKey,
                model = cleanModel,
                fileUri = uploaded.uri,
                systemInstruction = systemInstruction,
                userPrompt = userPrompt
            )
            deleteRemoteFileQuietly(cleanKey, uploaded.name)
            text
        }
        MeetingNotesParser.parse(rawResponse)
    }

    suspend fun translateText(
        apiKey: String,
        model: String,
        sourceText: String,
        targetLanguage: String,
        tone: String = "Clean"
    ): String = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            throw GeminiApiException("Gemini API key is missing. Add it in Settings.")
        }
        val cleanModel = model.trim()
        if (cleanModel.isEmpty()) {
            throw GeminiApiException("Gemini model ID is missing.")
        }
        val trimmedSource = sourceText.trim()
        if (trimmedSource.isEmpty()) {
            throw GeminiApiException("Nothing to translate.")
        }

        val systemInstruction = GeminiPromptBuilder.buildTextTranslateSystemInstruction(
            targetLanguage = targetLanguage,
            toneKey = tone
        )
        val userPrompt = GeminiPromptBuilder.buildTextTranslateUserPrompt(
            sourceText = trimmedSource,
            targetLanguage = targetLanguage
        )

        val payload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstruction))
                )
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", userPrompt))
                    )
                )
            )
        }

        val request = Request.Builder()
            .url(generateContentUrl(cleanModel))
            .header(HEADER_API_KEY, cleanKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        executeGenerateContent(request)
    }

    suspend fun testApiKey(apiKey: String, model: String): GeminiKeyTestResult =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            val cleanModel = model.trim()
            if (cleanKey.isEmpty()) {
                return@withContext GeminiKeyTestResult(false, "Please enter a Gemini API key.")
            }
            if (cleanModel.isEmpty()) {
                return@withContext GeminiKeyTestResult(false, "Please choose or enter a model ID.")
            }

            val startMs = System.currentTimeMillis()
            val payload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", "Reply with exactly: OK"))
                        )
                    )
                )
            }

            try {
                val url = generateContentUrl(cleanModel)
                val request = Request.Builder()
                    .url(url)
                    .header(HEADER_API_KEY, cleanKey)
                    .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    val bodyString = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val err = extractErrorMessage(bodyString, response.code)
                        return@withContext GeminiKeyTestResult(false, err)
                    }
                    val elapsed = System.currentTimeMillis() - startMs
                    return@withContext GeminiKeyTestResult(
                        success = true,
                        message = "Connected to $cleanModel (${elapsed} ms)",
                        latencyMs = elapsed
                    )
                }
            } catch (e: Exception) {
                GeminiKeyTestResult(false, e.message ?: "Network error while verifying API key.")
            }
        }

    private fun generateWithInlineAudio(
        apiKey: String,
        model: String,
        audioFile: File,
        systemInstruction: String,
        userPrompt: String
    ): String {
        // Stream Base64 directly into the HTTP request sink to avoid holding multi-MB strings in RAM.
        val streamingBody = object : RequestBody() {
            override fun contentType() = JSON_MEDIA_TYPE

            override fun writeTo(sink: BufferedSink) {
                val escapedSystem = JSONObject.quote(systemInstruction)
                val escapedPrompt = JSONObject.quote(userPrompt)

                sink.writeUtf8("""{"system_instruction":{"parts":[{"text":""")
                sink.writeUtf8(escapedSystem)
                sink.writeUtf8("""}]},"contents":[{"parts":[{"text":""")
                sink.writeUtf8(escapedPrompt)
                sink.writeUtf8("""},{"inline_data":{"mime_type":"audio/mp4","data":"""")

                val nonClosing = NonClosingOutputStream(sink.outputStream())
                Base64.getEncoder().wrap(nonClosing).use { base64Out ->
                    FileInputStream(audioFile).use { input ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            base64Out.write(buffer, 0, read)
                        }
                    }
                }

                sink.writeUtf8("\"}}]}]}")
            }
        }

        val request = Request.Builder()
            .url(generateContentUrl(model))
            .header(HEADER_API_KEY, apiKey)
            .post(streamingBody)
            .build()

        return executeGenerateContent(request)
    }

    private fun generateWithFileUri(
        apiKey: String,
        model: String,
        fileUri: String,
        systemInstruction: String,
        userPrompt: String
    ): String {
        val payload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstruction))
                )
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray()
                            .put(JSONObject().put("text", userPrompt))
                            .put(
                                JSONObject().put(
                                    "file_data",
                                    JSONObject()
                                        .put("mime_type", AUDIO_MIME_TYPE)
                                        .put("file_uri", fileUri)
                                )
                            )
                    )
                )
            )
        }

        val request = Request.Builder()
            .url(generateContentUrl(model))
            .header(HEADER_API_KEY, apiKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return executeGenerateContent(request)
    }

    private fun executeGenerateContent(request: Request): String {
        okHttpClient.newCall(request).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw GeminiApiException(
                    message = extractErrorMessage(bodyString, response.code),
                    httpCode = response.code
                )
            }
            return parseTranscriptResponse(bodyString)
        }
    }

    private data class UploadedGeminiFile(val name: String, val uri: String, val state: String)

    private fun uploadFileResumable(apiKey: String, audioFile: File): UploadedGeminiFile {
        val fileLength = audioFile.length()
        val metadataJson = JSONObject().put(
            "file",
            JSONObject().put("display_name", audioFile.name)
        ).toString()

        val startRequest = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/upload/v1beta/files")
            .header(HEADER_API_KEY, apiKey)
            .header("X-Goog-Upload-Protocol", "resumable")
            .header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", fileLength.toString())
            .header("X-Goog-Upload-Header-Content-Type", AUDIO_MIME_TYPE)
            .post(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val uploadUrl = okHttpClient.newCall(startRequest).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw GeminiApiException(
                    message = "Upload init failed: ${extractErrorMessage(bodyString, response.code)}",
                    httpCode = response.code
                )
            }
            response.header("X-Goog-Upload-URL")
                ?: throw GeminiApiException("Files API did not return an upload URL.")
        }

        val uploadRequest = Request.Builder()
            .url(uploadUrl)
            .header("X-Goog-Upload-Offset", "0")
            .header("X-Goog-Upload-Command", "upload, finalize")
            .post(audioFile.asRequestBody(AUDIO_MIME_TYPE.toMediaType()))
            .build()

        okHttpClient.newCall(uploadRequest).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw GeminiApiException(
                    message = "Audio upload failed: ${extractErrorMessage(bodyString, response.code)}",
                    httpCode = response.code
                )
            }
            val fileObj = JSONObject(bodyString).optJSONObject("file")
                ?: throw GeminiApiException("Files API returned unexpected upload response.")
            val name = fileObj.optString("name")
            val uri = fileObj.optString("uri")
            val state = fileObj.optString("state", "ACTIVE")
            if (name.isBlank() || uri.isBlank()) {
                throw GeminiApiException("Files API response missing file name or uri.")
            }
            return UploadedGeminiFile(name = name, uri = uri, state = state)
        }
    }

    private suspend fun waitUntilFileActive(apiKey: String, fileName: String) {
        val normalized = fileName.removePrefix("/")
        val statusUrl = "${baseUrl.trimEnd('/')}/v1beta/$normalized"
        repeat(MAX_POLL_ATTEMPTS) {
            val request = Request.Builder()
                .url(statusUrl)
                .header(HEADER_API_KEY, apiKey)
                .get()
                .build()

            val state = okHttpClient.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    // Older/fast endpoints may not require waiting if file object is already ready.
                    if (response.code == 404) return
                    throw GeminiApiException(
                        message = "File status check failed: ${extractErrorMessage(bodyString, response.code)}",
                        httpCode = response.code
                    )
                }
                val json = JSONObject(bodyString)
                json.optString("state").ifBlank {
                    json.optJSONObject("file")?.optString("state").orEmpty()
                }
            }

            when (state.uppercase()) {
                "ACTIVE", "" -> return
                "FAILED" -> throw GeminiApiException("Gemini failed while processing the uploaded audio file.")
                else -> delay(POLL_INTERVAL_MS)
            }
        }
        throw GeminiApiException("Timed out waiting for uploaded audio to become ready.")
    }

    private fun deleteRemoteFileQuietly(apiKey: String, fileName: String) {
        try {
            val normalized = fileName.removePrefix("/")
            val deleteRequest = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/v1beta/$normalized")
                .header(HEADER_API_KEY, apiKey)
                .delete()
                .build()
            okHttpClient.newCall(deleteRequest).execute().close()
        } catch (_: Exception) {
            // Cleanup is best-effort; Gemini also expires Files API objects automatically.
        }
    }

    private fun generateContentUrl(model: String): String {
        val encodedModel = URLEncoder.encode(model, Charsets.UTF_8.name())
        return "${baseUrl.trimEnd('/')}/v1beta/models/$encodedModel:generateContent"
    }

    private class NonClosingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
        }

        override fun close() {
            out.flush()
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com"
        const val INLINE_MAX_BYTES = 20L * 1024L * 1024L
        private const val AUDIO_MIME_TYPE = "audio/mp4"
        private const val HEADER_API_KEY = "x-goog-api-key"
        private const val POLL_INTERVAL_MS = 2_000L
        private const val MAX_POLL_ATTEMPTS = 45
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        internal fun parseTranscriptResponse(bodyString: String): String {
            val root = try {
                JSONObject(bodyString)
            } catch (e: Exception) {
                throw GeminiApiException("Invalid JSON response from Gemini API.", cause = e)
            }

            val candidates = root.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason")
                if (!blockReason.isNullOrBlank()) {
                    throw GeminiApiException("Gemini blocked this request ($blockReason).")
                }
                return ""
            }

            val firstCandidate = candidates.optJSONObject(0) ?: return ""
            val parts = firstCandidate.optJSONObject("content")?.optJSONArray("parts") ?: return ""

            val textBuilder = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                // Skip thought parts if any model ever emits them.
                if (part.optBoolean("thought", false)) continue
                val chunk = part.optString("text")
                if (chunk.isNotEmpty()) {
                    textBuilder.append(chunk)
                }
            }
            return textBuilder.toString().trim()
        }

        internal fun extractErrorMessage(bodyString: String, httpCode: Int): String {
            val parsed = try {
                JSONObject(bodyString).optJSONObject("error")?.optString("message")
            } catch (_: Exception) {
                null
            }
            if (!parsed.isNullOrBlank()) {
                return "API error ($httpCode): $parsed"
            }
            return when (httpCode) {
                400 -> "Bad request (400). Check your model ID and audio format."
                401, 403 -> "Authentication failed ($httpCode). Check your Gemini API key."
                404 -> "Model or endpoint not found (404). Verify the model ID in Settings."
                429 -> "Rate limit reached (429). Tap Retry in a moment."
                in 500..599 -> "Gemini server error ($httpCode). Tap Retry shortly."
                else -> "Request failed with HTTP $httpCode."
            }
        }
    }
}
