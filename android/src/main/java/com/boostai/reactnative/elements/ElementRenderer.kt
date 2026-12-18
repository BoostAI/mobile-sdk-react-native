package com.boostai.reactnative.elements

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import no.boostai.sdk.ChatBackend.Objects.Response.Element
import no.boostai.sdk.ChatBackend.Objects.Response.ElementType

/**
 * Which message elements a React Native component renders (`ElementRendererConfig` in TS).
 *
 * @property componentName name the component was registered under with `AppRegistry`
 * @property elementTypes element types to render, as the lowercase names JS sees in `Element.type`
 * @property jsonTypes for `json` elements only: the `payload.json.type` values to render; null = all
 */
data class ElementRendererConfig(
    val componentName: String,
    val elementTypes: Set<String> = DEFAULT_ELEMENT_TYPES,
    val jsonTypes: Set<String>? = null
) {

    /** Whether [element] is rendered by the component rather than by the SDK. */
    fun matches(element: Element): Boolean {
        // Same type names as MessageConverter emits, so JS and native agree on what `json` means
        if (element.type.name.lowercase() !in elementTypes) return false
        if (element.type != ElementType.JSON || jsonTypes == null) return true
        val jsonType = ((element.payload.json as? JsonObject)?.get("type") as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
        return jsonType != null && jsonType in jsonTypes
    }

    companion object {
        val DEFAULT_ELEMENT_TYPES: Set<String> = setOf("json")

        /**
         * Parse the object JS passes to `setElementRenderer` (as `ReadableMap.toHashMap()`).
         * Returns null when it has no `componentName`. A missing `elementTypes` means `['json']`;
         * an explicit empty list matches nothing.
         */
        fun fromMap(map: Map<String, Any?>): ElementRendererConfig? {
            val componentName = (map["componentName"] as? String)?.takeIf { it.isNotBlank() }
                ?: return null
            val elementTypes = (map["elementTypes"] as? List<*>)
                ?.mapNotNull { (it as? String)?.lowercase() }
                ?.toSet()
                ?: DEFAULT_ELEMENT_TYPES
            val jsonTypes = (map["jsonTypes"] as? List<*>)?.mapNotNull { it as? String }?.toSet()
            return ElementRendererConfig(componentName, elementTypes, jsonTypes)
        }
    }
}

/**
 * The element renderer set from JS, shared by every chat panel (embedded `BoostAIChatView`,
 * `openChatModal`, `BoostAIAvatarView`). Panels consult it each time the SDK builds a message
 * element, so a change applies to elements rendered from then on; elements already on screen keep
 * the rendering they got. Main thread only.
 */
object ElementRenderer {

    var config: ElementRendererConfig? = null
        private set

    /** Who set [config]: a JS reload must not clear a renderer the new runtime already set. */
    private var owner: Any? = null

    fun set(config: ElementRendererConfig, owner: Any?) {
        this.config = config
        this.owner = owner
    }

    fun clear() {
        config = null
        owner = null
    }

    fun clearIfOwnedBy(owner: Any) {
        if (this.owner === owner) clear()
    }

    /** The config to render [element] with, or null for the SDK's own rendering. */
    fun configFor(element: Element): ElementRendererConfig? = config?.takeIf { it.matches(element) }
}
