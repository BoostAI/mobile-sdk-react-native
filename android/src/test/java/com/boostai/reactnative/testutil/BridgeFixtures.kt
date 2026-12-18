// Shared JVM test fixtures for the converter and module tests. Problems they solve:
//
// 1. Arguments.createMap()/createArray() return WritableNativeMap/WritableNativeArray, whose
//    superclass NativeMap runs ReactNativeJniCommonSoLoader.staticInit() (SoLoader -> JNI) the
//    moment the class is initialised. On the JVM that throws UnsatisfiedLinkError, and Robolectric
//    has no JNI either. Every converter calls them, so [stubArgumentsWithJavaOnly] swaps them for
//    JavaOnlyMap/JavaOnlyArray.
//
// 2. RN's JavaOnlyMap.toHashMap()/JavaOnlyArray.toArrayList() are SHALLOW (nested values stay
//    JavaOnlyMap/JavaOnlyArray), while the ReadableNativeMap the bridge hands over on a device
//    converts nested values DEEPLY to HashMap/ArrayList. JsonConverter (customPayload) relies on the
//    deep behaviour (`is Map<*, *>`, `is List<*>`), so plain JavaOnlyMap inputs would make it
//    silently drop nested data in tests while working on device. [jsMap]/[jsArray] wrap
//    JavaOnlyMap/JavaOnlyArray and restore device semantics: deep toHashMap/toArrayList, and every
//    number stored as a Double (the bridge has no int type).
//
// 3. android.util.Log is a throwing android.jar stub on the plain JVM (returnDefaultValues = false).
//    [stubAndroidLog] routes Log.w to a list so tests can assert that a warning was logged.
package com.boostai.reactnative.testutil

import android.util.Log
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.JavaOnlyArray
import com.facebook.react.bridge.JavaOnlyMap
import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.bridge.ReadableType
import io.mockk.every
import io.mockk.mockkStatic

/** Route Arguments.createMap()/createArray() to JVM-safe JavaOnlyMap/JavaOnlyArray. */
fun stubArgumentsWithJavaOnly() {
    mockkStatic(Arguments::class)
    // `answers`, not `returns`: every call must get a fresh instance, otherwise all nested maps
    // the converter builds would be the same object.
    every { Arguments.createMap() } answers { JavaOnlyMap() }
    every { Arguments.createArray() } answers { JavaOnlyArray() }
}

/**
 * Route android.util.Log.w/e/d/i to a list (as "TAG: message") instead of the throwing android.jar
 * stub. Returns the live list of logged lines.
 */
fun stubAndroidLog(): MutableList<String> {
    val lines = mutableListOf<String>()
    mockkStatic(Log::class)
    every { Log.w(any<String>(), any<String>()) } answers { lines += "${firstArg<String>()}: ${secondArg<String>()}"; 0 }
    every { Log.e(any<String>(), any<String>()) } answers { lines += "${firstArg<String>()}: ${secondArg<String>()}"; 0 }
    every { Log.e(any<String>(), any<String>(), any<Throwable>()) } answers { lines += "${firstArg<String>()}: ${secondArg<String>()}"; 0 }
    every { Log.d(any<String>(), any<String>()) } answers { lines += "${firstArg<String>()}: ${secondArg<String>()}"; 0 }
    every { Log.i(any<String>(), any<String>()) } answers { lines += "${firstArg<String>()}: ${secondArg<String>()}"; 0 }
    return lines
}

/** ReadableMap with ReadableNativeMap semantics (deep toHashMap, numbers as Double). */
private class BridgeMap(private val backing: JavaOnlyMap) : ReadableMap by backing {
    override fun toHashMap(): HashMap<String, Any?> =
        HashMap(backing.toHashMap().mapValues { (_, v) -> plainOf(v) })

    override fun toString(): String = backing.toString()
}

/** ReadableArray with ReadableNativeArray semantics (deep toArrayList, numbers as Double). */
private class BridgeArray(private val backing: JavaOnlyArray) : ReadableArray by backing {
    override fun toArrayList(): ArrayList<Any?> = ArrayList(backing.toArrayList().map(::plainOf))

    override fun toString(): String = backing.toString()
}

/** A JS object as the bridge delivers it. Values may be nested Kotlin Maps/Lists. */
fun jsMap(vararg entries: Pair<String, Any?>): ReadableMap =
    BridgeMap(JavaOnlyMap.of(*entries.flatMap { (k, v) -> listOf(k, toJs(v)) }.toTypedArray()))

fun jsMap(map: Map<String, Any?>): ReadableMap = jsMap(*map.toList().toTypedArray())

/** A JS array as the bridge delivers it. */
fun jsArray(vararg items: Any?): ReadableArray =
    BridgeArray(JavaOnlyArray.of(*items.map(::toJs).toTypedArray()))

private fun toJs(value: Any?): Any? = when (value) {
    null, is String, is Boolean, is ReadableMap, is ReadableArray -> value
    is Number -> value.toDouble()
    is Map<*, *> -> jsMap(value.entries.associate { (k, v) -> k.toString() to v })
    is List<*> -> jsArray(*value.toTypedArray())
    else -> error("Not a JS-representable value: $value (${value.javaClass})")
}

private fun plainOf(value: Any?): Any? = when (value) {
    is ReadableMap -> value.toPlain()
    is ReadableArray -> value.toPlain()
    is Number -> value.toDouble()
    else -> value
}

/**
 * What JS would receive: nested Map/List, every number a Double. Works for any ReadableMap
 * (JavaOnlyMap outputs of the converters as well as [jsMap] inputs), so input and output can be
 * compared with plain `assertEquals`.
 */
fun ReadableMap.toPlain(): Map<String, Any?> {
    val out = LinkedHashMap<String, Any?>()
    val keys = keySetIterator()
    while (keys.hasNextKey()) {
        val key = keys.nextKey()
        out[key] = when (getType(key)) {
            ReadableType.Null -> null
            ReadableType.Boolean -> getBoolean(key)
            ReadableType.Number -> getDouble(key)
            ReadableType.String -> getString(key)
            ReadableType.Map -> getMap(key)!!.toPlain()
            ReadableType.Array -> getArray(key)!!.toPlain()
        }
    }
    return out
}

fun ReadableArray.toPlain(): List<Any?> = (0 until size()).map { i ->
    when (getType(i)) {
        ReadableType.Null -> null
        ReadableType.Boolean -> getBoolean(i)
        ReadableType.Number -> getDouble(i)
        ReadableType.String -> getString(i)
        ReadableType.Map -> getMap(i)!!.toPlain()
        ReadableType.Array -> getArray(i)!!.toPlain()
    }
}

/** Navigate a plain map: `out.at("chatPanel", "settings", "startLanguage")`. */
fun Map<String, Any?>.at(vararg path: String): Any? =
    path.fold(this as Any?) { node, key -> (node as? Map<*, *>)?.get(key) }

/**
 * Every key in a plain map tree, as dotted paths, for camelCase assertions. Subtrees under keys
 * in [opaque] (free-form user JSON such as `customPayload`, `json`) are not descended into, and
 * the keys directly under [userKeyed] (e.g. language codes under `messages`) are not reported but
 * their children are.
 */
fun Map<String, Any?>.keyPaths(
    opaque: Set<String> = emptySet(),
    userKeyed: Set<String> = emptySet(),
    prefix: String = "",
    skipOwnKeys: Boolean = false,
): List<Pair<String, String>> = flatMap { (key, value) ->
    val path = if (prefix.isEmpty()) key else "$prefix.$key"
    val own = if (skipOwnKeys) emptyList() else listOf(path to key)
    val children: List<Pair<String, String>> = when {
        key in opaque -> emptyList()
        value is Map<*, *> -> value.asStringKeyed().keyPaths(opaque, userKeyed, path, skipOwnKeys = key in userKeyed)
        value is List<*> -> value.filterIsInstance<Map<*, *>>().flatMap { it.asStringKeyed().keyPaths(opaque, userKeyed, "$path[]") }
        else -> emptyList()
    }
    own + children
}

private fun Map<*, *>.asStringKeyed(): Map<String, Any?> = entries.associate { (k, v) -> k.toString() to v }

/** lowerCamelCase: starts lowercase, letters/digits only (no `_`, `.`, `-`). */
val CAMEL_CASE = Regex("^[a-z][a-zA-Z0-9]*$")
