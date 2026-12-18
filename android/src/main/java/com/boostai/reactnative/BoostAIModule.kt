package com.boostai.reactnative

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Log
import com.boostai.reactnative.converters.ConfigConverter
import com.boostai.reactnative.converters.JsonConverter
import com.boostai.reactnative.converters.MessageConverter
import com.boostai.reactnative.elements.ElementRenderer
import com.boostai.reactnative.elements.ElementRendererConfig
import com.boostai.reactnative.events.EventEmitter
import com.boostai.reactnative.panels.ChatActivityHooks
import com.boostai.reactnative.panels.PanelStarts
import com.boostai.reactnative.panels.UrlHandling
import com.boostai.reactnative.panels.UrlHandlingConfig
import com.facebook.react.bridge.*
import com.facebook.react.module.annotations.ReactModule
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import no.boostai.sdk.ChatBackend.ChatBackend
import no.boostai.sdk.ChatBackend.Objects.Response.APIMessage
import no.boostai.sdk.ChatBackend.Objects.ChatConfig
import no.boostai.sdk.ChatBackend.Objects.CommandResume
import no.boostai.sdk.ChatBackend.Objects.CommandStart
import no.boostai.sdk.ChatBackend.Objects.FeedbackValue
import no.boostai.sdk.ChatBackend.Objects.FileUpload
import no.boostai.sdk.ChatBackend.Objects.File as BoostFile
import no.boostai.sdk.ChatBackend.Objects.Response.SDKException
import no.boostai.sdk.ChatBackend.Objects.Response.SDKSerializationException
import no.boostai.sdk.UI.Events.BoostUIEvents
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * React Native TurboModule for Boost.ai SDK
 * Bridges ChatBackend singleton to React Native via TurboModule
 */
@ReactModule(name = BoostAIModule.NAME)
class BoostAIModule(reactContext: ReactApplicationContext) :
    NativeBoostAISpec(reactContext),
    ChatBackend.MessageObserver,
    ChatBackend.ConfigObserver,
    ChatBackend.EventObserver,
    BoostUIEvents.Observer {

    private val eventEmitter = EventEmitter(reactContext)

    /** Whether ChatBackend.filterValues holds values set explicitly from JS (see [applyFilterValuesFromJs]). */
    private var filterValuesSetByJs = false
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        const val NAME = "BoostAI"
        private const val TAG = "BoostAIModule"

        /** The iOS SDK's message for a text over `maxInputChars` (`SDKError.tooLong`). */
        internal const val MESSAGE_TOO_LONG = "Too many characters in message"

        /** The first of [values] that is not blank, trimmed (fallback chains of config values). */
        internal fun firstNonBlank(vararg values: String?): String? =
            values.firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }
    }

    override fun getName(): String = NAME

    init {
        // Registered once, for the module's lifetime. UI events in particular are forwarded from
        // here rather than per ChatView, so they also arrive for openChatModal / BoostAIAvatarView
        // users, and unmounting one ChatView cannot unregister them for everybody.
        ChatBackend.addMessageObserver(this)
        ChatBackend.addConfigObserver(this)
        ChatBackend.addEventObserver(this)
        BoostUIEvents.addObserver(this)
        // Wires the SDK's own ChatViewActivity (openChatModal, BoostAIAvatarView) into the
        // wrapper (element renderer, URL handling, deferred start); once per process
        ChatActivityHooks.install(reactContext)
        // Element renderer and URL handling are JS state; a runtime starts without them (a JS
        // reload must not inherit the previous runtime's, same as iOS). See also invalidate().
        runOnMainThread {
            ElementRenderer.clear()
            UrlHandling.set(null, null)
        }
        UrlHandling.setInterceptedListener(this) { url ->
            val params = Arguments.createMap()
            params.putString("url", url)
            eventEmitter.sendEvent(EventEmitter.EVENT_URL_INTERCEPTED, params)
        }
    }

    override fun invalidate() {
        super.invalidate()
        ChatBackend.removeMessageObserver(this)
        ChatBackend.removeConfigObserver(this)
        ChatBackend.removeEventObserver(this)
        BoostUIEvents.removeObserver(this)
        // The component was registered in this JS runtime: after a reload it no longer exists
        // until the new runtime calls setElementRenderer again
        runOnMainThread {
            ElementRenderer.clearIfOwnedBy(this)
            UrlHandling.resetIfOwnedBy(this)
        }
        UrlHandling.removeInterceptedListener(this)
    }

    // ==================== Event emitter (NativeEventEmitter contract) ====================

    // Events are always emitted through RCTDeviceEventEmitter; nothing to track per listener.
    override fun addListener(eventName: String) {}

    override fun removeListeners(count: Double) {}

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
        // No `detail` key when there is none (same as iOS)
        if (detail != null && detail !is JsonNull) MessageConverter.putJsonValue(params, "detail", detail)
        eventEmitter.sendEvent(EventEmitter.EVENT_BACKEND_EVENT, params)
    }

    override fun onFailure(backend: ChatBackend, error: Exception) {
        val params = Arguments.createMap()
        params.putString("error", errorMessage(error))
        // The observer is not told which command failed: one code for all SDK-reported errors
        params.putString("code", "BACKEND_ERROR")
        (error as? SDKSerializationException)?.let { params.putString("body", it.body) }
        eventEmitter.sendEvent(EventEmitter.EVENT_ERROR, params)
    }

    override fun onUIEventReceived(event: BoostUIEvents.Event, detail: Any?) {
        // An intercepted link is reported through onUrlIntercepted only, as on iOS; SDK 1.3.2's
        // link buttons publish externalLinkClicked for it anyway (see UrlHandling)
        if (event == BoostUIEvents.Event.externalLinkClicked && UrlHandling.consumeInterceptedLinkEvent(detail)) return
        val params = Arguments.createMap()
        // Enum constants are already the camelCase names of the TS `BoostAIEvent` union
        params.putString("event", event.name)
        if (detail != null) MessageConverter.putAny(params, "detail", detail)
        eventEmitter.sendEvent(EventEmitter.EVENT_UI_EVENT, params)
    }

    // ==================== Initialization & Configuration ====================

    override fun initialize(domain: String, promise: Promise) {
        runOnMainThread {
            try {
                if (ChatBackend.domain != domain) {
                    val switchingDomain = ChatBackend.domain.isNotEmpty()
                    ChatBackend.domain = domain
                    if (switchingDomain) {
                        // ChatBackend.onReady returns the cached config if there is one, and the
                        // conversation belongs to the previous bot: drop both (same as iOS). The
                        // reset also clears the user token, so the previous bot's auth token is
                        // never sent to the new domain; call setUserToken again if needed.
                        ChatBackend.config = null
                        ChatBackend.resetConversationState()
                        ChatBackend.vanId = null
                    }
                }
                ChatBackend.onReady(object : ChatBackend.ConfigReadyListener {
                    override fun onReady(config: ChatConfig) {
                        if (ChatBackend.domain != domain) {
                            promise.reject("INIT_ERROR", "initialize('$domain') was superseded by initialize('${ChatBackend.domain}')")
                        } else {
                            promise.resolve(ConfigConverter.toWritableMap(config))
                        }
                    }

                    override fun onFailure(exception: Exception) {
                        rejectWithException(promise, "INIT_ERROR", exception)
                    }
                })
            } catch (e: Exception) {
                rejectWithException(promise, "INIT_ERROR", e)
            }
        }
    }

    override fun setCustomConfig(configMap: ReadableMap, promise: Promise) {
        runOnMainThread {
            try {
                val config = ConfigConverter.toKotlinConfig(configMap)
                val previousConfigFilterValues = configFilterValues()
                ChatBackend.customConfig = config
                // The SDK only reads config filter values while ChatBackend.filterValues is null,
                // so a changed config (e.g. switching market) would otherwise never apply. Only
                // apply a change, so an unchanged config keeps a filter the user picked in the
                // chat panel. Explicit JS values still win. Same rule as the iOS wrapper.
                val newConfigFilterValues = configFilterValues()
                if (!filterValuesSetByJs && newConfigFilterValues != previousConfigFilterValues) {
                    ChatBackend.filterValues = newConfigFilterValues
                }
                promise.resolve(null)
            } catch (e: Exception) {
                rejectWithException(promise, "CONFIG_ERROR", e)
            }
        }
    }

    override fun getConfig(promise: Promise) {
        runOnMainThread {
            try {
                val config = ChatBackend.config
                promise.resolve(ConfigConverter.toWritableMap(config))
            } catch (e: Exception) {
                rejectWithException(promise, "CONFIG_ERROR", e)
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
        guarded("registerFont") { ConfigConverter.registerFont(name, resourceId.toInt()) }
    }

    /** Register the host app's `res/font/<fontName>` under [name]; unknown fonts are ignored with a warning. */
    override fun registerFontName(name: String, fontName: String) {
        guarded("registerFontName") {
            val context = reactApplicationContext
            ConfigConverter.registerFontName(name, fontName) {
                context.resources.getIdentifier(it, "font", context.packageName)
            }
        }
    }

    /**
     * Render matching message elements with a React Native component in every chat panel the
     * wrapper creates (see [ElementRenderer]); `null` stops it for elements rendered from now on.
     */
    override fun setElementRenderer(config: ReadableMap?) = guarded("setElementRenderer") {
        // Read the map before returning; the registry is only touched on the main thread, where
        // the chat panels consult it
        val parsed = config?.let { ElementRendererConfig.fromMap(it.toHashMap()) }
        if (config != null && parsed == null) {
            Log.w(TAG, "setElementRenderer: ignoring a config without a componentName")
            return@guarded
        }
        runOnMainThreadGuarded("setElementRenderer") {
            if (parsed == null) {
                ElementRenderer.clear()
            } else {
                ElementRenderer.set(parsed, owner = this)
                ChatActivityHooks.resumeHostIfRendering()
            }
        }
    }

    // ==================== Backend properties ====================

    override fun setCustomPayload(payload: ReadableMap?) = guarded("setCustomPayload") {
        // Converted here: the bridge map must be read before the method returns
        val json = JsonConverter.readableMapToJson(payload)
        runOnMainThread { ChatBackend.customPayload = json }
    }

    override fun setFilterValues(values: ReadableArray?) = guarded("setFilterValues") {
        val list = values?.toArrayList()?.mapNotNull { it as? String }
        runOnMainThread { applyFilterValuesFromJs(list) }
    }

    /**
     * Filter-value precedence (same as the iOS wrapper): values set from JS (`setFilterValues`,
     * `start({filterValues})`) win; `null` falls back to the custom config's
     * `chatPanel.header.filters.filterValues` (or none), which later `setCustomConfig` calls keep
     * up to date until JS sets explicit values again.
     */
    private fun applyFilterValuesFromJs(values: List<String>?) {
        filterValuesSetByJs = values != null
        ChatBackend.filterValues = values ?: configFilterValues()
    }

    private fun configFilterValues(): List<String>? =
        ChatBackend.customConfig?.chatPanel?.header?.filters?.filterValues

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
                ChatBackend.loginEvent(userToken, createMessageResponseListener(promise, "LOGIN_EVENT_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "LOGIN_EVENT_ERROR", e)
            }
        }
    }

    // ==================== Conversation Control ====================

    override fun start(optionsMap: ReadableMap?, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.start(buildCommandStart(optionsMap), createMessageResponseListener(promise, "START_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "START_ERROR", e)
            }
        }
    }

    override fun stop(promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.stop(listener = createMessageResponseListener(promise, "STOP_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "STOP_ERROR", e)
            }
        }
    }

    override fun resume(optionsMap: ReadableMap?, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.resume(buildCommandResume(optionsMap), createMessageResponseListener(promise, "RESUME_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "RESUME_ERROR", e)
            }
        }
    }

    override fun deleteConversation(promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.delete(listener = createMessageResponseListener(promise, "DELETE_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "DELETE_ERROR", e)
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
                // The iOS SDK refuses a message over the limit (and publishes the error to its
                // observers: open panels, BoostAI:onError); Android's only enforces it in its
                // composer. Same limit as the composer: ChatBackend.maxInputChars (backend state,
                // setMaxInputChars or the SDK default), counted in UTF-16 units.
                if (text.length > ChatBackend.maxInputChars) {
                    val error = SDKException(MESSAGE_TOO_LONG)
                    ChatBackend.publishResponse(null, error)
                    rejectWithException(promise, "SEND_ERROR", error)
                    return@runOnMainThread
                }
                ChatBackend.message(text, createMessageResponseListener(promise, "SEND_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "SEND_ERROR", e)
            }
        }
    }

    override fun actionButton(id: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.actionButton(id, createMessageResponseListener(promise, "ACTION_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "ACTION_ERROR", e)
            }
        }
    }

    override fun urlButton(id: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.urlButton(id, object : ChatBackend.APIMessageResponseListener {
                    override fun onResponse(apiMessage: APIMessage) {
                        promise.resolve(null)
                    }

                    override fun onFailure(exception: Exception) {
                        rejectWithException(promise, "URL_ERROR", exception)
                    }
                })
            } catch (e: Exception) {
                rejectWithException(promise, "URL_ERROR", e)
            }
        }
    }

    override fun triggerAction(id: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.triggerAction(id, createMessageResponseListener(promise, "TRIGGER_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "TRIGGER_ERROR", e)
            }
        }
    }

    override fun sendSmartReply(value: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.smartReply(value, createMessageResponseListener(promise, "SMART_REPLY_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "SMART_REPLY_ERROR", e)
            }
        }
    }

    override fun sendHumanChatMessage(value: String, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.humanChatPost(value, createMessageResponseListener(promise, "HUMAN_CHAT_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "HUMAN_CHAT_ERROR", e)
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
                rejectWithException(promise, "TYPING_ERROR", e)
            }
        }
    }

    // ==================== Feedback ====================

    override fun sendFeedback(id: String, value: Double, promise: Promise) {
        runOnMainThread {
            try {
                val feedbackValue = when (value) {
                    1.0 -> FeedbackValue.POSITIVE
                    -1.0 -> FeedbackValue.NEGATIVE
                    0.0 -> FeedbackValue.REMOVE_POSITIVE
                    -2.0 -> FeedbackValue.REMOVE_NEGATIVE
                    else -> {
                        val shown = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
                        promise.reject("FEEDBACK_ERROR", "Invalid feedback value: $shown (expected 1, -1, 0 or -2)")
                        return@runOnMainThread
                    }
                }
                ChatBackend.feedback(id, feedbackValue, createMessageResponseListener(promise, "FEEDBACK_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "FEEDBACK_ERROR", e)
            }
        }
    }

    override fun sendConversationFeedback(rating: Double, text: String?, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.conversationFeedback(rating.toInt(), text, createMessageResponseListener(promise, "CONVERSATION_FEEDBACK_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "CONVERSATION_FEEDBACK_ERROR", e)
            }
        }
    }

    // ==================== Human Chat ====================

    override fun poll(promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.poll(listener = createMessageResponseListener(promise, "POLL_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "POLL_ERROR", e)
            }
        }
    }

    override fun pollStop(promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.pollStop(listener = createMessageResponseListener(promise, "POLL_STOP_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "POLL_STOP_ERROR", e)
            }
        }
    }

    override fun startPolling() {
        runOnMainThread { ChatBackend.startPolling() }
    }

    override fun stopPolling() {
        runOnMainThread { ChatBackend.stopPolling() }
    }

    /** Pauses the poll loop without leaving human chat; [allowPolling] resumes it. */
    override fun suspendPolling() {
        runOnMainThread { ChatBackend.suspendPolling() }
    }

    /**
     * Lifts [suspendPolling] and, like the SDK chat panel's onResume, restarts the poll loop right
     * away when the conversation is in human chat (the SDK's allowPolling alone waits for the next
     * server response). Same behaviour as the iOS wrapper.
     */
    override fun allowPolling() {
        runOnMainThread {
            ChatBackend.allowPolling()
            if (ChatBackend.isInHumanChat) ChatBackend.startPolling()
        }
    }

    override fun isInHumanChat(promise: Promise) {
        runOnMainThread { promise.resolve(ChatBackend.isInHumanChat) }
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
        // Read the ReadableArray synchronously (must be consumed before returning), keeping only
        // plain values; the slower URI resolution + file copy happens off the main thread below.
        var entries: List<Triple<String, String?, String?>>? = null
        var invalidEntry: Exception? = null
        try {
            entries = (0 until filesArray.size()).map { i ->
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
            invalidEntry = e
        }

        // ChatBackend's config and endpoint are main-thread state (the SDK reads and writes them
        // there), so they are resolved and the endpoint is set on the main thread.
        runOnMainThread {
            // The headless bridge may not have the endpoint set yet (it is normally applied by
            // ChatViewFragment); fall back to the resolved/custom config. Same order as iOS.
            val serverSettings = ChatBackend.config?.chatPanel?.settings
            val customSettings = ChatBackend.customConfig?.chatPanel?.settings
            val endpoint = firstNonBlank(
                ChatBackend.fileUploadServiceEndpointUrl,
                serverSettings?.fileUploadServiceEndpointUrl,
                customSettings?.fileUploadServiceEndpointUrl
            )
            if (endpoint == null) {
                promise.reject("FILE_ERROR", "No file upload endpoint configured (fileUploadServiceEndpointUrl)")
                return@runOnMainThread
            }
            invalidEntry?.let {
                rejectWithException(promise, "FILE_ERROR", it)
                return@runOnMainThread
            }
            val files = entries.orEmpty()
            if (files.isEmpty()) {
                promise.reject("FILE_ERROR", "No files provided")
                return@runOnMainThread
            }
            ChatBackend.fileUploadServiceEndpointUrl = endpoint
            val fileExpirationSeconds = serverSettings?.fileExpirationSeconds ?: customSettings?.fileExpirationSeconds
            uploadAndSendFiles(files, message, fileExpirationSeconds, promise)
        }
    }

    /**
     * [sendFiles] once the endpoint is set: copy [entries] to temp files and upload them on a
     * background thread, then post the returned file references as a FILES message.
     */
    private fun uploadAndSendFiles(
        entries: List<Triple<String, String?, String?>>,
        message: String?,
        fileExpirationSeconds: Int?,
        promise: Promise
    ) {
        // On SDK >= 1.3 every outcome reaches a listener: uploadFilesToAPI reports transport
        // errors, HTTP errors and undecodable responses to its listener, and sendFiles goes
        // through ChatBackend.send, whose listener always fires. OkHttp's 60 s call timeout bounds
        // both requests, so no watchdog is needed. Note that the SDK *also* publishes upload
        // failures to its message observers (as it does for the native chat UI), so a failed
        // upload produces a `BoostAI:onError` event in addition to the rejection.
        //
        // The guard still makes settling idempotent: after a settle nothing else runs — in
        // particular no FILES message is posted for an upload whose promise already failed.
        val tempFiles = java.util.concurrent.CopyOnWriteArrayList<java.io.File>()
        val settled = AtomicBoolean(false)
        fun cleanup() = tempFiles.forEach { runCatching { it.delete() } }
        fun resolveOnce(value: Any?) {
            if (settled.compareAndSet(false, true)) { cleanup(); promise.resolve(value) }
        }
        fun rejectOnce(code: String, e: Exception) {
            if (settled.compareAndSet(false, true)) { cleanup(); rejectWithException(promise, code, e) }
        }

        Thread {
            try {
                val uploads = entries.mapIndexed { index, (uriStr, providedName, providedType) ->
                    val uri = Uri.parse(uriStr)
                    val name = resolveFileName(uri, providedName)
                    val mimeType = resolveMimeType(uri, providedType, name)
                    val temp = copyUriToCache(uri, index)
                    tempFiles.add(temp)
                    FileUpload(temp, name, mimeType)
                }

                ChatBackend.uploadFilesToAPI(uploads, fileExpirationSeconds, object : ChatBackend.APIFileUploadResponseListener {
                    override fun onResponse(files: List<BoostFile>) {
                        runOnMainThread {
                            if (settled.get()) return@runOnMainThread
                            ChatBackend.sendFiles(files, message, object : ChatBackend.APIMessageResponseListener {
                                override fun onResponse(apiMessage: APIMessage) {
                                    resolveOnce(MessageConverter.toWritableMap(apiMessage))
                                }

                                override fun onFailure(exception: Exception) {
                                    rejectOnce("FILE_SEND_ERROR", exception)
                                }
                            })
                        }
                    }

                    override fun onFailure(exception: Exception) {
                        rejectOnce("FILE_UPLOAD_ERROR", exception)
                    }
                })
            } catch (e: Exception) {
                rejectOnce("FILE_ERROR", e)
            }
        }.start()
    }

    /** Display name sent to the upload service; path separators are replaced. */
    private fun resolveFileName(uri: Uri, provided: String?): String =
        rawFileName(uri, provided).replace('/', '_').replace('\\', '_')

    private fun rawFileName(uri: Uri, provided: String?): String {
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
        // lastPathSegment is already decoded, so it can contain '/' (e.g. an encoded document id)
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "file"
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

    /**
     * Copy [uri] to a private temp file. The name is generated (index + UUID) rather than derived
     * from the display name: names are user-controlled and may contain path separators, and two
     * files with the same name in one call must not overwrite each other. The display name is
     * sent to the upload service separately (see [FileUpload]).
     */
    private fun copyUriToCache(uri: Uri, index: Int): java.io.File {
        val resolver = reactApplicationContext.contentResolver
        val input = resolver.openInputStream(uri)
            ?: throw java.io.IOException("Cannot open file: $uri")
        val outFile = java.io.File(reactApplicationContext.cacheDir, "boostai_upload_${index}_${UUID.randomUUID()}")
        input.use { inp -> java.io.FileOutputStream(outFile).use { out -> inp.copyTo(out) } }
        return outFile
    }

    // ==================== Download ====================

    override fun downloadConversation(userToken: String?, promise: Promise) {
        runOnMainThread {
            try {
                ChatBackend.download(userToken, createMessageResponseListener(promise, "DOWNLOAD_ERROR"))
            } catch (e: Exception) {
                rejectWithException(promise, "DOWNLOAD_ERROR", e)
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
                rejectWithException(promise, "MESSAGES_ERROR", e)
            }
        }
    }

    // ==================== UI ====================

    /**
     * Open the SDK's chat activity. [optionsMap]: `isDialog` (close/minimize buttons, default
     * true) and `startConversationOnLoad` (default true; false → [startPanelConversation]).
     */
    override fun openChatModal(customConfig: ReadableMap?, optionsMap: ReadableMap?) = guarded("openChatModal") {
        val options = optionsMap?.toHashMap()
        val isDialog = optionOfType<Boolean>(options, "isDialog", "openChatModal") ?: true
        val startConversationOnLoad = optionOfType<Boolean>(options, "startConversationOnLoad", "openChatModal") ?: true
        runOnMainThreadGuarded("openChatModal") {
            val activity = reactApplicationContext.currentActivity
            if (activity == null) {
                Log.w(TAG, "openChatModal: no current activity, chat not opened")
                return@runOnMainThreadGuarded
            }

            val config = try {
                customConfig?.let { ConfigConverter.toKotlinConfig(it) }
            } catch (e: Exception) {
                // openChatModal returns nothing to JS: report the bad config through onError, then
                // open with the global config instead (same as the iOS wrapper)
                Log.e(TAG, "openChatModal: invalid customConfig, opening with the global config", e)
                val params = Arguments.createMap()
                params.putString("error", "openChatModal: invalid customConfig: ${errorMessage(e)}")
                params.putString("code", "CONFIG_ERROR")
                eventEmitter.sendEvent(EventEmitter.EVENT_ERROR, params)
                null
            }

            activity.startActivity(ChatActivityHooks.chatIntent(activity, config, isDialog, startConversationOnLoad))
            // Same as the SDK's AgentAvatarFragment does when it opens the chat
            BoostUIEvents.notifyObservers(BoostUIEvents.Event.chatPanelOpened, null)
        }
    }

    /**
     * Start the conversation in an open panel that waits for it (`startConversationOnLoad:
     * false`), with the given `userToken` / `customPayload`. No-op when no panel is waiting.
     */
    override fun startPanelConversation(optionsMap: ReadableMap?) = guarded("startPanelConversation") {
        val options = optionsMap?.toHashMap()
        val userToken = optionOfType<String>(options, "userToken", "startPanelConversation")
        // Any JSON value, like iOS (an object in practice)
        val customPayload = options?.get("customPayload")?.let { JsonConverter.anyToJson(it) }
        runOnMainThreadGuarded("startPanelConversation") {
            if (!PanelStarts.start(userToken, customPayload)) {
                Log.i(TAG, "startPanelConversation: no chat panel is waiting to start; ignored")
            }
        }
    }

    /** Link handling in every chat panel; `null` restores the SDK defaults. */
    override fun setUrlHandling(config: ReadableMap?) = guarded("setUrlHandling") {
        val parsed = config?.let { UrlHandlingConfig.fromMap(it.toHashMap()) }
        runOnMainThread { UrlHandling.set(parsed, owner = this) }
    }

    // ==================== Helper Methods ====================

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    /**
     * For void methods, which have no promise to reject: an exception (e.g. an option of the
     * wrong type from JS) is logged instead of crashing the app. Problems JS must hear about are
     * reported explicitly (openChatModal's invalid config → onError CONFIG_ERROR, as on iOS).
     */
    private inline fun guarded(method: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.e(TAG, "$method failed: ${errorMessage(e)}", e)
        }
    }

    /** [runOnMainThread] with [guarded]: a posted task that throws would crash the app. */
    private fun runOnMainThreadGuarded(method: String, action: () -> Unit) {
        runOnMainThread { guarded(method, action) }
    }

    /** `options[key]` if it is a [T]; another type is ignored with a warning (iOS: `as? T`). */
    private inline fun <reified T> optionOfType(options: Map<String, Any?>?, key: String, method: String): T? {
        val value = options?.get(key) ?: return null
        if (value is T) return value
        Log.w(TAG, "$method: ignoring option $key = $value, expected a ${T::class.java.simpleName}")
        return null
    }

    /** Resolves with the converted message, or rejects with the calling method's [code]. */
    private fun createMessageResponseListener(promise: Promise, code: String): ChatBackend.APIMessageResponseListener {
        return object : ChatBackend.APIMessageResponseListener {
            override fun onResponse(apiMessage: APIMessage) {
                promise.resolve(MessageConverter.toWritableMap(apiMessage))
            }

            override fun onFailure(exception: Exception) {
                rejectWithException(promise, code, exception)
            }
        }
    }

    /** Never empty: some SDK failures carry no message, fall back to the exception type. */
    private fun errorMessage(e: Throwable): String =
        e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName

    /**
     * Reject with a non-empty message. For an [SDKSerializationException] (a server response the
     * SDK could not use) the raw response is passed as `userInfo.body`.
     */
    private fun rejectWithException(promise: Promise, code: String, e: Throwable) {
        val userInfo = (e as? SDKSerializationException)?.let {
            Arguments.createMap().apply { putString("body", it.body) }
        }
        if (userInfo != null) {
            promise.reject(code, errorMessage(e), e, userInfo)
        } else {
            promise.reject(code, errorMessage(e), e)
        }
    }

    /**
     * Build the [CommandStart] for the JS `start(options)` call.
     *
     * The native SDK applies the custom config only in its chat panel, never to a headless
     * `ChatBackend.start()`. Like the panel (and the iOS wrapper), this applies it here:
     * - `chatPanel.settings.startLanguage` is the START language when `options.language` is unset;
     * - filter values follow [applyFilterValuesFromJs]: `options.filterValues` counts as an
     *   explicit JS value, otherwise the custom config's values apply unless JS set explicit ones.
     *
     * `filterValues` is a ChatBackend property rather than a START field, so it is applied
     * directly. Returns null (SDK defaults) when there is nothing to put in the command.
     */
    private fun buildCommandStart(opt: ReadableMap?): CommandStart? {
        val customPanel = ChatBackend.customConfig?.chatPanel
        if (opt != null && opt.hasKey("filterValues")) {
            applyFilterValuesFromJs(opt.getArrayOrNull("filterValues")?.toArrayList()?.mapNotNull { it as? String })
        } else if (!filterValuesSetByJs && ChatBackend.filterValues == null) {
            ChatBackend.filterValues = configFilterValues()
        }
        val language = opt?.getStringOrNull("language") ?: customPanel?.settings?.startLanguage

        if (opt == null) {
            return language?.let { CommandStart(language = it) }
        }
        return CommandStart(
            userToken = opt.getStringOrNull("userToken"),
            language = language,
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

    /**
     * Build a [CommandResume] from the JS `resume(options)` object. `language` falls back to the
     * custom config's `startLanguage` (as the native chat panel does, and as the iOS wrapper does);
     * the SDK fills in userToken / conversationId / customPayload / skill.
     */
    private fun buildCommandResume(opt: ReadableMap?): CommandResume? {
        val language = opt?.getStringOrNull("language")
            ?: ChatBackend.customConfig?.chatPanel?.settings?.startLanguage
        if (opt == null) return language?.let { CommandResume(language = it) }
        return CommandResume(
            conversationId = opt.getStringOrNull("conversationId"),
            userToken = opt.getStringOrNull("userToken"),
            customPayload = JsonConverter.readableMapToJson(opt.getMapOrNull("customPayload")),
            skill = opt.getStringOrNull("skill"),
            language = language
        ).apply {
            opt.getBooleanOrNull("skipWelcomeMessage")?.let { skipWelcomeMessage = it }
        }
    }

    private fun ReadableMap.getStringOrNull(key: String): String? =
        if (hasKey(key) && !isNull(key)) getString(key) else null

    private fun ReadableMap.getIntOrNull(key: String): Int? =
        if (hasKey(key) && !isNull(key)) getDouble(key).toInt() else null

    private fun ReadableMap.getBooleanOrNull(key: String): Boolean? =
        if (hasKey(key) && !isNull(key)) getBoolean(key) else null

    private fun ReadableMap.getMapOrNull(key: String): ReadableMap? =
        if (hasKey(key) && !isNull(key)) getMap(key) else null

    private fun ReadableMap.getArrayOrNull(key: String): ReadableArray? =
        if (hasKey(key) && !isNull(key)) getArray(key) else null
}
