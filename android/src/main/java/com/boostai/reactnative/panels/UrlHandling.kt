package com.boostai.reactnative.panels

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import no.boostai.sdk.UI.ChatResponseViewURLHandlingDelegate

/**
 * How links tapped in the native chat panels are opened (`UrlHandlingConfig` in TS).
 *
 * @property openInSystemBrowser accepted for parity with iOS; on Android the SDK always opens
 *   links with an `ACTION_VIEW` intent (the system's default handler), which is what `true` asks
 *   for, so both values behave the same
 * @property interceptPatterns a link whose full URL any of these matches is not opened
 */
data class UrlHandlingConfig(
    val openInSystemBrowser: Boolean = false,
    val interceptPatterns: List<Regex> = emptyList()
) {

    /** Whether [url] is intercepted (reported to JS instead of opened). */
    fun intercepts(url: String): Boolean = interceptPatterns.any { it.containsMatchIn(url) }

    companion object {
        private const val TAG = "BoostAIUrlHandling"

        /**
         * Parse the object JS passes to `setUrlHandling` (as `ReadableMap.toHashMap()`). Patterns
         * are JavaScript regular expression sources, compiled as Java regexes, which accept the
         * common syntax (classes, anchors, groups, `\/`). A pattern that does not compile is
         * skipped with a warning.
         */
        fun fromMap(map: Map<String, Any?>): UrlHandlingConfig {
            val patterns = (map["interceptPatterns"] as? List<*>)
                ?.mapNotNull { it as? String }
                ?.mapNotNull { source ->
                    try {
                        Regex(source)
                    } catch (e: IllegalArgumentException) {
                        Log.w(TAG, "setUrlHandling: ignoring invalid intercept pattern \"$source\": ${e.message}")
                        null
                    }
                }
                ?: emptyList()
            return UrlHandlingConfig(
                openInSystemBrowser = map["openInSystemBrowser"] as? Boolean ?: false,
                interceptPatterns = patterns
            )
        }
    }
}

/**
 * The URL handling set from JS, shared by every chat panel the wrapper creates. Main thread only
 * (the SDK asks from its click handlers).
 */
object UrlHandling {

    /** null = SDK defaults: every link is opened, nothing intercepted. */
    var config: UrlHandlingConfig? = null
        private set

    /** Who set [config]: a JS reload clears it, unless the new runtime already set its own. */
    private var configOwner: Any? = null

    /** Receives intercepted URLs; set by the module, which emits `BoostAI:onUrlIntercepted`. */
    private var interceptedListener: ((String) -> Unit)? = null
    private var listenerOwner: Any? = null

    /**
     * The URL intercepted in the tap being handled right now. SDK 1.3.2's link buttons publish
     * `externalLinkClicked` right after asking [shouldOpen], whatever the answer
     * (`ChatMessageButtonView.onTapped`), so an intercepted link would also be reported as
     * clicked; the module drops that event (see [consumeInterceptedLinkEvent]). Cleared on the
     * next main-loop turn, so it never matches a later tap.
     */
    private var interceptedInThisTap: String? = null

    /** Runs a task on the next main-loop turn; replaceable in tests. */
    internal var postToMainLoop: (() -> Unit) -> Unit = { task -> mainHandler.post(task) }
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun set(config: UrlHandlingConfig?, owner: Any?) {
        this.config = config
        configOwner = owner
    }

    /** Back to the SDK defaults if [owner] set the current config (JS reload). */
    fun resetIfOwnedBy(owner: Any) {
        if (configOwner === owner) set(null, null)
    }

    fun setInterceptedListener(owner: Any, listener: (String) -> Unit) {
        listenerOwner = owner
        interceptedListener = listener
    }

    fun removeInterceptedListener(owner: Any) {
        if (listenerOwner !== owner) return
        listenerOwner = null
        interceptedListener = null
    }

    /** Whether the SDK should open [url]; an intercepted URL is reported instead. */
    fun shouldOpen(url: String): Boolean {
        if (config?.intercepts(url) != true) return true
        interceptedInThisTap = url
        postToMainLoop { if (interceptedInThisTap == url) interceptedInThisTap = null }
        interceptedListener?.invoke(url)
        return false
    }

    /**
     * Whether an `externalLinkClicked` event with [url] as its detail is the SDK reporting the
     * link [shouldOpen] just intercepted. Such an event is not forwarded to JS (iOS reports an
     * intercepted link only through `onUrlIntercepted`); consumed, so it matches once.
     */
    fun consumeInterceptedLinkEvent(url: Any?): Boolean {
        if (url == null || url != interceptedInThisTap) return false
        interceptedInThisTap = null
        return true
    }
}

/**
 * The [ChatResponseViewURLHandlingDelegate] of every panel the wrapper creates. The SDK consults
 * it for links in text/HTML messages and external link buttons; carousel and generic-card buttons
 * open their URL without asking (SDK 1.3.2), so those cannot be intercepted.
 */
object UrlHandlingDelegate : ChatResponseViewURLHandlingDelegate {
    override fun shouldOpenUrl(url: Uri): Boolean = UrlHandling.shouldOpen(url.toString())
}
