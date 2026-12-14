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

/** Wider choice types to try when a choice element has no variant for a value's own type. */
private val CHOICE_TYPE_FALLBACKS = mapOf("Coding" to "CodeableConcept", "Date" to "DateTime")

/**
 * The choice-variant suffixes to try for [value], most specific first: its FHIR type name, e.g.
 * `Quantity` for `valueQuantity`, then a wider type it converts to. A Coding goes into a
 * CodeableConcept, and a date is a valid dateTime (e.g. R4 `Observation.effective[x]` has no date
 * variant).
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
 * Encodes an answer, fixed or FHIRPath [value] as FHIR JSON for an element whose serial descriptor
 * is [descriptor], converting it when its type differs:
 * - a Coding into a CodeableConcept wraps it, and into a primitive (e.g. a `code`) keeps its code;
 * - a string into a CodeableConcept becomes its `text`, e.g. a free-text open-choice answer;
 * - a string into a Reference becomes its `reference`, and a Reference into a primitive keeps it;
 * - a Quantity into a decimal keeps its value;
 * - a number or boolean into a string element becomes its text.
 *
 * A complex element's descriptor is named after its FHIR type (e.g. `CodeableConcept`); a
 * primitive's is not, so primitive targets are told apart only where needed (`FhirDecimal`).
 *
 * @throws IllegalArgumentException if [value] cannot be written into such an element
 */
internal fun encodeForElement(value: Any, descriptor: SerialDescriptor): JsonElement {
  if (descriptor.serialName == "CodeableConcept" && value is Coding) {
    return buildJsonObject { put("coding", buildJsonArray { add(toFhirJson(value, descriptor)) }) }
  }
  // Answers arrive as FHIR `string` elements, expression results as Kotlin strings.
  val string = (value as? FhirString)?.value ?: value as? String
  if (descriptor.serialName == "CodeableConcept" && string != null) {
    return buildJsonObject { put("text", JsonPrimitive(string)) }
  }
  if (descriptor.serialName == "Reference" && string != null) {
    return buildJsonObject { put("reference", JsonPrimitive(string)) }
  }

  val encoded = toFhirJson(value, descriptor)
  if (
    descriptor.kind == PrimitiveKind.STRING &&
      encoded is JsonPrimitive &&
      encoded !is JsonNull &&
      !encoded.isString
  ) {
    // E.g. an integer answer for `Identifier.value`: a string element takes a JSON string.
    return JsonPrimitive(encoded.content)
  }
  if (descriptor.kind == StructureKind.CLASS && encoded !is JsonNull) {
    // Fail here, where only this value is skipped, not when the whole resource is decoded.
    val unknownField = (encoded as? JsonObject)?.keys?.firstOrNull { !descriptor.hasField(it) }
    require(encoded is JsonObject && unknownField == null) {
      "Cannot write ${value::class.simpleName} into element '${descriptor.serialName}'."
    }
  }
  if (descriptor.kind !is PrimitiveKind || encoded !is JsonObject) {
    return encoded
  }
  val keptField =
    when (value) {
      is Coding -> "code"

      is Reference -> "reference"

      is Quantity,
      is FhirPathQuantity -> "value".takeIf { descriptor.serialName == "FhirDecimal" }

      else -> null
    }
  return keptField?.let { encoded[it] }
    ?: throw IllegalArgumentException(
      "Cannot write ${value::class.simpleName} into primitive element '${descriptor.serialName}'."
    )
}

/** [value] as FHIR JSON, as is; [descriptor] names it in error messages. */
private fun toFhirJson(value: Any, descriptor: SerialDescriptor): JsonElement =
  FhirPathService.toJsonElement(value, path = descriptor.serialName)

private fun SerialDescriptor.hasField(name: String): Boolean =
  getElementIndex(name) != CompositeDecoder.UNKNOWN_NAME
