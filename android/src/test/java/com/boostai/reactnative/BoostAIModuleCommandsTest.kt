// Robolectric (BoostAIModule creates Handler(Looper.getMainLooper()); the test thread IS the main looper
// thread, so runOnMainThread runs synchronously, and ChatBackend.publishResponse posts to it). The
// ReactApplicationContext, Promise and JS event emitter are MockK mocks; ChatBackend is the real SDK
// singleton wrapped with mockkObject so nothing reaches the network.
//
// Contract (same as iOS):
//   sendMessage — a text longer than ChatBackend.maxInputChars is not sent: rejects SEND_ERROR
//     "Too many characters in message" and publishes the error to the SDK's observers (→ one onError
//     BACKEND_ERROR); a text of exactly maxInputChars is sent;
//   sendFiles — endpoint = first non-blank of ChatBackend / server config / custom config (trimmed);
//     fileExpirationSeconds = server config, else custom config; both are resolved (and the endpoint is
//     set) on the main thread, also when called from the JS thread;
//   void methods — wrong-type options never throw out of the method (that would crash the app):
//     wrong types are ignored (iOS `as? T`), anything else is caught and logged; openChatModal's
//     invalid customConfig → onError CONFIG_ERROR and the chat still opens.
package com.boostai.reactnative

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.os.Looper
import com.boostai.reactnative.events.EventEmitter
import com.boostai.reactnative.panels.UrlHandling
import com.boostai.reactnative.testutil.jsArray
import com.boostai.reactnative.testutil.jsMap
import com.boostai.reactnative.testutil.stubArgumentsWithJavaOnly
import com.boostai.reactnative.testutil.toPlain
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.modules.core.DeviceEventManagerModule.RCTDeviceEventEmitter
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.ChatConfig
import no.boostai.sdk.ChatBackend.Objects.ChatPanel
import no.boostai.sdk.ChatBackend.Objects.Settings
import no.boostai.sdk.UI.ChatViewActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BoostAIModuleCommandsTest {

    private val emitted = mutableListOf<Pair<String, Map<String, Any?>?>>()
    private lateinit var context: ReactApplicationContext
    private lateinit var module: BoostAIModule
    private val savedMaxInputChars = ChatBackend.maxInputChars

    @Before
    fun setUp() {
        stubArgumentsWithJavaOnly()
        mockkObject(ChatBackend)
        val jsEmitter = mockk<RCTDeviceEventEmitter>()
        every { jsEmitter.emit(any(), any()) } answers {
            emitted += firstArg<String>() to (secondArg<Any?>() as ReadableMap?)?.toPlain()
        }
        context = mockk(relaxed = true)
        every { context.hasActiveReactInstance() } returns true
        every { context.getJSModule(RCTDeviceEventEmitter::class.java) } returns jsEmitter
        module = BoostAIModule(context)
    }

    @After
    fun tearDown() {
        module.invalidate()
        unmockkAll()
        ChatBackend.maxInputChars = savedMaxInputChars
        ChatBackend.customConfig = null
        ChatBackend.config = null
        ChatBackend.fileUploadServiceEndpointUrl = null
    }

    private fun idleMainLooper() = shadowOf(Looper.getMainLooper()).idle()

    private fun events(name: String) = emitted.filter { it.first == name }.map { it.second }

    // ---------- sendMessage ----------

    @Test
    fun sendMessage_overMaxInputChars_rejectsLocally_andReportsOneOnError() {
        every { ChatBackend.message(any(), any()) } returns Unit
        ChatBackend.maxInputChars = 5
        val promise = mockk<Promise>(relaxed = true)

        module.sendMessage("123456", promise)
        idleMainLooper()

        verify(exactly = 0) { ChatBackend.message(any(), any()) }
        verify { promise.reject("SEND_ERROR", "Too many characters in message", any<Throwable>()) }
        assertEquals(
            listOf(mapOf("error" to "Too many characters in message", "code" to "BACKEND_ERROR")),
            events(EventEmitter.EVENT_ERROR),
        )
    }

    @Test
    fun sendMessage_atMaxInputChars_isSent() {
        every { ChatBackend.message(any(), any()) } returns Unit
        ChatBackend.maxInputChars = 5
        val promise = mockk<Promise>(relaxed = true)

        module.sendMessage("12345", promise)
        idleMainLooper()

        verify(exactly = 1) { ChatBackend.message("12345", any()) }
        verify(exactly = 0) { promise.reject(any<String>(), any<String>(), any<Throwable>()) }
        assertTrue(events(EventEmitter.EVENT_ERROR).isEmpty())
    }

    // ---------- sendFiles ----------

    @Test
    fun firstNonBlank_skipsNullAndBlank_andTrims() {
        assertEquals("https://up", BoostAIModule.firstNonBlank(null, "  ", " https://up ", "https://other"))
        assertNull(BoostAIModule.firstNonBlank(null, "", " "))
    }

    @Test
    fun sendFiles_blankBackendEndpoint_fallsBackToTheCustomConfig_withItsFileExpiration() {
        ChatBackend.fileUploadServiceEndpointUrl = "  "
        ChatBackend.config = null
        ChatBackend.customConfig = ChatConfig(
            chatPanel = ChatPanel(settings = Settings(fileUploadServiceEndpointUrl = " https://upload.example/ ", fileExpirationSeconds = 120))
        )
        val resolver = mockk<ContentResolver>(relaxed = true)
        every { resolver.openInputStream(any()) } answers { ByteArrayInputStream("hello".toByteArray()) }
        every { context.contentResolver } returns resolver
        every { context.cacheDir } returns Files.createTempDirectory("boostai-test").toFile()

        val uploaded = CountDownLatch(1)
        var expiration: Int? = null
        every { ChatBackend.uploadFilesToAPI(any(), any(), any()) } answers {
            expiration = secondArg()
            uploaded.countDown()
        }

        module.sendFiles(jsArray(mapOf("uri" to "file:///tmp/a.txt", "name" to "a.txt", "type" to "text/plain")), null, mockk(relaxed = true))

        assertTrue("upload started", uploaded.await(5, TimeUnit.SECONDS))
        assertEquals("https://upload.example/", ChatBackend.fileUploadServiceEndpointUrl)
        assertEquals(120, expiration)
    }

    @Test
    fun sendFiles_noNonBlankEndpoint_rejectsFileError() {
        ChatBackend.fileUploadServiceEndpointUrl = " "
        ChatBackend.customConfig = ChatConfig(chatPanel = ChatPanel(settings = Settings(fileUploadServiceEndpointUrl = "")))
        val promise = mockk<Promise>(relaxed = true)

        module.sendFiles(jsArray(mapOf("uri" to "file:///tmp/a.txt")), null, promise)

        verify { promise.reject("FILE_ERROR", "No file upload endpoint configured (fileUploadServiceEndpointUrl)") }
    }

    @Test
    fun sendFiles_fromAnotherThread_resolvesTheConfigOnTheMainThread() {
        ChatBackend.fileUploadServiceEndpointUrl = null
        ChatBackend.customConfig = ChatConfig(
            chatPanel = ChatPanel(settings = Settings(fileUploadServiceEndpointUrl = "https://upload.example/", fileExpirationSeconds = 60))
        )
        val mainThread = Looper.getMainLooper().thread
        val configReads = java.util.Collections.synchronizedList(mutableListOf<Thread>())
        every { ChatBackend.config } answers { configReads += Thread.currentThread(); callOriginal() }
        every { ChatBackend.customConfig } answers { configReads += Thread.currentThread(); callOriginal() }
        every { ChatBackend.fileUploadServiceEndpointUrl } answers { configReads += Thread.currentThread(); callOriginal() }
        val resolver = mockk<ContentResolver>(relaxed = true)
        every { resolver.openInputStream(any()) } answers { ByteArrayInputStream("hello".toByteArray()) }
        every { context.contentResolver } returns resolver
        every { context.cacheDir } returns Files.createTempDirectory("boostai-test").toFile()
        val uploaded = CountDownLatch(1)
        var expiration: Int? = null
        every { ChatBackend.uploadFilesToAPI(any(), any(), any()) } answers {
            expiration = secondArg()
            uploaded.countDown()
        }

        // The JS thread
        val js = Thread {
            module.sendFiles(jsArray(mapOf("uri" to "file:///tmp/a.txt", "name" to "a.txt")), null, mockk(relaxed = true))
        }
        js.start()
        js.join(5_000)

        assertTrue("nothing read off the main thread", configReads.isEmpty())
        assertNull(ChatBackend.fileUploadServiceEndpointUrl)
        configReads.clear()

        idleMainLooper()
        assertTrue("upload started", uploaded.await(5, TimeUnit.SECONDS))
        assertEquals("https://upload.example/", ChatBackend.fileUploadServiceEndpointUrl)
        assertEquals(60, expiration)
        assertTrue(configReads.isNotEmpty())
        assertTrue("config read on the main thread only", configReads.all { it === mainThread })
    }

    @Test
    fun sendFiles_fromAnotherThread_withoutEndpoint_rejectsOnTheMainThread() {
        ChatBackend.fileUploadServiceEndpointUrl = null
        val promise = mockk<Promise>(relaxed = true)
        val js = Thread { module.sendFiles(jsArray(mapOf("uri" to "file:///tmp/a.txt")), null, promise) }
        js.start()
        js.join(5_000)
        verify(exactly = 0) { promise.reject(any<String>(), any<String>()) }

        idleMainLooper()
        verify(exactly = 1) { promise.reject("FILE_ERROR", "No file upload endpoint configured (fileUploadServiceEndpointUrl)") }
    }

    @Test
    fun sendFiles_invalidEntry_rejectsFileError() {
        ChatBackend.fileUploadServiceEndpointUrl = "https://upload.example/"
        val promise = mockk<Promise>(relaxed = true)

        module.sendFiles(jsArray(mapOf("name" to "no-uri.txt")), null, promise)

        verify { promise.reject("FILE_ERROR", any<String>(), any<Throwable>()) }
        verify(exactly = 0) { ChatBackend.uploadFilesToAPI(any(), any(), any()) }
    }

    // ---------- void methods never throw ----------

    @Test
    fun openChatModal_wrongTypeOptions_opensWithTheDefaults() {
        val activity = mockk<Activity>(relaxed = true)
        val intent = slot<Intent>()
        every { activity.startActivity(capture(intent)) } returns Unit
        every { context.currentActivity } returns activity

        module.openChatModal(null, jsMap("isDialog" to "no", "startConversationOnLoad" to 0))

        assertTrue(intent.captured.getBooleanExtra(ChatViewActivity.IS_DIALOG, false))
        assertEquals(listOf(mapOf("event" to "chatPanelOpened")), events(EventEmitter.EVENT_UI_EVENT))
    }

    @Test
    fun openChatModal_invalidConfig_reportsConfigError_andStillOpens() {
        val activity = mockk<Activity>(relaxed = true)
        every { context.currentActivity } returns activity

        module.openChatModal(jsMap("chatPanel" to "not an object"), null)

        verify(exactly = 1) { activity.startActivity(any()) }
        assertEquals(listOf("CONFIG_ERROR"), events(EventEmitter.EVENT_ERROR).map { it?.get("code") })
    }

    @Test
    fun voidMethods_withWrongTypesOrThrowingInput_doNotThrow() {
        val throwing = mockk<ReadableMap>()
        every { throwing.toHashMap() } throws ClassCastException("bad map")
        every { throwing.hasKey(any()) } throws ClassCastException("bad map")

        module.startPanelConversation(jsMap("userToken" to 5, "customPayload" to "x"))
        module.startPanelConversation(throwing)
        module.setUrlHandling(jsMap("interceptPatterns" to "not a list"))
        module.setUrlHandling(throwing)
        module.setElementRenderer(jsMap("componentName" to 5))
        module.setElementRenderer(throwing)
        module.openChatModal(throwing, throwing)
        module.setCustomPayload(throwing)
        idleMainLooper()

        // Nothing was intercepted by the malformed configs
        assertTrue(UrlHandling.shouldOpen("https://vg.no/"))
    }
}
