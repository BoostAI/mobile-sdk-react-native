package com.boostai.reactnative.panels

import android.net.Uri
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

    /** Receives intercepted URLs; set by the module, which emits `BoostAI:onUrlIntercepted`. */
    private var interceptedListener: ((String) -> Unit)? = null
    private var listenerOwner: Any? = null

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
        interceptedListener?.invoke(url)
        return false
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
