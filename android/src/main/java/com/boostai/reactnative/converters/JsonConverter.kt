package com.boostai.reactnative.converters

import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.ReadableMap
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Converts React Native [ReadableMap]/[ReadableArray] values into kotlinx.serialization
 * [JsonElement]s. Used for free-form JSON the SDK accepts as `JsonElement` (e.g. `customPayload`).
 */
object JsonConverter {

    /** Convert a [ReadableMap] (or null) into a [JsonElement], or null when the map is null. */
    fun readableMapToJson(map: ReadableMap?): JsonElement? {
        if (map == null) return null
        return anyToJson(map.toHashMap())
    }

    /** Convert a [ReadableArray] (or null) into a [JsonElement], or null when the array is null. */
    fun readableArrayToJson(array: ReadableArray?): JsonElement? {
        if (array == null) return null
        return anyToJson(array.toArrayList())
    }

    /**
     * Convert a plain Java value (as produced by [ReadableMap.toHashMap] /
     * [ReadableArray.toArrayList]) into a [JsonElement].
     */
    fun anyToJson(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is String -> JsonPrimitive(value)
        is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to anyToJson(v) })
        is List<*> -> JsonArray(value.map { anyToJson(it) })
        else -> JsonPrimitive(value.toString())
    }
}
