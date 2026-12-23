package com.prismtv.core.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** Reading JSON as the add-on reads its dicts: a missing or odd field is empty, never an error. */
fun parseJson(text: String?): JsonElement? = try {
    if (text.isNullOrBlank()) null else Json.parseToJsonElement(text)
} catch (e: Exception) {
    null
}

val JsonElement?.obj: JsonObject? get() = this as? JsonObject
val JsonElement?.arr: List<JsonElement> get() = (this as? JsonArray) ?: emptyList()
val JsonElement?.objs: List<JsonObject> get() = arr.mapNotNull { it as? JsonObject }

/** A string, or a number as text; "" for anything else. */
val JsonElement?.str: String
    get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: ""

val JsonElement?.long: Long? get() = (this as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() ?: it.content.toLongOrNull() }
val JsonElement?.int: Int? get() = long?.toInt()
val JsonElement?.double: Double? get() = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }
val JsonElement?.bool: Boolean? get() = (this as? JsonPrimitive)?.booleanOrNull

/** obj["a"] that also works on a missing object. */
operator fun JsonObject?.invoke(key: String): JsonElement? = this?.get(key)
