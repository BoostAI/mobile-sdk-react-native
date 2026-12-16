package com.boostai.reactnative.converters

import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.WritableArray
import com.facebook.react.bridge.WritableMap
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import no.boostai.sdk.ChatBackend.Objects.Response.APIMessage
import no.boostai.sdk.ChatBackend.Objects.Response.ConversationResult
import no.boostai.sdk.ChatBackend.Objects.Response.ConversationState
import no.boostai.sdk.ChatBackend.Objects.Response.Element
import no.boostai.sdk.ChatBackend.Objects.Response.Link
import no.boostai.sdk.ChatBackend.Objects.Response.Payload
import no.boostai.sdk.ChatBackend.Objects.Response.Response
import java.text.SimpleDateFormat
import java.util.*

/**
 * Converts Kotlin SDK message objects to React Native WritableMap
 */
object MessageConverter {
    /** ISO-8601 UTC with milliseconds and `Z`, e.g. `2026-12-15T10:00:00.123Z` (same as iOS). */
    private fun formatDate(date: Date): String =
        // SimpleDateFormat is not thread-safe, and converters run on several threads
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(date)

    /**
     * Convert APIMessage to WritableMap
     */
    fun toWritableMap(apiMessage: APIMessage?): WritableMap {
        val map = Arguments.createMap()

        if (apiMessage == null) {
            return map
        }

        apiMessage.conversation?.let {
            map.putMap("conversation", conversationResultToMap(it))
        }

        apiMessage.response?.let {
            map.putMap("response", responseToMap(it))
        }

        apiMessage.responses?.let {
            map.putArray("responses", responsesToArray(it))
        }

        apiMessage.smartReplies?.let { smartReply ->
            val smartRepliesMap = Arguments.createMap()

            // Add va array
            val vaArray = Arguments.createArray()
            smartReply.va.forEach { va ->
                val vaMap = Arguments.createMap()
                vaMap.putInt("score", va.score)
                vaMap.putString("subTitle", va.subTitle)

                // Add messages array
                val messagesArray = Arguments.createArray()
                va.messages.forEach { message ->
                    messagesArray.pushString(message)
                }
                vaMap.putArray("messages", messagesArray)

                // Add links array
                val linksArray = Arguments.createArray()
                va.links.forEach { link ->
                    linksArray.pushMap(linkToMap(link))
                }
                vaMap.putArray("links", linksArray)

                vaArray.pushMap(vaMap)
            }
            smartRepliesMap.putArray("va", vaArray)

            // Add important words
            val importantWordsMap = Arguments.createMap()
            val originalArray = Arguments.createArray()
            smartReply.importantWords.original.forEach { originalArray.pushString(it) }
            importantWordsMap.putArray("original", originalArray)

            val processedArray = Arguments.createArray()
            smartReply.importantWords.processed.forEach { processedArray.pushString(it) }
            importantWordsMap.putArray("processed", processedArray)

            smartRepliesMap.putMap("importantWords", importantWordsMap)

            map.putMap("smartReplies", smartRepliesMap)
        }

        apiMessage.postedId?.let {
            map.putInt("postedId", it)
        }

        apiMessage.download?.let {
            map.putString("download", it)
        }

        return map
    }

    /**
     * Convert list of APIMessage to WritableArray
     */
    fun toWritableArray(messages: ArrayList<APIMessage>): WritableArray {
        val array = Arguments.createArray()
        messages.forEach { message ->
            array.pushMap(toWritableMap(message))
        }
        return array
    }

    private fun conversationResultToMap(conversation: ConversationResult): WritableMap {
        val map = Arguments.createMap()

        conversation.id?.let { map.putString("id", it) }
        conversation.reference?.let { map.putString("reference", it) }
        map.putMap("state", conversationStateToMap(conversation.state))

        return map
    }

    private fun conversationStateToMap(state: ConversationState): WritableMap {
        val map = Arguments.createMap()

        // Convert enum to lowercase with underscores
        map.putString("chatStatus", state.chatStatus.name.lowercase())

        state.isBlocked?.let { map.putBoolean("isBlocked", it) }
        state.authenticatedUserId?.let { map.putString("authenticatedUserId", it) }
        state.unauthConversationId?.let { map.putString("unauthConversationId", it) }
        state.privacyPolicyUrl?.let { map.putString("privacyPolicyUrl", it) }
        state.allowDeleteConversation?.let { map.putBoolean("allowDeleteConversation", it) }
        state.allowHumanChatFileUpload?.let { map.putBoolean("allowHumanChatFileUpload", it) }
        state.poll?.let { map.putBoolean("poll", it) }
        state.humanIsTyping?.let { map.putBoolean("humanIsTyping", it) }
        state.maxInputChars?.let { map.putInt("maxInputChars", it) }
        state.skill?.let { map.putString("skill", it) }

        state.awaitingFiles?.let { awaitingFiles ->
            val filesMap = Arguments.createMap()
            awaitingFiles.acceptedTypes?.let { types ->
                val typesArray = Arguments.createArray()
                types.forEach { typesArray.pushString(it) }
                filesMap.putArray("acceptedTypes", typesArray)
            }
            awaitingFiles.maxNumberOfFiles?.let { filesMap.putInt("maxNumberOfFiles", it) }
            map.putMap("awaitingFiles", filesMap)
        }

        return map
    }

    private fun responseToMap(response: Response): WritableMap {
        val map = Arguments.createMap()

        response.id?.let { map.putString("id", it) }
        map.putString("source", response.source.name.lowercase())
        map.putString("language", response.language)
        map.putArray("elements", elementsToArray(response.elements))

        response.avatarUrl?.let { map.putString("avatarUrl", it) }
        response.dateCreated?.let {
            map.putString("dateCreated", formatDate(it))
        }
        response.feedback?.let { map.putString("feedback", it) }
        response.sourceUrl?.let { map.putString("sourceUrl", it) }
        response.linkText?.let { map.putString("linkText", it) }
        response.error?.let { map.putString("error", it) }
        response.vanId?.let { map.putInt("vanId", it) }

        return map
    }

    private fun responsesToArray(responses: ArrayList<Response>): WritableArray {
        val array = Arguments.createArray()
        responses.forEach { response ->
            array.pushMap(responseToMap(response))
        }
        return array
    }

    private fun elementsToArray(elements: List<Element>): WritableArray {
        val array = Arguments.createArray()
        elements.forEach { element ->
            array.pushMap(elementToMap(element))
        }
        return array
    }

    /**
     * Initial props of a custom element component (`ElementRendererProps` in TS): the element in
     * exactly the shape it has inside an `APIMessage`, its response id and whether it is the
     * user's own message.
     */
    fun elementRendererProps(element: Element, responseId: String?, isClient: Boolean): WritableMap {
        val map = Arguments.createMap()
        map.putMap("element", elementToMap(element))
        if (responseId != null) map.putString("responseId", responseId) else map.putNull("responseId")
        map.putBoolean("isClient", isClient)
        return map
    }

    private fun elementToMap(element: Element): WritableMap {
        val map = Arguments.createMap()

        map.putString("type", element.type.name.lowercase())
        map.putMap("payload", payloadToMap(element.payload))

        return map
    }

    private fun payloadToMap(payload: Payload): WritableMap {
        val map = Arguments.createMap()

        payload.html?.let { map.putString("html", it) }
        payload.text?.let { map.putString("text", it) }
        payload.url?.let { map.putString("url", it) }
        payload.source?.let { map.putString("source", it) }
        payload.style?.let { map.putString("style", it) }
        payload.fullScreen?.let { map.putBoolean("fullScreen", it) }
        // Any JSON shape (object, array, scalar) is passed through as-is, as on iOS
        payload.json?.let { putJsonElement(map, "json", it) }
        payload.links?.let { map.putArray("links", linksToArray(it)) }

        return map
    }

    private fun linksToArray(links: ArrayList<Link>): WritableArray {
        val array = Arguments.createArray()
        links.forEach { link ->
            array.pushMap(linkToMap(link))
        }
        return array
    }

    private fun linkToMap(link: Link): WritableMap {
        val map = Arguments.createMap()

        map.putString("id", link.id)
        map.putString("text", link.text)
        map.putString("type", link.type.name.lowercase())

        link.function?.let { map.putString("function", it.name.lowercase()) }
        link.question?.let { map.putString("question", it) }
        link.url?.let { map.putString("url", it) }
        link.isAttachment?.let { map.putBoolean("isAttachment", it) }
        link.vanBaseUrl?.let { map.putString("vanBaseUrl", it) }
        link.vanName?.let { map.putString("vanName", it) }
        link.vanOrganization?.let { map.putString("vanOrganization", it) }

        return map
    }

    /** Convert a JSON object to a WritableMap, preserving nested shapes. */
    private fun jsonElementToMap(json: JsonObject): WritableMap {
        val map = Arguments.createMap()
        json.forEach { (key, value) -> putJsonElement(map, key, value) }
        return map
    }

    /**
     * Write a nullable [JsonElement] into [map] under [key], preserving its shape
     * (object / array / primitive). Used to forward backend-event `detail` payloads.
     */
    fun putJsonValue(map: WritableMap, key: String, element: JsonElement?) {
        if (element == null) {
            map.putNull(key)
        } else {
            putJsonElement(map, key, element)
        }
    }

    /**
     * Write an arbitrary SDK value (e.g. a `BoostUIEvents` detail) into [map], keeping its shape:
     * strings, numbers and booleans as such, lists/arrays as arrays, maps as objects. Anything else
     * falls back to its string form.
     */
    fun putAny(map: WritableMap, key: String, value: Any?) {
        when (value) {
            null -> map.putNull(key)
            is String -> map.putString(key, value)
            is Boolean -> map.putBoolean(key, value)
            is Int -> map.putInt(key, value)
            is Number -> map.putDouble(key, value.toDouble())
            is JsonElement -> putJsonElement(map, key, value)
            is Map<*, *> -> map.putMap(key, anyMapToWritable(value))
            is Iterable<*> -> map.putArray(key, anyListToWritable(value))
            is Array<*> -> map.putArray(key, anyListToWritable(value.asIterable()))
            else -> map.putString(key, value.toString())
        }
    }

    private fun pushAny(array: WritableArray, value: Any?) {
        when (value) {
            null -> array.pushNull()
            is String -> array.pushString(value)
            is Boolean -> array.pushBoolean(value)
            is Int -> array.pushInt(value)
            is Number -> array.pushDouble(value.toDouble())
            is JsonElement -> pushJsonElement(array, value)
            is Map<*, *> -> array.pushMap(anyMapToWritable(value))
            is Iterable<*> -> array.pushArray(anyListToWritable(value))
            is Array<*> -> array.pushArray(anyListToWritable(value.asIterable()))
            else -> array.pushString(value.toString())
        }
    }

    private fun anyMapToWritable(value: Map<*, *>): WritableMap {
        val map = Arguments.createMap()
        value.forEach { (k, v) -> putAny(map, k.toString(), v) }
        return map
    }

    private fun anyListToWritable(value: Iterable<*>): WritableArray {
        val array = Arguments.createArray()
        value.forEach { pushAny(array, it) }
        return array
    }

    private fun jsonElementToArray(json: JsonElement): WritableArray {
        return when (json) {
            is JsonArray -> {
                val array = Arguments.createArray()
                json.forEach { element ->
                    pushJsonElement(array, element)
                }
                array
            }
            else -> {
                // Single element array
                val array = Arguments.createArray()
                pushJsonElement(array, json)
                array
            }
        }
    }

    private fun putJsonElement(map: WritableMap, key: String, element: JsonElement) {
        when (element) {
            is JsonNull -> map.putNull(key)
            is JsonPrimitive -> when {
                element.isString -> map.putString(key, element.content)
                element.booleanOrNull != null -> map.putBoolean(key, element.boolean)
                else -> when (val number = jsonNumber(element)) {
                    null -> map.putString(key, element.content)
                    is Int -> map.putInt(key, number)
                    else -> map.putDouble(key, number.toDouble())
                }
            }
            is JsonArray -> map.putArray(key, jsonElementToArray(element))
            is JsonObject -> map.putMap(key, jsonElementToMap(element))
        }
    }

    private fun pushJsonElement(array: WritableArray, element: JsonElement) {
        when (element) {
            is JsonNull -> array.pushNull()
            is JsonPrimitive -> when {
                element.isString -> array.pushString(element.content)
                element.booleanOrNull != null -> array.pushBoolean(element.boolean)
                else -> when (val number = jsonNumber(element)) {
                    null -> array.pushString(element.content)
                    is Int -> array.pushInt(number)
                    else -> array.pushDouble(number.toDouble())
                }
            }
            is JsonArray -> array.pushArray(jsonElementToArray(element))
            is JsonObject -> array.pushMap(jsonElementToMap(element))
        }
    }

    /**
     * Parse a non-string JSON primitive as a number: an [Int] when it fits, otherwise a [Long]
     * or [Double] (big integers and exponent notation such as `1e3`). JS numbers are doubles,
     * so a Long beyond 2^53 loses precision exactly as it would in `JSON.parse`. Returns null
     * when the content is not numeric.
     */
    private fun jsonNumber(element: JsonPrimitive): Number? {
        element.longOrNull?.let { long ->
            return if (long in Int.MIN_VALUE..Int.MAX_VALUE) long.toInt() else long
        }
        return element.doubleOrNull?.takeIf { it.isFinite() }
    }
}
