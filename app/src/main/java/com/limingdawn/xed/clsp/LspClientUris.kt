package com.limingdawn.xed.clsp

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.net.URI

/**
 * LLVM 21's path-mapping transport only recognizes file:// URIs.
 * Xed/Java may send file:/ URIs. Map actual protocol URI fields before
 * sending them, not source text or raw compilation-command operands.
 * clangd's reverse mapping still returns client paths in server replies.
 */
internal object LspClientUris {
    private val gson = Gson()

    internal fun mapUri(value: String, mapping: ProjectPathMapping): String {
        if (!value.startsWith("file:", ignoreCase = true)) return value
        val uri = runCatching { URI(value) }.getOrNull() ?: return value
        if (!uri.scheme.equals("file", true) || !uri.authority.isNullOrEmpty() ||
            uri.query != null || uri.fragment != null) return value
        val path = uri.path?.takeIf { it.startsWith("/") } ?: return value
        val mapped = mapping.toServer(path)
        if (mapped == path) return value
        return URI("file", "", mapped, null).toASCIIString()
    }

    fun rewrite(data: ByteArray, mapping: ProjectPathMapping): ByteArray? {
        val message = JsonParser.parseString(data.toString(Charsets.UTF_8))
        if (!message.isJsonObject) return null
        var changed = false
        fun walk(element: JsonElement) {
            when {
                element.isJsonObject -> {
                    val obj = element.asJsonObject
                    for ((key, value) in obj.entrySet().map { it.key to it.value }) {
                        // Text and opaque data may contain arbitrary user content.
                        if (key in setOf("text", "newText", "data", "documentation", "message")) continue
                        val mappedKey = mapUri(key, mapping)
                        if (mappedKey != key) {
                            obj.remove(key)
                            obj.add(mappedKey, value)
                            changed = true
                        }
                        if (value.isJsonPrimitive && value.asJsonPrimitive.isString) {
                            val original = value.asString
                            val mapped = when {
                                key.equals("uri", true) || key.endsWith("Uri", true) -> mapUri(original, mapping)
                                key == "rootPath" -> mapping.toServer(original)
                                else -> original
                            }
                            if (mapped != original) {
                                obj.add(mappedKey, JsonPrimitive(mapped))
                                changed = true
                            }
                        } else walk(value)
                    }
                }
                element.isJsonArray -> element.asJsonArray.forEach { walk(it) }
            }
        }
        val obj = message.asJsonObject
        obj.get("params")?.let { walk(it) }
        obj.get("result")?.let { walk(it) }
        return if (changed) gson.toJson(message).toByteArray(Charsets.UTF_8) else null
    }
}
