/*
 * Copyright 2026 Open Health Stack Foundation
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.ohs.fhir.datacapture.extraction.tree

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import dev.ohs.fhir.datacapture.fhirpath.FhirPathService
import dev.ohs.fhir.datacapture.fhirpath.fhirTypeNameOrNull
import dev.ohs.fhir.fhirpath.types.FhirPathDate
import dev.ohs.fhir.fhirpath.types.FhirPathDateTime
import dev.ohs.fhir.fhirpath.types.FhirPathDecimal
import dev.ohs.fhir.fhirpath.types.FhirPathQuantity
import dev.ohs.fhir.fhirpath.types.FhirPathTime
import dev.ohs.fhir.model.r4.Coding
import dev.ohs.fhir.model.r4.Quantity
import dev.ohs.fhir.model.r4.Reference
import dev.ohs.fhir.model.r4.String as FhirString
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

// Conversions of answer, fixed and FHIRPath values into FHIR JSON for a target element. A complex
// element's serial descriptor is named after its FHIR type (e.g. `CodeableConcept`); a primitive's
// is not, so primitive targets are told apart only where needed (`FhirDecimal`).

/** Wider choice types to try when a choice element has no variant for a value's own type. */
private val CHOICE_TYPE_FALLBACKS = mapOf("Coding" to "CodeableConcept", "Date" to "DateTime")

/**
 * The choice-variant suffixes to try for [value], most specific first: its FHIR type name (`value`
 * + `Quantity`), then a wider type it converts to. A Coding goes into a CodeableConcept, and a date
 *   is a valid dateTime (e.g. R4 `Observation.effective[x]` has no date variant).
 *
 * @throws IllegalArgumentException if [value] has no FHIR type
 */
internal fun choiceTypeCandidates(value: Any): List<String> {
  val typeName = fhirTypeName(value)
  return listOfNotNull(typeName, CHOICE_TYPE_FALLBACKS[typeName])
}

private fun fhirTypeName(value: Any): String =
  when (value) {
    is Boolean -> "Boolean"

    is Int,
    is Long -> "Integer"

    is BigDecimal,
    is FhirPathDecimal -> "Decimal"

    is String -> "String"

    is FhirPathDate -> "Date"

    is FhirPathDateTime -> "DateTime"

    is FhirPathTime -> "Time"

    is FhirPathQuantity -> "Quantity"

    else -> fhirTypeNameOrNull(value)
  } ?: throw IllegalArgumentException("Unsupported choice value type ${value::class}")

/**
 * Encodes [value] for an element whose serial descriptor is [target], converting it when its type
 * differs:
 * - a Coding into a CodeableConcept wraps it, and into a primitive (e.g. a `code`) keeps its code;
 * - a string into a CodeableConcept becomes its `text`, e.g. a free-text open-choice answer;
 * - a string into a Reference becomes its `reference`, and a Reference into a primitive keeps it;
 * - a Quantity into a decimal keeps its value;
 * - a number or boolean into a string element becomes its text.
 *
 * @throws IllegalArgumentException if [value] cannot be written into [target]
 */
internal fun encodeForField(value: Any, target: SerialDescriptor): JsonElement {
  if (target.serialName == "CodeableConcept" && value is Coding) {
    return buildJsonObject { put("coding", buildJsonArray { add(encode(value, target)) }) }
  }
  // Answers arrive as FHIR `string` elements, expression results as Kotlin strings.
  val string = (value as? FhirString)?.value ?: value as? String
  if (target.serialName == "CodeableConcept" && string != null) {
    return buildJsonObject { put("text", JsonPrimitive(string)) }
  }
  if (target.serialName == "Reference" && string != null) {
    return buildJsonObject { put("reference", JsonPrimitive(string)) }
  }

  val encoded = encode(value, target)
  if (
    target.kind == PrimitiveKind.STRING &&
      encoded is JsonPrimitive &&
      encoded !is JsonNull &&
      !encoded.isString
  ) {
    // E.g. an integer answer for `Identifier.value`: a string element takes a JSON string.
    return JsonPrimitive(encoded.content)
  }
  if (target.kind == StructureKind.CLASS && encoded !is JsonNull) {
    // Fail here, where only this value is skipped, not when the whole resource is decoded.
    val unknownField = (encoded as? JsonObject)?.keys?.firstOrNull { !target.hasField(it) }
    require(encoded is JsonObject && unknownField == null) {
      "Cannot write ${value::class.simpleName} into element '${target.serialName}'."
    }
  }
  if (target.kind !is PrimitiveKind || encoded !is JsonObject) {
    return encoded
  }
  val keptField =
    when (value) {
      is Coding -> "code"

      is Reference -> "reference"

      is Quantity,
      is FhirPathQuantity -> "value".takeIf { target.serialName == "FhirDecimal" }

      else -> null
    }
  return keptField?.let { encoded[it] }
    ?: throw IllegalArgumentException(
      "Cannot write ${value::class.simpleName} into primitive element '${target.serialName}'."
    )
}

private fun encode(value: Any, target: SerialDescriptor): JsonElement =
  FhirPathService.toJsonElement(value, path = target.serialName)

private fun SerialDescriptor.hasField(name: String): Boolean =
  getElementIndex(name) != CompositeDecoder.UNKNOWN_NAME
