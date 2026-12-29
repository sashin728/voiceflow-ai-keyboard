package com.voiceflow.keyboard

import com.voiceflow.keyboard.data.gemini.GeminiApiClient
import com.voiceflow.keyboard.data.gemini.GeminiApiException
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

class GeminiApiClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun inlineUploadSendsValidJsonWithoutDeprecatedSamplingParams() = runTest {
        val sampleBytes = "fake-m4a-audio-bytes-12345".toByteArray()
        val audioFile = tempFolder.newFile("sample.m4a").apply { writeBytes(sampleBytes) }

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"candidates":[{"content":{"parts":[{"text":"Kal subah 10 baje milte hain."}]}}]}""")
        )

        val client = GeminiApiClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            inlineThresholdBytes = 1024L
        )

        val result = client.transcribeAudio(
            apiKey = "test-api-key",
            model = "gemini-3.5-flash-lite",
            audioFile = audioFile,
            targetLanguage = "Hinglish",
            tone = "Clean"
        )

        assertFalse(result.usedFilesApi)
        assertEquals("Kal subah 10 baje milte hain.", result.text)

        val recorded = server.takeRequest()
        assertEquals("/v1beta/models/gemini-3.5-flash-lite:generateContent", recorded.path)
        assertEquals("test-api-key", recorded.getHeader("x-goog-api-key"))

        val bodyJson = JSONObject(recorded.body.readUtf8())
        assertFalse("Must not send generationConfig with deprecated sampling params", bodyJson.has("generationConfig"))
        assertFalse(bodyJson.has("temperature"))
        assertFalse(bodyJson.has("top_p"))
        assertFalse(bodyJson.has("top_k"))

        val inlineData = bodyJson
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(1)
            .getJSONObject("inline_data")
        assertEquals("audio/mp4", inlineData.getString("mime_type"))
        val decoded = Base64.getDecoder().decode(inlineData.getString("data"))
        assertEquals("fake-m4a-audio-bytes-12345", String(decoded))
    }

    @Test
    fun largeFileUsesResumableFilesApiAndDeletesRemoteFileAfterSuccess() = runTest {
        val audioFile = tempFolder.newFile("large.m4a").apply { writeBytes(ByteArray(2048) { 42 }) }
        val uploadEndpoint = server.url("/upload-session/abc").toString()

        // 1. Start resumable upload
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("X-Goog-Upload-URL", uploadEndpoint)
        )
        // 2. Finalize binary upload
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"file":{"name":"files/test123","uri":"https://example.invalid/files/test123","state":"ACTIVE"}}""")
        )
        // 3. Poll status -> ACTIVE
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"name":"files/test123","state":"ACTIVE"}""")
        )
        // 4. generateContent with file_data
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"candidates":[{"content":{"parts":[{"text":"Long recording transcribed cleanly."}]}}]}""")
        )
        // 5. Delete remote file
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        val client = GeminiApiClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            inlineThresholdBytes = 512L
        )

        val result = client.transcribeAudio(
            apiKey = "secret-key",
            model = "gemini-3.8-flash",
            audioFile = audioFile,
            targetLanguage = "English",
            tone = "Formal"
        )

        assertTrue(result.usedFilesApi)
        assertEquals("Long recording transcribed cleanly.", result.text)

        val r1 = server.takeRequest()
        assertEquals("/upload/v1beta/files", r1.path)
        assertEquals("resumable", r1.getHeader("X-Goog-Upload-Protocol"))
        assertEquals("start", r1.getHeader("X-Goog-Upload-Command"))

        val r2 = server.takeRequest()
        assertEquals("/upload-session/abc", r2.path)
        assertEquals("upload, finalize", r2.getHeader("X-Goog-Upload-Command"))
        assertEquals(2048L, r2.bodySize)

        val r3 = server.takeRequest()
        assertEquals("GET", r3.method)
        assertEquals("/v1beta/files/test123", r3.path)

        val r4 = server.takeRequest()
        assertEquals("/v1beta/models/gemini-3.8-flash:generateContent", r4.path)
        val genJson = JSONObject(r4.body.readUtf8())
        assertFalse(genJson.has("temperature"))
        val fileData = genJson
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(1)
            .getJSONObject("file_data")
        assertEquals("https://example.invalid/files/test123", fileData.getString("file_uri"))
        assertEquals("audio/mp4", fileData.getString("mime_type"))

        val r5 = server.takeRequest()
        assertEquals("DELETE", r5.method)
        assertEquals("/v1beta/files/test123", r5.path)
    }

    @Test(expected = GeminiApiException::class)
    fun apiErrorThrowsReadableGeminiApiException() = runTest {
        val audioFile = tempFolder.newFile("err.m4a").apply { writeBytes("data".toByteArray()) }
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"error":{"message":"API key not valid."}}""")
        )

        val client = GeminiApiClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            inlineThresholdBytes = 1024L
        )
        client.transcribeAudio("bad-key", "gemini-3.5-flash-lite", audioFile, "Hinglish", "Clean")
    }

    @Test
    fun whisperBoostFlagIncludesSoftSpeechPromptInRequest() = runTest {
        val audioFile = tempFolder.newFile("whisper.m4a").apply { writeBytes("soft-audio".toByteArray()) }
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"candidates":[{"content":{"parts":[{"text":"dheere bolo"}]}}]}""")
        )

        val client = GeminiApiClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            inlineThresholdBytes = 1024L
        )
        val result = client.transcribeAudio(
            apiKey = "key",
            model = "gemini-3.5-flash-lite",
            audioFile = audioFile,
            targetLanguage = "Hinglish",
            tone = "Clean",
            whisperBoostUsed = true
        )
        assertEquals("dheere bolo", result.text)
        val recordedBody = server.takeRequest().body.readUtf8()
        assertTrue(recordedBody.contains("speaking very softly or whispering"))
    }

    @Test
    fun summarizeMeetingAudioReturnsStructuredNotes() = runTest {
        val audioFile = tempFolder.newFile("meeting.m4a").apply { writeBytes("meeting-audio".toByteArray()) }
        val responseJson = """{"candidates":[{"content":{"parts":[{"text":"{\"title\":\"Weekly Sync\",\"summary\":\"Aligned on launch.\",\"key_points\":[\"APK ready\"],\"action_items\":[\"Publish release\"],\"transcript\":\"Launch is ready.\"}"}]}}]}"""
        server.enqueue(MockResponse().setResponseCode(200).setBody(responseJson))

        val client = GeminiApiClient(
            baseUrl = server.url("/").toString().trimEnd('/'),
            inlineThresholdBytes = 1024L
        )
        val notes = client.summarizeMeetingAudio(
            apiKey = "key",
            model = "gemini-3.5-flash-lite",
            audioFile = audioFile,
            targetLanguage = "Hinglish",
            whisperBoostUsed = false
        )
        assertEquals("Weekly Sync", notes.title)
        assertEquals("Aligned on launch.", notes.summary)
        assertEquals(listOf("APK ready"), notes.keyPoints)
        assertEquals(listOf("Publish release"), notes.actionItems)
        assertEquals("Launch is ready.", notes.transcript)

        val requestJson = JSONObject(server.takeRequest().body.readUtf8())
        assertFalse(requestJson.has("temperature"))
        assertFalse(requestJson.has("top_p"))
        assertFalse(requestJson.has("top_k"))
    }

    @Test
    fun translateTextSendsStrictLockWithoutDeprecatedSamplingParams() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"candidates":[{"content":{"parts":[{"text":"  तुम्ही आत्ता कुठे आहात?  "}]}}]}""")
        )

        val client = GeminiApiClient(
            baseUrl = server.url("/").toString().trimEnd('/')
        )
        val translated = client.translateText(
            apiKey = "test-translate-key",
            model = "gemini-3.5-flash-lite",
            sourceText = "aap abhi kahan ho",
            targetLanguage = "Marathi",
            tone = "Clean"
        )
        assertEquals("तुम्ही आत्ता कुठे आहात?", translated)

        val recorded = server.takeRequest()
        assertEquals("/v1beta/models/gemini-3.5-flash-lite:generateContent", recorded.path)
        assertEquals("test-translate-key", recorded.getHeader("x-goog-api-key"))

        val bodyJson = JSONObject(recorded.body.readUtf8())
        assertFalse(bodyJson.has("generationConfig"))
        assertFalse(bodyJson.has("temperature"))
        assertFalse(bodyJson.has("top_p"))
        assertFalse(bodyJson.has("top_k"))

        val systemText = bodyJson
            .getJSONObject("system_instruction")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertTrue(systemText.contains("100% Marathi written strictly in Devanagari script"))
        assertTrue(systemText.contains("NEVER output English words"))

        val userText = bodyJson
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertTrue(userText.contains("aap abhi kahan ho"))
    }
}
