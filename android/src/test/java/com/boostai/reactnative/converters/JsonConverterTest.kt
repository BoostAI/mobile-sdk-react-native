// Plain JVM (no Robolectric). Arguments.createMap/createArray are stubbed (see testutil/BridgeFixtures.kt).
//
// Covers:
//   JsonConverter.readableMapToJson / readableArrayToJson / anyToJson   (JS -> JsonElement, customPayload)
//   MessageConverter.putJsonValue                                       (JsonElement -> JS, backend-event detail)
//   MessageConverter.putAny                                             (arbitrary SDK value -> JS, UI-event detail)
//
// Contract:
//   - whole JS numbers reach the SDK as JSON integers (`5`, `12345678901`, not `5.0`), fractional
//     numbers stay doubles — iOS JSONSerialization parity;
//   - JSON integers outside Int range (e.g. 2^53-1) and exponent literals reach JS as numbers (via
//     Long/Double), never as strings.
//
// RN-bridge limitation: JS has one number type, so on the way IN every number is a Double (5 arrives
// as 5.0) and on the way OUT putInt/putDouble are indistinguishable (JavaOnlyMap stores both as
// Double). Number "fidelity" therefore means: type stays Number, value is exact, and integral values
// serialise to the backend without a fractional part.
package com.boostai.reactnative.converters

import com.boostai.reactnative.testutil.jsArray
import com.boostai.reactnative.testutil.jsMap
import com.boostai.reactnative.testutil.stubArgumentsWithJavaOnly
import com.boostai.reactnative.testutil.toPlain
import com.facebook.react.bridge.JavaOnlyMap
import com.facebook.react.bridge.ReadableType
import io.mockk.unmockkAll
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JsonConverterTest {

    @Before
    fun setUp() = stubArgumentsWithJavaOnly()

    @After
    fun tearDown() = unmockkAll()

    // ---------- JS → JsonElement (customPayload, start/resume options) ----------

    @Test
    fun nullInputs_giveNull() {
        assertNull(JsonConverter.readableMapToJson(null))
        assertNull(JsonConverter.readableArrayToJson(null))
    }

    @Test
    fun readableMapToJson_preservesNestedObjectsArraysNullsAndBooleans() {
        val input = jsMap(
            "tenant" to "customer-x",
            "flag" to true,
            "none" to null,
            "emptyObject" to emptyMap<String, Any?>(),
            "emptyList" to emptyList<Any?>(),
            "nested" to mapOf("list" to listOf(1, "a", null, mapOf("deep" to false))),
        )

        val expected = buildJsonObject {
            put("tenant", "customer-x")
            put("flag", true)
            put("none", JsonNull)
            putJsonObject("emptyObject") {}
            putJsonArray("emptyList") {}
            putJsonObject("nested") {
                putJsonArray("list") {
                    add(JsonPrimitive(1))
                    add(JsonPrimitive("a"))
                    add(JsonNull)
                    add(buildJsonObject { put("deep", false) })
                }
            }
        }
        assertEquals(expected, JsonConverter.readableMapToJson(input))
    }

    @Test
    fun readableArrayToJson_keepsOrderAndTypes() {
        assertEquals(
            buildJsonArray { add(JsonPrimitive("a")); add(JsonPrimitive(2)); add(JsonNull); add(JsonPrimitive(true)) },
            JsonConverter.readableArrayToJson(jsArray("a", 2, null, true)),
        )
    }

    // `{count: 5}` arrives from the bridge as 5.0 but must reach the backend as `5`.
    @Test
    fun wholeJsNumbers_serialiseAsJsonIntegers() {
        val json = JsonConverter.readableMapToJson(
            jsMap("count" to 5, "id" to 1675700, "neg" to -3, "beyondInt" to 12_345_678_901L, "zero" to 0)
        )!!.jsonObject
        // Compare literal content (key order of the JsonObject follows a HashMap, so no toString()).
        assertEquals("5", json["count"]!!.jsonPrimitive.content)
        assertEquals("1675700", json["id"]!!.jsonPrimitive.content)
        assertEquals("-3", json["neg"]!!.jsonPrimitive.content)
        assertEquals("12345678901", json["beyondInt"]!!.jsonPrimitive.content)
        assertEquals("0", json["zero"]!!.jsonPrimitive.content)
    }

    @Test
    fun fractionalAndHugeNumbers_stayDoubles_safeIntegersStayIntegers() {
        val json = JsonConverter.readableMapToJson(
            jsMap(
                "half" to 1.5,
                "maxSafe" to 9_007_199_254_740_991.0, // 2^53 - 1
                "beyondSafe" to 1.152921504606847E18, // 2^60: not exactly representable as an int
                "tiny" to 1e-7,
            )
        )!!.jsonObject
        assertEquals("1.5", json["half"]!!.jsonPrimitive.content)
        assertEquals("9007199254740991", json["maxSafe"]!!.jsonPrimitive.content)
        assertTrue(json["beyondSafe"]!!.jsonPrimitive.content.contains("E"))
        assertEquals(1e-7, json["tiny"]!!.jsonPrimitive.content.toDouble(), 0.0)
    }

    @Test
    fun anyToJson_nonJsonTypes_fallBackToString_integralTypesStayIntegers() {
        assertEquals(JsonPrimitive("https://example.com"), JsonConverter.anyToJson(java.net.URI("https://example.com")))
        assertEquals(JsonPrimitive(7), JsonConverter.anyToJson(7))
        assertEquals(JsonPrimitive(7L), JsonConverter.anyToJson(7L))
        assertEquals(JsonNull, JsonConverter.anyToJson(null))
    }

    // ---------- JsonElement → JS (MessageConverter.putJsonValue) ----------

    @Test
    fun putJsonValue_nullElement_putsExplicitNull() {
        val out = JavaOnlyMap()
        MessageConverter.putJsonValue(out, "detail", null)
        assertTrue(out.hasKey("detail"))
        assertTrue(out.isNull("detail"))
    }

    @Test
    fun putJsonValue_preservesShapes_andNeverRetypesStrings() {
        val element = Json.parseToJsonElement(
            """{"a":{"b":[1,2.5,"3",true,null,{"c":"d"}]},"s":"true","n":"123","snake_key":"kept","empty":[]}"""
        )
        val out = JavaOnlyMap()
        MessageConverter.putJsonValue(out, "detail", element)

        assertEquals(
            mapOf(
                "a" to mapOf("b" to listOf(1.0, 2.5, "3", true, null, mapOf("c" to "d"))),
                "s" to "true",       // a JSON string that looks like a bool stays a string
                "n" to "123",        // a JSON string that looks like a number stays a string
                "snake_key" to "kept", // user JSON keys are passed through untouched
                "empty" to emptyList<Any?>(),
            ),
            out.toPlain()["detail"],
        )
    }

    @Test
    fun putJsonValue_topLevelPrimitivesAndArrays() {
        val out = JavaOnlyMap()
        MessageConverter.putJsonValue(out, "s", JsonPrimitive("x"))
        MessageConverter.putJsonValue(out, "i", JsonPrimitive(7))
        MessageConverter.putJsonValue(out, "b", JsonPrimitive(false))
        MessageConverter.putJsonValue(out, "n", JsonNull)
        MessageConverter.putJsonValue(out, "arr", JsonArray(listOf(JsonPrimitive(1), JsonPrimitive("two"))))
        assertEquals(
            mapOf("s" to "x", "i" to 7.0, "b" to false, "n" to null, "arr" to listOf(1.0, "two")),
            out.toPlain(),
        )
    }

    // Integers that don't fit an Int (backend ids, epoch millis) and exponent literals must reach
    // JS as numbers, not strings.
    @Test
    fun putJsonValue_largeIntegersAndExponents_areNumbers_notStrings() {
        val element = Json.parseToJsonElement("""{"maxSafe":9007199254740991,"millis":1797330030123,"exp":1e3}""")
        val out = JavaOnlyMap()
        MessageConverter.putJsonValue(out, "v", element)
        val v = out.getMap("v")!!
        listOf("maxSafe", "millis", "exp").forEach { assertEquals(it, ReadableType.Number, v.getType(it)) }
        assertEquals(9_007_199_254_740_991.0, v.getDouble("maxSafe"), 0.0)
        assertEquals(1_797_330_030_123.0, v.getDouble("millis"), 0.0)
        assertEquals(1000.0, v.getDouble("exp"), 0.0)
    }

    @Test
    fun roundTrip_jsToJsonAndBack_isLossless() {
        val input = jsMap(
            "tenant" to "customer-x",
            "count" to 5,
            "ratio" to 0.25,
            "flags" to listOf(true, false, null),
            "nested" to mapOf("list" to listOf(1, "a", mapOf("deep" to null))),
        )
        val out = JavaOnlyMap()
        MessageConverter.putJsonValue(out, "v", JsonConverter.readableMapToJson(input))
        assertEquals(input.toPlain(), out.getMap("v")!!.toPlain())
    }

    // ---------- Arbitrary SDK values → JS (MessageConverter.putAny, UI-event detail) ----------

    @Test
    fun putAny_keepsJsonCompatibleShapes_andStringifiesTheRest() {
        val out = JavaOnlyMap()
        MessageConverter.putAny(out, "list", listOf("customer-x", "premium")) // filterValuesChanged detail
        MessageConverter.putAny(out, "map", mapOf("k" to 1, "n" to null))
        MessageConverter.putAny(out, "int", 3)
        MessageConverter.putAny(out, "long", 12_345_678_901L)
        MessageConverter.putAny(out, "dbl", 2.5)
        MessageConverter.putAny(out, "bool", true)
        MessageConverter.putAny(out, "nul", null)
        MessageConverter.putAny(out, "json", Json.parseToJsonElement("""{"a":[1]}"""))
        MessageConverter.putAny(out, "array", arrayOf<Any>("x", 1))
        MessageConverter.putAny(out, "uri", java.net.URI("https://example.com/a"))

        assertEquals(
            mapOf(
                "list" to listOf("customer-x", "premium"),
                "map" to mapOf("k" to 1.0, "n" to null),
                "int" to 3.0,
                "long" to 12_345_678_901.0,
                "dbl" to 2.5,
                "bool" to true,
                "nul" to null,
                "json" to mapOf("a" to listOf(1.0)),
                "array" to listOf("x", 1.0),
                "uri" to "https://example.com/a",
            ),
            out.toPlain(),
        )
        assertFalse(out.getType("long") == ReadableType.String)
    }
}
