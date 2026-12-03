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
package dev.ohs.fhir.datacapture.extraction.definition

import co.touchlab.kermit.Logger
import com.ionspin.kotlin.bignum.decimal.BigDecimal
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.datacapture.fhirpath.FhirPathService
import dev.ohs.fhir.fhirpath.types.FhirPathDate
import dev.ohs.fhir.fhirpath.types.FhirPathDateTime
import dev.ohs.fhir.fhirpath.types.FhirPathDecimal
import dev.ohs.fhir.fhirpath.types.FhirPathQuantity
import dev.ohs.fhir.fhirpath.types.FhirPathTime
import dev.ohs.fhir.model.r4.Coding
import dev.ohs.fhir.model.r4.Element
import dev.ohs.fhir.model.r4.Quantity
import dev.ohs.fhir.model.r4.Reference
import dev.ohs.fhir.model.r4.String as FhirString
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/**
 * Writes extracted answer/fixed/calculated values into the StructureDefinition path named by
 * `Questionnaire.item.definition` or `definitionExtractValue.definition`.
 *
 * This implements the spec rule that intermediate resource elements do not need matching
 * Questionnaire items; the extractor creates the missing backbone/data type objects as needed and
 * only enforces cardinality when the target leaf is singular.
 */
internal fun writeValuesToDefinitionPath(
  anchor: AnchorContext,
  fullPath: List<String>,
  rawValues: List<Any>,
  failOnMultipleValuesForSingularElement: Boolean = false,
) {
  if (fullPath == anchor.path) {
    // The anchor's own element, e.g. a fixed Identifier on a group mapped to `Patient.identifier`.
    val value = singleValue(rawValues, fullPath, failOnMultipleValuesForSingularElement)
    val encoded =
      encodeValueForField(value, anchor.descriptor).toMutableJsonValue(anchor.descriptor)
    require(encoded is MutableJsonObject) {
      "Cannot write ${value::class.simpleName} into element '${fullPath.joinToString(".")}'."
    }
    anchor.node.values.putAll(encoded.values)
    return
  }
  val parent = ensureDefinitionPathAnchor(anchor, fullPath.dropLast(1))
  val currentNode = parent.node
  val leafFieldInfo = findFieldInfo(parent.descriptor, fullPath.last(), rawValues)
  val leafName = leafFieldInfo.jsonName

  if (leafFieldInfo.isList) {
    val elementDescriptor = leafFieldInfo.descriptor.getElementDescriptor(0)
    val existingArray = currentNode.values[leafName] as? MutableJsonArray
    val targetArray = existingArray ?: MutableJsonArray().also { currentNode.values[leafName] = it }
    for (rawValue in rawValues) {
      targetArray.values.add(
        encodeValueForField(rawValue, elementDescriptor).toMutableJsonValue(elementDescriptor)
      )
    }
    return
  }

  val singularElementValue =
    singleValue(rawValues, fullPath, failOnMultipleValuesForSingularElement)
  currentNode.values[leafName] =
    encodeValueForField(singularElementValue, leafFieldInfo.descriptor)
      .toMutableJsonValue(leafFieldInfo.descriptor)
}

/**
 * The one value for the single-value element at [fullPath]. SDC treats several answers for a
 * single-value element as an error, so with [failOnMultipleValues] the whole extraction fails.
 * Otherwise (several values from a `definitionExtractValue` expression) the first value is kept
 * with a warning.
 */
private fun singleValue(
  rawValues: List<Any>,
  fullPath: List<String>,
  failOnMultipleValues: Boolean,
): Any {
  if (rawValues.size > 1 && failOnMultipleValues) {
    throw InvalidExtractionInputException(
      "Element '${fullPath.joinToString(".")}' holds a single value but received " +
        "${rawValues.size} answers."
    )
  }
  if (rawValues.size > 1) {
    Logger.w(
      "Element '${fullPath.joinToString(".")}' has cardinality 0..1/1..1 but received " +
        "${rawValues.size} answers. Using the first answer and discarding the rest."
    )
  }
  return rawValues.first()
}

/**
 * Converts an encoded value for a field of [descriptor] into the mutable tree. Complex values
 * become [MutableJsonObject]s, so a later write to one of their children (e.g. `maritalStatus.text`
 * after a fixed `maritalStatus`) merges into the value instead of replacing it.
 */
private fun JsonElement.toMutableJsonValue(descriptor: SerialDescriptor): MutableJsonValue =
  when {
    this is JsonObject && descriptor.kind == StructureKind.CLASS ->
      MutableJsonObject(descriptor).also { node ->
        for ((key, child) in this) {
          val index = descriptor.getElementIndex(key)
          node.values[key] =
            if (index == CompositeDecoder.UNKNOWN_NAME) {
              MutableJsonLiteral(child)
            } else {
              child.toMutableJsonValue(descriptor.getElementDescriptor(index))
            }
        }
      }

    this is JsonArray && descriptor.kind == StructureKind.LIST ->
      MutableJsonArray(
        mapTo(mutableListOf()) { it.toMutableJsonValue(descriptor.getElementDescriptor(0)) }
      )

    else -> MutableJsonLiteral(this)
  }

private fun encodeValueForField(rawValue: Any, fieldDescriptor: SerialDescriptor): JsonElement {
  // Promotions: bare value -> a structurally different but compatible target field.
  // These are shape decisions, not encodings, so they still need to live here.
  if (
    fieldDescriptor.kind == StructureKind.CLASS &&
      isCodeableConceptShaped(fieldDescriptor) &&
      rawValue is Coding
  ) {
    return buildJsonObject {
      put(
        "coding",
        buildJsonArray {
          add(FhirPathService.toJsonElement(rawValue, path = fieldDescriptor.serialName))
        },
      )
    }
  }

  // Answers arrive as FHIR `string` elements, expression results as Kotlin strings.
  val stringValue = (rawValue as? FhirString)?.value ?: rawValue as? String
  if (
    fieldDescriptor.kind == StructureKind.CLASS &&
      isReferenceShaped(fieldDescriptor) &&
      stringValue != null
  ) {
    return buildJsonObject { put("reference", JsonPrimitive(stringValue)) }
  }

  // Encode once via the shared serializer, then flatten to a sub-field if the target is
  // primitive. No per-type re-implementation of what toJsonElement already knows how to do.
  val encoded = FhirPathService.toJsonElement(rawValue, path = fieldDescriptor.serialName)

  if (fieldDescriptor.kind is PrimitiveKind && encoded is JsonObject) {
    val flattenedKey =
      when (rawValue) {
        is Coding -> "code"
        is Reference -> "reference"
        is Quantity -> "value".takeIf { fieldDescriptor.serialName.endsWith(".value") }
        else -> null
      }
    return flattenedKey?.let { encoded[it] }
      ?: throw IllegalArgumentException(
        "Cannot write ${rawValue::class.simpleName} into primitive element " +
          "'${fieldDescriptor.serialName}'."
      )
  }

  return encoded
}

/**
 * Creates the elements from [parentAnchor] down to [anchorPath] and returns the last one.
 *
 * Each list element on the way is a new element. Per the SDC mapping table, an item or value below
 * a list element creates its own element (e.g. `Patient.identifier.value` creates an Identifier);
 * values share one only through a common anchor: a group mapped to that element, or the same item.
 * A single-value element on the way is reused.
 */
internal fun ensureDefinitionPathAnchor(
  parentAnchor: AnchorContext,
  anchorPath: List<String>,
): AnchorContext {
  require(anchorPath.startsWithPath(parentAnchor.path)) {
    "Anchor path '${anchorPath.joinToString(".")}' must extend parent anchor " +
      "'${parentAnchor.path.joinToString(".")}'."
  }

  val relativePath = anchorPath.drop(parentAnchor.path.size)

  var currentNode = parentAnchor.node
  var currentDescriptor = parentAnchor.descriptor

  for (segment in relativePath) {
    currentNode = ensureObjectChild(currentNode, findFieldInfo(currentDescriptor, segment))
    currentDescriptor = currentNode.descriptor
  }

  return AnchorContext(path = anchorPath, node = currentNode, descriptor = currentDescriptor)
}

private fun ensureObjectChild(
  currentNode: MutableJsonObject,
  fieldInfo: FieldInfo,
): MutableJsonObject {
  if (fieldInfo.isList) {
    val array =
      (currentNode.values[fieldInfo.jsonName] as? MutableJsonArray)
        ?: MutableJsonArray().also { currentNode.values[fieldInfo.jsonName] = it }
    val objectValue = MutableJsonObject(fieldInfo.descriptor.getElementDescriptor(0))
    array.values.add(objectValue)
    return objectValue
  }

  val existing = currentNode.values[fieldInfo.jsonName] as? MutableJsonObject
  if (existing != null) {
    return existing
  }
  require(fieldInfo.descriptor.kind == StructureKind.CLASS) {
    "Cannot descend into primitive field ${fieldInfo.jsonName}"
  }
  return MutableJsonObject(fieldInfo.descriptor).also {
    currentNode.values[fieldInfo.jsonName] = it
  }
}

/**
 * Resolves one StructureDefinition path segment to the field it maps to in the generated FHIR JSON
 * shape, handling choice-typed elements (e.g. `value[x]`) by picking the concrete variant matching
 * [rawValues].
 */
internal fun findFieldInfo(
  descriptor: SerialDescriptor,
  requestedName: String,
  rawValues: List<Any> = emptyList(),
): FieldInfo {
  val directIndex = descriptor.getElementIndex(requestedName)
  if (directIndex != CompositeDecoder.UNKNOWN_NAME) {
    val directDescriptor = descriptor.getElementDescriptor(directIndex)
    if (isChoiceContainer(requestedName, directDescriptor)) {
      val childName = resolveChoiceChildName(requestedName, directDescriptor, rawValues)
      val childIndex = directDescriptor.getElementIndex(childName)
      return FieldInfo(
        jsonName = childName,
        descriptor = directDescriptor.getElementDescriptor(childIndex),
        isList = false,
      )
    }
    return FieldInfo(
      jsonName = requestedName,
      descriptor = directDescriptor,
      isList = directDescriptor.kind == StructureKind.LIST,
    )
  }

  val flatChoiceCandidateNames =
    (0 until descriptor.elementsCount).map(descriptor::getElementName).filter { candidateName ->
      candidateName.startsWith(requestedName) &&
        candidateName.length > requestedName.length &&
        candidateName[requestedName.length].isUpperCase()
    }
  if (flatChoiceCandidateNames.isNotEmpty()) {
    val childName = resolveFlatChoiceChildName(requestedName, flatChoiceCandidateNames, rawValues)
    val childIndex = descriptor.getElementIndex(childName)
    return FieldInfo(
      jsonName = childName,
      descriptor = descriptor.getElementDescriptor(childIndex),
      isList = descriptor.getElementDescriptor(childIndex).kind == StructureKind.LIST,
    )
  }

  repeat(descriptor.elementsCount) { index ->
    val candidateName = descriptor.getElementName(index)
    val candidateDescriptor = descriptor.getElementDescriptor(index)
    if (!isChoiceContainer(candidateName, candidateDescriptor)) {
      return@repeat
    }
    val childIndex = candidateDescriptor.getElementIndex(requestedName)
    if (childIndex != CompositeDecoder.UNKNOWN_NAME) {
      return FieldInfo(
        jsonName = requestedName,
        descriptor = candidateDescriptor.getElementDescriptor(childIndex),
        isList = false,
      )
    }
  }

  error("Field '$requestedName' was not found in descriptor ${descriptor.serialName}")
}

private fun isChoiceContainer(fieldName: String, descriptor: SerialDescriptor): Boolean {
  if (descriptor.kind != StructureKind.CLASS || descriptor.elementsCount == 0) {
    return false
  }
  return (0 until descriptor.elementsCount).all { childIndex ->
    val childName = descriptor.getElementName(childIndex)
    childName.startsWith(fieldName) || childName.startsWith("_$fieldName")
  }
}

private fun resolveChoiceChildName(
  fieldName: String,
  descriptor: SerialDescriptor,
  rawValues: List<Any>,
): String {
  val rawValue =
    rawValues.firstOrNull() ?: error("Cannot resolve choice for '$fieldName' without a value.")
  return pickChoiceChildName(fieldName, rawValue) { candidate ->
    descriptor.getElementIndex(candidate) != CompositeDecoder.UNKNOWN_NAME
  }
}

private fun resolveFlatChoiceChildName(
  fieldName: String,
  candidateNames: List<String>,
  rawValues: List<Any>,
): String {
  val rawValue =
    rawValues.firstOrNull() ?: error("Cannot resolve choice for '$fieldName' without a value.")
  return pickChoiceChildName(fieldName, rawValue) { candidate -> candidate in candidateNames }
}

/**
 * Picks the choice variant for [rawValue], falling back to a wider type when the choice has no
 * variant for the value's own type:
 * - `Coding` to `CodeableConcept` (e.g. R4 `Observation.value[x]`); [encodeValueForField] then
 *   wraps the Coding.
 * - `Date` to `DateTime` (e.g. R4 `Observation.effective[x]`); a date is a valid dateTime.
 */
private fun pickChoiceChildName(
  fieldName: String,
  rawValue: Any,
  isSupported: (String) -> Boolean,
): String {
  val suffix = choiceTypeSuffix(rawValue)
  val suffixes = listOfNotNull(suffix, CHOICE_TYPE_FALLBACKS[suffix])
  return suffixes.map { "$fieldName$it" }.firstOrNull(isSupported)
    ?: throw IllegalArgumentException(
      "Choice field '$fieldName' does not support value type '$suffix'."
    )
}

private val CHOICE_TYPE_FALLBACKS = mapOf("Coding" to "CodeableConcept", "Date" to "DateTime")

/**
 * The FHIR type name of [rawValue], used as the choice suffix (`value` + `Quantity`). FHIR model
 * classes are generated with their FHIR type names, so their class name is used; FHIRPath results
 * and Kotlin values are mapped explicitly.
 */
private fun choiceTypeSuffix(rawValue: Any): String =
  when (rawValue) {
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

    is Element -> rawValue::class.simpleName

    else -> null
  } ?: throw IllegalArgumentException("Unsupported choice value type ${rawValue::class}")

/**
 * Structural (not type-identity) checks used only for the bare-value promotions above.
 *
 * At this point the code only has the target field's [SerialDescriptor] to go on, not its concrete
 * FHIR class, so "does this descriptor declare the element a CodeableConcept/Reference would have"
 * is the best available signal. This is deliberately approximate: it can misfire if an unrelated
 * complex type ever declares an element literally named `coding` or `reference`.
 */
private fun isCodeableConceptShaped(descriptor: SerialDescriptor): Boolean =
  descriptor.kind == StructureKind.CLASS &&
    descriptor.getElementIndex("coding") != CompositeDecoder.UNKNOWN_NAME

private fun isReferenceShaped(descriptor: SerialDescriptor): Boolean =
  descriptor.kind == StructureKind.CLASS &&
    descriptor.getElementIndex("reference") != CompositeDecoder.UNKNOWN_NAME
