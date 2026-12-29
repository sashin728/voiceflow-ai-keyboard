package com.voiceflow.keyboard

import com.voiceflow.keyboard.updater.UpdateCheckResult
import com.voiceflow.keyboard.updater.UpdateChecker
import com.voiceflow.keyboard.updater.UpdatePolicy
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class UpdateCheckerTest {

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
    fun versionComparisonAndNotificationDedupeWorkCorrectly() {
        assertTrue(UpdatePolicy.isUpdateAvailable(remoteVersionCode = 107, currentVersionCode = 106))
        assertFalse(UpdatePolicy.isUpdateAvailable(remoteVersionCode = 106, currentVersionCode = 106))
        assertFalse(UpdatePolicy.isUpdateAvailable(remoteVersionCode = 105, currentVersionCode = 106))

        // First time seeing v107 -> notify once.
        assertTrue(UpdatePolicy.shouldNotify(remoteVersionCode = 107, currentVersionCode = 106, lastNotifiedVersionCode = 0))
        // Already notified for v107 -> never spam.
        assertFalse(UpdatePolicy.shouldNotify(remoteVersionCode = 107, currentVersionCode = 106, lastNotifiedVersionCode = 107))
        // Newer release v108 arrives -> notify once again.
        assertTrue(UpdatePolicy.shouldNotify(remoteVersionCode = 108, currentVersionCode = 106, lastNotifiedVersionCode = 107))
        // Already installed v108 -> never notify.
        assertFalse(UpdatePolicy.shouldNotify(remoteVersionCode = 108, currentVersionCode = 108, lastNotifiedVersionCode = 0))
    }

    @Test
    fun keyboardPillDismissalAppliesPerVersionCode() {
        assertTrue(UpdatePolicy.shouldShowKeyboardPill(107, 106, dismissedVersionCode = 0))
        assertFalse(UpdatePolicy.shouldShowKeyboardPill(107, 106, dismissedVersionCode = 107))
        assertTrue(UpdatePolicy.shouldShowKeyboardPill(108, 106, dismissedVersionCode = 107))
        assertFalse(UpdatePolicy.shouldShowKeyboardPill(106, 106, dismissedVersionCode = 0))
    }

    @Test
    fun throttleRespectsIntervalAndIgnoresUnsetOrNegativeElapsed() {
        val now = 10_000_000L
        assertFalse(UpdatePolicy.shouldThrottleCheck(lastCheckedAtMs = 0L, nowMs = now, minIntervalMs = 60_000L))
        assertTrue(UpdatePolicy.shouldThrottleCheck(lastCheckedAtMs = now - 30_000L, nowMs = now, minIntervalMs = 60_000L))
        assertFalse(UpdatePolicy.shouldThrottleCheck(lastCheckedAtMs = now - 60_000L, nowMs = now, minIntervalMs = 60_000L))
        assertFalse(UpdatePolicy.shouldThrottleCheck(lastCheckedAtMs = now + 5_000L, nowMs = now, minIntervalMs = 60_000L))
    }

    @Test
    fun parseVersionJsonValidatesHttpsUrlAndRequiredFields() {
        val valid = UpdatePolicy.parseVersionJson(
            """{"versionCode":107,"versionName":"1.7","downloadUrl":"https://github.com/sashin728/voiceflow-ai-keyboard/releases/latest/download/VaaniFlow.apk","changelog":"Auto-updater release"}"""
        )
        assertNotNull(valid)
        assertEquals(107, valid!!.versionCode)
        assertEquals("1.7", valid.versionName)
        assertEquals("Auto-updater release", valid.changelog)

        // Blank changelog gets friendly default.
        val noChangelog = UpdatePolicy.parseVersionJson(
            """{"versionCode":107,"versionName":"1.7","downloadUrl":"https://example.com/VaaniFlow.apk","changelog":""}"""
        )
        assertEquals("Bug fixes and improvements.", noChangelog!!.changelog)

        // Reject insecure http:// URLs, missing fields, and malformed JSON.
        assertNull(UpdatePolicy.parseVersionJson("""{"versionCode":107,"versionName":"1.7","downloadUrl":"http://example.com/app.apk"}"""))
        assertNull(UpdatePolicy.parseVersionJson("""{"versionCode":0,"versionName":"1.7","downloadUrl":"https://example.com/app.apk"}"""))
        assertNull(UpdatePolicy.parseVersionJson("""{"versionCode":107,"versionName":"","downloadUrl":"https://example.com/app.apk"}"""))
        assertNull(UpdatePolicy.parseVersionJson("not-json"))
    }

    @Test
    fun checkForUpdateReturnsAvailableUpToDateAndErrorStates() = runTest {
        val checker = UpdateChecker(versionUrl = server.url("/version.json").toString())

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"versionCode":110,"versionName":"1.10","downloadUrl":"https://example.com/VaaniFlow.apk","changelog":"Faster typing"}"""
            )
        )
        val avail = checker.checkForUpdate(currentVersionCode = 106)
        assertTrue(avail is UpdateCheckResult.Available)
        assertEquals("1.10", (avail as UpdateCheckResult.Available).info.versionName)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"versionCode":106,"versionName":"1.6","downloadUrl":"https://example.com/VaaniFlow.apk","changelog":"Same"}"""
            )
        )
        assertTrue(checker.checkForUpdate(currentVersionCode = 106) is UpdateCheckResult.UpToDate)

        server.enqueue(MockResponse().setResponseCode(404))
        assertTrue(checker.checkForUpdate(currentVersionCode = 106) is UpdateCheckResult.Error)

        server.enqueue(MockResponse().setResponseCode(200).setBody("{bad json"))
        assertTrue(checker.checkForUpdate(currentVersionCode = 106) is UpdateCheckResult.Error)
    }
}
