package com.boostai.reactnative

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import androidx.annotation.FontRes
import com.boostai.reactnative.converters.ConfigConverter
import com.boostai.reactnative.converters.JsonConverter
import com.boostai.reactnative.converters.MessageConverter
import com.boostai.reactnative.events.EventEmitter
import com.facebook.react.bridge.*
import com.facebook.react.module.annotations.ReactModule
import kotlinx.serialization.json.JsonElement
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.Response.APIMessage
import no.boostai.sdk.ChatBackend.Objects.ChatConfig
import no.boostai.sdk.ChatBackend.Objects.CommandResume
import no.boostai.sdk.ChatBackend.Objects.CommandStart
import no.boostai.sdk.ChatBackend.Objects.FeedbackValue
import no.boostai.sdk.ChatBackend.Objects.FileUpload
import no.boostai.sdk.ChatBackend.Objects.File as BoostFile
import no.boostai.sdk.UI.ChatViewActivity
import no.boostai.sdk.UI.Events.BoostUIEvents

/**
 * React Native TurboModule for Boost.ai SDK
 * Bridges ChatBackend singleton to React Native via TurboModule
 */
@ReactModule(name = BoostAIModule.NAME)
class BoostAIModule(reactContext: ReactApplicationContext) :
    NativeBoostAISpec(reactContext),
    ChatBackend.MessageObserver,
    ChatBackend.ConfigObserver,
    ChatBackend.EventObserver {

    private val eventEmitter = EventEmitter(reactContext)
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        const val NAME = "BoostAI"
        // Watchdog for file uploads — the SDK can fail to invoke the upload listener on transport errors.
        private const val FILE_UPLOAD_TIMEOUT_MS = 120_000L
    }

    override fun getName(): String = NAME

    init {
        android.util.Log.d("BoostAIModule", "BoostAIModule initialized - TurboModule NAME: $NAME")
        // Register observers
        ChatBackend.addMessageObserver(this)
        ChatBackend.addConfigObserver(this)
        ChatBackend.addEventObserver(this)
    }

    override fun onCatalystInstanceDestroy() {
        super.onCatalystInstanceDestroy()
        // Clean up observers
        ChatBackend.removeMessageObserver(this)
        ChatBackend.removeConfigObserver(this)
        ChatBackend.removeEventObserver(this)
    }

    // ==================== Observer Implementations ====================

    override fun onMessageReceived(backend: ChatBackend, message: APIMessage) {
        val params = Arguments.createMap()
        params.putMap("message", MessageConverter.toWritableMap(message))
        eventEmitter.sendEvent(EventEmitter.EVENT_MESSAGE_RECEIVED, params)
    }

    override fun onConfigReceived(backend: ChatBackend, config: ChatConfig) {
        val params = Arguments.createMap()
        params.putMap("config", ConfigConverter.toWritableMap(config))
        eventEmitter.sendEvent(EventEmitter.EVENT_CONFIG_RECEIVED, params)
    }

    override fun onBackendEventReceived(backend: ChatBackend, type: String, detail: JsonElement?) {
        val params = Arguments.createMap()
        params.putString("type", type)
        MessageConverter.putJsonValue(params, "detail", detail)
        eventEmitter.sendEvent(EventEmitter.EVENT_BACKEND_EVENT, params)
    }

    override fun onFailure(backend: ChatBackend, error: Exception) {
        val params = Arguments.createMap()
        params.putString("error", error.message ?: "Unknown error")
        error.cause?.message?.let { params.putString("code", it) }
        eventEmitter.sendEvent(EventEmitter.EVENT_ERROR, params)
    }

    // ==================== Initialization & Configuration ====================

    override fun initialize(domain: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.domain = domain
                ChatBackend.onReady(object : ChatBackend.ConfigReadyListener {
                    override fun onReady(config: ChatConfig) {
                        promise.resolve(ConfigConverter.toWritableMap(config))
                    }

                    override fun onFailure(exception: Exception) {
                        promise.reject("INIT_ERROR", exception.message, exception)
                    }
                })
            } catch (e: Exception) {
                promise.reject("INIT_ERROR", e.message, e)
            }
        }
    }

    override fun setCustomConfig(configMap: ReadableMap, promise: Promise) {
        runOnMainThread {
            try {
                val config = ConfigConverter.toKotlinConfig(configMap)
                ChatBackend.customConfig = config
                promise.resolve(null)
            } catch (e: Exception) {
                promise.reject("CONFIG_ERROR", e.message, e)
            }
        }
    }

    override fun getConfig(promise: Promise) {
        runOnMainThread {
            try {
                val config = ChatBackend.config
                promise.resolve(ConfigConverter.toWritableMap(config))
            } catch (e: Exception) {
                promise.reject("CONFIG_ERROR", e.message, e)
            }
        }
    }

    override fun setLanguageCode(languageCode: String) {
        runOnMainThread {
            ChatBackend.languageCode = languageCode
        }
    }

    override fun setUserToken(userToken: String?) {
        runOnMainThread {
            ChatBackend.userToken = userToken
        }
    }

    override fun setConversationId(conversationId: String?) {
        runOnMainThread {
            ChatBackend.conversationId = conversationId
        }
    }

    override fun getConversationId(promise: Promise) {
        runOnMainThread {
            promise.resolve(ChatBackend.conversationId)
        }
    }

    override fun setCertificatePinningEnabled(enabled: Boolean) {
        runOnMainThread {
            ChatBackend.isCertificatePinningEnabled = enabled
        }
    }

    override fun registerFont(name: String, resourceId: Double) {
        ConfigConverter.registerFont(name, resourceId.toInt())
    }

    // ==================== Backend properties ====================

    override fun setCustomPayload(payload: ReadableMap?) {
        runOnMainThread { ChatBackend.customPayload = JsonConverter.readableMapToJson(payload) }
    }

    override fun setFilterValues(values: ReadableArray?) {
        runOnMainThread {
            ChatBackend.filterValues = values?.toArrayList()?.mapNotNull { it as? String }
        }
    }

    override fun setReference(reference: String) {
        runOnMainThread { ChatBackend.reference = reference }
    }

    override fun setVanId(vanId: Double) {
        runOnMainThread { ChatBackend.vanId = vanId.toInt() }
    }

    override fun setSkill(skill: String?) {
        runOnMainThread { ChatBackend.skill = skill }
    }

    override fun setPollInterval(intervalMs: Double) {
        runOnMainThread { ChatBackend.pollInterval = intervalMs.toLong() }
    }

    override fun setClean(clean: Boolean) {
        runOnMainThread { ChatBackend.clean = clean }
    }

    override fun setAllowDeleteConversation(allow: Boolean) {
        runOnMainThread { ChatBackend.allowDeleteConversation = allow }
    }

    override fun setAllowAutomaticResetConversationState(allow: Boolean) {
        runOnMainThread { ChatBackend.allowAutomaticResetConversationState = allow }
    }

    override fun setMaxInputChars(maxChars: Double) {
        runOnMainThread { ChatBackend.maxInputChars = maxChars.toInt() }
    }

    override fun setPrivacyPolicyUrl(url: String) {
        runOnMainThread { ChatBackend.privacyPolicyUrl = url }
    }

    override fun setAcceptLanguageHeader(header: String?) {
        runOnMainThread { ChatBackend.acceptLanguageHeader = header }
    }

    // ==================== Secure chat ====================

    override fun loginEvent(userToken: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.loginEvent(userToken, createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("LOGIN_EVENT_ERROR", e.message, e)
            }
        }
    }

    // ==================== Conversation Control ====================

    override fun start(optionsMap: ReadableMap?, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.start(buildCommandStart(optionsMap), createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("START_ERROR", e.message, e)
            }
        }
    }

    override fun stop(promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.stop(listener = createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("STOP_ERROR", e.message, e)
            }
        }
    }

    override fun resume(optionsMap: ReadableMap?, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.resume(buildCommandResume(optionsMap), createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("RESUME_ERROR", e.message, e)
            }
        }
    }

    override fun delete(promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.delete(listener = createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("DELETE_ERROR", e.message, e)
            }
        }
    }

    override fun resetConversation() {
        runOnMainThread {
            // Match the SDK's own reset (also clears userToken, reference and lastResponse)
            ChatBackend.resetConversationState()
        }
    }

    // ==================== Messaging ====================

    override fun sendMessage(text: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.message(text, createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("SEND_ERROR", e.message, e)
            }
        }
    }

    override fun actionButton(id: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.actionButton(id, createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("ACTION_ERROR", e.message, e)
            }
        }
    }

    override fun urlButton(id: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.urlButton(id, createMessageResponseListener(promise))
                promise.resolve(null)
            } catch (e: Exception) {
                promise.reject("URL_ERROR", e.message, e)
            }
        }
    }

    override fun triggerAction(id: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.triggerAction(id, createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("TRIGGER_ERROR", e.message, e)
            }
        }
    }

    override fun sendSmartReply(value: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.smartReply(value, createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("SMART_REPLY_ERROR", e.message, e)
            }
        }
    }

    override fun sendHumanChatMessage(value: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.humanChatPost(value, createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("HUMAN_CHAT_ERROR", e.message, e)
            }
        }
    }

    override fun clientTyping(value: String, promise: Promise) {
        runOnMainThread {
            try {
                val typing = ChatBackend.clientTyping(value)
                val result = Arguments.createMap()
                result.putInt("length", typing.length)
                result.putInt("maxLength", typing.maxLength)
                promise.resolve(result)
            } catch (e: Exception) {
                promise.reject("TYPING_ERROR", e.message, e)
            }
        }
    }

    // ==================== Feedback ====================

    override fun sendFeedback(id: String, value: Double, promise: Promise) {
        runOnMainThread {
            try {
                val feedbackValue = when (value.toInt()) {
                    1 -> FeedbackValue.POSITIVE
                    -1 -> FeedbackValue.NEGATIVE
                    0 -> FeedbackValue.REMOVE_POSITIVE
                    else -> FeedbackValue.REMOVE_NEGATIVE
                }
                ChatBackend.feedback(id, feedbackValue, createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("FEEDBACK_ERROR", e.message, e)
            }
        }
    }

    override fun sendConversationFeedback(rating: Double, text: String?, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.conversationFeedback(rating.toInt(), text, createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("CONVERSATION_FEEDBACK_ERROR", e.message, e)
            }
        }
    }

    // ==================== Human Chat ====================

    override fun poll(promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.poll(listener = createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("POLL_ERROR", e.message, e)
            }
        }
    }

    override fun pollStop(promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.pollStop(listener = createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("POLL_STOP_ERROR", e.message, e)
            }
        }
    }

    // ==================== File Upload ====================

    /**
     * Upload local files and post them to the conversation.
     *
     * Each entry in [filesArray] describes a local file to upload:
     *   - `uri`      (required) a `content://` or `file://` URI
     *   - `name` / `filename` (optional) display name; resolved from the URI when omitted
     *   - `type` / `mimeType` (optional) MIME type; resolved from the resolver/extension when omitted
     *
     * Flow mirrors the native picker: resolve each URI to a temp file, POST them to the
     * file-upload service ([ChatBackend.uploadFilesToAPI]), then send the returned file
     * references as a FILES message ([ChatBackend.sendFiles]).
     */
    override fun sendFiles(filesArray: ReadableArray, message: String?, promise: Promise) {
        // The headless bridge may not have the endpoint set yet (it is normally applied by
        // ChatViewFragment); fall back to the resolved/custom config.
        val endpoint = ChatBackend.fileUploadServiceEndpointUrl
            ?: ChatBackend.config?.chatPanel?.settings?.fileUploadServiceEndpointUrl
            ?: ChatBackend.customConfig?.chatPanel?.settings?.fileUploadServiceEndpointUrl
        if (endpoint.isNullOrBlank()) {
            promise.reject("FILE_ERROR", "No file upload endpoint configured (fileUploadServiceEndpointUrl)")
            return
        }
        if (filesArray.size() == 0) {
            promise.reject("FILE_ERROR", "No files provided")
            return
        }
        ChatBackend.fileUploadServiceEndpointUrl = endpoint
        val fileExpirationSeconds = ChatBackend.config?.chatPanel?.settings?.fileExpirationSeconds

        // Read the ReadableArray synchronously (must be consumed before returning), keeping only
        // plain values; the slower URI resolution + file copy happens off the main thread below.
        val raw = try {
            (0 until filesArray.size()).map { i ->
                val map = filesArray.getMap(i)
                    ?: throw IllegalArgumentException("File entry $i is not an object")
                val uri = map.getString("uri")
                    ?: throw IllegalArgumentException("File entry $i is missing 'uri'")
                val name = if (map.hasKey("name")) map.getString("name")
                    else if (map.hasKey("filename")) map.getString("filename") else null
                val type = if (map.hasKey("type")) map.getString("type")
                    else if (map.hasKey("mimeType")) map.getString("mimeType") else null
                Triple(uri, name, type)
            }
        } catch (e: Exception) {
            promise.reject("FILE_ERROR", e.message, e)
            return
        }

        // Settle the promise at most once, with a watchdog. The SDK's uploadFilesToAPI only invokes
        // the listener on an HTTP error response — on a transport-level IOException it calls
        // publishResponse(null, e) instead, so neither listener callback fires. Without the watchdog
        // the JS promise would hang forever and the cached temp files would leak.
        val tempFiles = java.util.concurrent.CopyOnWriteArrayList<java.io.File>()
        val settled = java.util.concurrent.atomic.AtomicBoolean(false)
        fun cleanup() = tempFiles.forEach { runCatching { it.delete() } }
        val timeoutRunnable = Runnable {
            if (settled.compareAndSet(false, true)) {
                cleanup()
                promise.reject("FILE_UPLOAD_TIMEOUT", "File upload timed out")
            }
        }
        fun resolveOnce(value: Any?) {
            mainHandler.removeCallbacks(timeoutRunnable)
            if (settled.compareAndSet(false, true)) { cleanup(); promise.resolve(value) }
        }
        fun rejectOnce(code: String, msg: String?, e: Throwable?) {
            mainHandler.removeCallbacks(timeoutRunnable)
            if (settled.compareAndSet(false, true)) { cleanup(); promise.reject(code, msg, e) }
        }
        mainHandler.postDelayed(timeoutRunnable, FILE_UPLOAD_TIMEOUT_MS)

        Thread {
            try {
                val uploads = raw.map { (uriStr, providedName, providedType) ->
                    val uri = Uri.parse(uriStr)
                    val name = resolveFileName(uri, providedName)
                    val mimeType = resolveMimeType(uri, providedType, name)
                    val temp = copyUriToCache(uri, name)
                    tempFiles.add(temp)
                    FileUpload(temp, name, mimeType)
                }

                ChatBackend.uploadFilesToAPI(uploads, fileExpirationSeconds, object : ChatBackend.APIFileUploadResponseListener {
                    override fun onResponse(files: List<BoostFile>) {
                        runOnMainThread {
                            ChatBackend.sendFiles(files, message, object : ChatBackend.APIMessageResponseListener {
                                override fun onResponse(apiMessage: APIMessage) {
                                    resolveOnce(MessageConverter.toWritableMap(apiMessage))
                                }

                                override fun onFailure(exception: Exception) {
                                    rejectOnce("FILE_SEND_ERROR", exception.message, exception)
                                }
                            })
                        }
                    }

                    override fun onFailure(exception: Exception) {
                        rejectOnce("FILE_UPLOAD_ERROR", exception.message, exception)
                    }
                })
            } catch (e: Exception) {
                rejectOnce("FILE_ERROR", e.message, e)
            }
        }.start()
    }

    private fun resolveFileName(uri: Uri, provided: String?): String {
        if (!provided.isNullOrBlank()) return provided
        if (uri.scheme == "content") {
            reactApplicationContext.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx)?.let { return it }
                    }
                }
        }
        return uri.lastPathSegment ?: "file"
    }

    private fun resolveMimeType(uri: Uri, provided: String?, name: String): String {
        if (!provided.isNullOrBlank()) return provided
        reactApplicationContext.contentResolver.getType(uri)?.let { return it }
        return when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "pdf" -> "application/pdf"
            "txt" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    private fun copyUriToCache(uri: Uri, filename: String): java.io.File {
        val resolver = reactApplicationContext.contentResolver
        val input = resolver.openInputStream(uri)
            ?: throw java.io.IOException("Cannot open file: $uri")
        val outFile = java.io.File(reactApplicationContext.cacheDir, "upload_${System.currentTimeMillis()}_$filename")
        input.use { inp -> java.io.FileOutputStream(outFile).use { out -> inp.copyTo(out) } }
        return outFile
    }

    // ==================== Download ====================

    override fun downloadConversation(userToken: String?, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.download(userToken, createMessageResponseListener(promise))
            } catch (e: Exception) {
                promise.reject("DOWNLOAD_ERROR", e.message, e)
            }
        }
    }

    // ==================== State Management ====================

    override fun getMessages(promise: Promise) {
        runOnMainThread {
            try {
                val messages = ChatBackend.messages
                promise.resolve(MessageConverter.toWritableArray(messages))
            } catch (e: Exception) {
                promise.reject("MESSAGES_ERROR", e.message, e)
            }
        }
    }

    // ==================== UI ====================

    override fun openChatModal(customConfig: ReadableMap?) {
        runOnMainThread {
            val activity = reactApplicationContext.currentActivity ?: return@runOnMainThread

            try {
                val intent = Intent(activity, ChatViewActivity::class.java).apply {
                    putExtra(ChatViewActivity.IS_DIALOG, true)
                    customConfig?.let {
                        val config = ConfigConverter.toKotlinConfig(it)
                        putExtra(ChatViewActivity.CUSTOM_CONFIG, config)
                    }
                }

                activity.startActivity(intent)

                // Emit UI event
                BoostUIEvents.notifyObservers(BoostUIEvents.Event.chatPanelOpened, null)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    // ==================== Helper Methods ====================

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    private fun createMessageResponseListener(promise: Promise): ChatBackend.APIMessageResponseListener {
        return object : ChatBackend.APIMessageResponseListener {
            override fun onResponse(apiMessage: APIMessage) {
                promise.resolve(MessageConverter.toWritableMap(apiMessage))
            }

            override fun onFailure(exception: Exception) {
                // Some SDK failures (e.g. poll outside human chat) carry no message; fall back to
                // the exception type so the JS rejection is never empty.
                val message = exception.message?.takeIf { it.isNotBlank() }
                    ?: exception.javaClass.simpleName
                promise.reject("API_ERROR", message, exception)
            }
        }
    }

    /**
     * Build a [CommandStart] from the JS `start(options)` object. Returns null when no options are
     * given (preserving the default welcome-message behaviour). `filterValues` is a ChatBackend
     * property rather than a START field, so it is applied directly.
     */
    private fun buildCommandStart(opt: ReadableMap?): CommandStart? {
        if (opt == null) return null
        if (opt.hasKey("filterValues")) {
            ChatBackend.filterValues = opt.getArray("filterValues")?.toArrayList()?.mapNotNull { it as? String }
        }
        return CommandStart(
            userToken = opt.getStringOrNull("userToken"),
            language = opt.getStringOrNull("language"),
            contextIntentId = opt.getIntOrNull("contextIntentId"),
            triggerAction = opt.getIntOrNull("triggerAction"),
            authTriggerAction = opt.getIntOrNull("authTriggerAction"),
            skill = opt.getStringOrNull("skill"),
            clean = opt.getBooleanOrNull("clean"),
            customPayload = JsonConverter.readableMapToJson(opt.getMapOrNull("customPayload")),
            preferredClientLanguages = opt.getArrayOrNull("preferredClientLanguages")
                ?.toArrayList()?.mapNotNull { it as? String },
            skipWelcomeMessage = opt.getBooleanOrNull("skipWelcomeMessage")
        )
    }

    /** Build a [CommandResume] from the JS `resume(options)` object, or null when none given. */
    private fun buildCommandResume(opt: ReadableMap?): CommandResume? {
        if (opt == null) return null
        return CommandResume(
            conversationId = opt.getStringOrNull("conversationId"),
            userToken = opt.getStringOrNull("userToken"),
            customPayload = JsonConverter.readableMapToJson(opt.getMapOrNull("customPayload")),
            skill = opt.getStringOrNull("skill"),
            language = opt.getStringOrNull("language")
        )
    }

    private fun ReadableMap.getStringOrNull(key: String): String? =
        if (hasKey(key) && !isNull(key)) getString(key) else null

    private fun ReadableMap.getIntOrNull(key: String): Int? =
        if (hasKey(key) && !isNull(key)) getInt(key) else null

    private fun ReadableMap.getBooleanOrNull(key: String): Boolean? =
        if (hasKey(key) && !isNull(key)) getBoolean(key) else null

    private fun ReadableMap.getMapOrNull(key: String): ReadableMap? =
        if (hasKey(key) && !isNull(key)) getMap(key) else null

    private fun ReadableMap.getArrayOrNull(key: String): ReadableArray? =
        if (hasKey(key) && !isNull(key)) getArray(key) else null
}
