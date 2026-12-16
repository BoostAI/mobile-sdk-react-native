// Plain JVM. Covers which elements the JS element renderer (BoostAI.setElementRenderer) takes over:
// ElementRendererConfig.fromMap (the object JS passes, as ReadableMap.toHashMap() delivers it),
// ElementRendererConfig.matches, the ElementRenderer registry, and ElementRendererDelegate's
// "null = SDK rendering" answers (no view is built for those, so no Android/React runtime is needed).
//
// Contract (src/types/Commands.ts ElementRendererConfig):
//   - elementTypes defaults to ['json']; an explicit [] matches nothing; names are the lowercase
//     Element.type strings JS sees;
//   - jsonTypes filters json elements on a string payload.json.type, and never affects other types;
//   - no componentName → config rejected;
//   - cleared renderer / non-matching element → delegate returns null without touching the panel;
//   - a JS reload (module invalidate) only clears the renderer that module set.
package com.boostai.reactnative.elements

import kotlinx.serialization.json.Json
import no.boostai.sdk.ChatBackend.Objects.Response.Element
import no.boostai.sdk.ChatBackend.Objects.Response.ElementType
import no.boostai.sdk.ChatBackend.Objects.Response.Payload
import no.boostai.sdk.UI.ChatViewFragment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ElementRendererTest {

    @After
    fun tearDown() = ElementRenderer.clear()

    private fun json(raw: String) = Element(Payload(json = Json.parseToJsonElement(raw)), ElementType.JSON)

    private val text = Element(Payload(text = "Hei"), ElementType.TEXT)
    private val links = Element(Payload(), ElementType.LINKS)

    // ---------- fromMap ----------

    @Test
    fun fromMap_defaultsToJsonElements_allJsonTypes() {
        val config = ElementRendererConfig.fromMap(mapOf("componentName" to "OrderCard"))!!
        assertEquals("OrderCard", config.componentName)
        assertEquals(setOf("json"), config.elementTypes)
        assertNull(config.jsonTypes)
    }

    @Test
    fun fromMap_readsElementTypesAndJsonTypes_explicitNullsAreDefaults() {
        val config = ElementRendererConfig.fromMap(
            mapOf("componentName" to "C", "elementTypes" to listOf("text", "JSON"), "jsonTypes" to listOf("order", "receipt"))
        )!!
        assertEquals(setOf("text", "json"), config.elementTypes)
        assertEquals(setOf("order", "receipt"), config.jsonTypes)

        val withNulls = ElementRendererConfig.fromMap(mapOf("componentName" to "C", "elementTypes" to null, "jsonTypes" to null))!!
        assertEquals(setOf("json"), withNulls.elementTypes)
        assertNull(withNulls.jsonTypes)
    }

    @Test
    fun fromMap_withoutComponentName_isRejected() {
        assertNull(ElementRendererConfig.fromMap(emptyMap()))
        assertNull(ElementRendererConfig.fromMap(mapOf("componentName" to "")))
        assertNull(ElementRendererConfig.fromMap(mapOf("componentName" to 5.0)))
    }

    // ---------- matches ----------

    @Test
    fun default_matchesEveryJsonElement_only() {
        val config = ElementRendererConfig("C")
        assertTrue(config.matches(json("""{"type":"order"}""")))
        assertTrue(config.matches(json("""{"no_type":1}""")))
        assertTrue(config.matches(json("""[1,2]""")))
        assertFalse(config.matches(text))
        assertFalse(config.matches(links))
    }

    @Test
    fun elementTypes_selectOtherTypes_emptyMatchesNothing() {
        val config = ElementRendererConfig("C", elementTypes = setOf("text", "links"))
        assertTrue(config.matches(text))
        assertTrue(config.matches(links))
        assertFalse(config.matches(json("""{"type":"order"}""")))

        val none = ElementRendererConfig.fromMap(mapOf("componentName" to "C", "elementTypes" to emptyList<String>()))!!
        assertFalse(none.matches(json("""{"type":"order"}""")))
        assertFalse(none.matches(text))
    }

    @Test
    fun jsonTypes_filterJsonElementsOnPayloadJsonType() {
        val config = ElementRendererConfig("C", jsonTypes = setOf("order"))
        assertTrue(config.matches(json("""{"type":"order","id":1}""")))
        assertFalse(config.matches(json("""{"type":"receipt"}""")))
        assertFalse(config.matches(json("""{"id":1}""")))
        assertFalse(config.matches(json("""{"type":null}""")))
        assertFalse(config.matches(json("""{"type":{"name":"order"}}""")))
        assertFalse(config.matches(json("""[{"type":"order"}]""")))
        // A number is not the string "1"
        assertFalse(ElementRendererConfig("C", jsonTypes = setOf("1")).matches(json("""{"type":1}""")))
    }

    @Test
    fun jsonTypes_doNotAffectOtherElementTypes() {
        val config = ElementRendererConfig("C", elementTypes = setOf("json", "text"), jsonTypes = setOf("order"))
        assertTrue(config.matches(text))
        assertFalse(config.matches(json("""{"type":"receipt"}""")))
    }

    // ---------- registry ----------

    @Test
    fun registry_configFor_nullWhenClearedOrNotMatching() {
        assertNull(ElementRenderer.configFor(json("""{"type":"order"}""")))

        val config = ElementRendererConfig("C")
        ElementRenderer.set(config, owner = this)
        assertSame(config, ElementRenderer.configFor(json("""{"type":"order"}""")))
        assertNull(ElementRenderer.configFor(text))

        ElementRenderer.clear()
        assertNull(ElementRenderer.configFor(json("""{"type":"order"}""")))
    }

    @Test
    fun registry_clearIfOwnedBy_onlyClearsTheOwnersRenderer() {
        val oldModule = Any()
        val newModule = Any()
        ElementRenderer.set(ElementRendererConfig("Old"), owner = oldModule)
        ElementRenderer.set(ElementRendererConfig("New"), owner = newModule)

        ElementRenderer.clearIfOwnedBy(oldModule)
        assertEquals("New", ElementRenderer.config?.componentName)

        ElementRenderer.clearIfOwnedBy(newModule)
        assertNull(ElementRenderer.config)
    }

    // ---------- delegate ----------

    @Test
    fun delegate_returnsNull_forNonMatchingElements_andWhenCleared_withoutTouchingThePanel() {
        var panelLookups = 0
        val delegate = ElementRendererDelegate { panelLookups++; null as ChatViewFragment? }

        assertNull(delegate.getChatMessagePartView(json("""{"type":"order"}"""), "r-1", false, true))

        ElementRenderer.set(ElementRendererConfig("C", jsonTypes = setOf("order")), owner = this)
        assertNull(delegate.getChatMessagePartView(text, "r-1", false, true))
        assertNull(delegate.getChatMessagePartView(json("""{"type":"receipt"}"""), "r-1", false, true))
        assertEquals(0, panelLookups)

        // A match consults the panel (which has no context here, so the SDK renders it after all)
        assertNull(delegate.getChatMessagePartView(json("""{"type":"order"}"""), "r-1", false, true))
        assertEquals(1, panelLookups)

        ElementRenderer.clear()
        assertNull(delegate.getChatMessagePartView(json("""{"type":"order"}"""), "r-1", false, true))
        assertEquals(1, panelLookups)
    }

    @Test
    fun delegate_keepsTheSdksSettingsAndFeedbackScreens() {
        val delegate = ElementRendererDelegate { null }
        assertNull(delegate.getSettingsFragment())
        assertNull(delegate.getFeedbackFragment())
    }
}
