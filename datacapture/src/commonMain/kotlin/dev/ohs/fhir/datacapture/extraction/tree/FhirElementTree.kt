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

import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/**
 * A field of a [FhirElementNode]: its JSON name (for a choice, the concrete variant such as
 * `valueQuantity`), its serial descriptor, and whether it holds a list.
 */
internal class FhirField(val name: String, val descriptor: SerialDescriptor, val isList: Boolean) {
  /** The descriptor of one value of this field: the list element's for a list. */
  val valueDescriptor: SerialDescriptor
    get() = if (isList) descriptor.getElementDescriptor(0) else descriptor
}

/**
 * The field named [name] of the element this descriptor describes. A choice element (`value` for
 * `value[x]`) resolves to the variant for [sample]'s type, see [choiceTypeCandidates].
 *
 * @throws IllegalArgumentException if there is no such field, or no variant for [sample]
 */
internal fun SerialDescriptor.fhirField(name: String, sample: Any? = null): FhirField {
  val index = getElementIndex(name)
  if (index != CompositeDecoder.UNKNOWN_NAME) {
    return fieldAt(index)
  }
  val isChoice = (0 until elementsCount).any { getElementName(it).isVariantOf(name) }
  require(isChoice) { "Field '$name' was not found in $serialName" }
  requireNotNull(sample) { "Cannot resolve choice '$name' without a value." }
  val variantIndex =
    choiceTypeCandidates(sample)
      .map { getElementIndex(name + it) }
      .firstOrNull { it != CompositeDecoder.UNKNOWN_NAME }
      ?: throw IllegalArgumentException(
        "Choice field '$name' does not support value type '${sample::class.simpleName}'."
      )
  return fieldAt(variantIndex)
}

private fun SerialDescriptor.fieldAt(index: Int): FhirField {
  val fieldDescriptor = getElementDescriptor(index)
  return FhirField(
    name = getElementName(index),
    descriptor = fieldDescriptor,
    isList = fieldDescriptor.kind == StructureKind.LIST,
  )
}

/** The FHIR data types a choice element (`value[x]`) can take, as they end its variant names. */
private val CHOICE_TYPE_NAMES =
  setOf(
    "Base64Binary",
    "Boolean",
    "Canonical",
    "Code",
    "Date",
    "DateTime",
    "Decimal",
    "Id",
    "Instant",
    "Integer",
    "Markdown",
    "Oid",
    "PositiveInt",
    "String",
    "Time",
    "UnsignedInt",
    "Uri",
    "Url",
    "Uuid",
    "Address",
    "Age",
    "Annotation",
    "Attachment",
    "CodeableConcept",
    "Coding",
    "ContactPoint",
    "Count",
    "Distance",
    "Duration",
    "HumanName",
    "Identifier",
    "Money",
    "Period",
    "Quantity",
    "Range",
    "Ratio",
    "Reference",
    "SampledData",
    "Signature",
    "Timing",
    "ContactDetail",
    "Contributor",
    "DataRequirement",
    "Expression",
    "ParameterDefinition",
    "RelatedArtifact",
    "TriggerDefinition",
    "UsageContext",
    "Dosage",
    "Meta",
  )

/**
 * The choice element that field [fieldName] of this element is a variant of: `value` for
 * `valueQuantity`. Null for a field that is not a choice variant. The descriptor does not mark
 * choices, so one is recognized by at least two fields naming the same element with a data type.
 */
internal fun SerialDescriptor.choiceNameOf(fieldName: String): String? =
  fieldName.indices
    .filter { it > 0 && fieldName[it].isUpperCase() }
    .map { fieldName.take(it) }
    .firstOrNull { choiceName ->
      getElementIndex(choiceName) == CompositeDecoder.UNKNOWN_NAME &&
        fieldName.removePrefix(choiceName) in CHOICE_TYPE_NAMES &&
        (0 until elementsCount).count {
          val name = getElementName(it)
          name.isVariantOf(choiceName) && name.removePrefix(choiceName) in CHOICE_TYPE_NAMES
        } >= 2
    }

private fun String.isVariantOf(name: String) =
  length > name.length && startsWith(name) && this[name.length].isUpperCase()

/** A value in the tree: an element, a list, or a JSON literal (e.g. a primitive). */
internal sealed interface TreeValue {
  fun toJsonElement(): JsonElement
}

/**
 * A FHIR element being built, e.g. a resource or a HumanName, as a mutable JSON tree checked
 * against the kotlin-fhir serial descriptors.
 *
 * kotlin-fhir models are immutable and Kotlin Multiplatform has no reflection, so elements are
 * built here by FHIR name and decoded into the model at the end; the model checks required elements
 * and codes only then.
 */
internal class FhirElementNode(val descriptor: SerialDescriptor) : TreeValue {
  private val values = mutableMapOf<String, TreeValue>()

  /** The field named [name], see [fhirField]. */
  fun field(name: String, sample: Any? = null): FhirField = descriptor.fhirField(name, sample)

  /**
   * The element in complex [field]: a new element appended for a list, or the existing (else new)
   * element for a single field.
   *
   * @throws IllegalArgumentException if [field] is primitive
   */
  fun child(field: FhirField): FhirElementNode {
    require(field.valueDescriptor.kind == StructureKind.CLASS) {
      "Cannot descend into primitive field ${field.name}"
    }
    if (field.isList) {
      return FhirElementNode(field.valueDescriptor).also { listFor(field).values.add(it) }
    }
    return values[field.name] as? FhirElementNode
      ?: FhirElementNode(field.descriptor).also { values[field.name] = it }
  }

  /**
   * Writes [values] into [field]: appended for a list, replacing the value of a single field, which
   * takes exactly one value. A complex value stays an element, so later children merge into it, and
   * is merged into the element already there, if any.
   *
   * @throws IllegalArgumentException if a value cannot be written into [field]
   */
  fun write(field: FhirField, values: List<Any>) {
    val encoded =
      values.map { encodeForField(it, field.valueDescriptor).toTree(field.valueDescriptor) }
    if (field.isList) {
      listFor(field).values.addAll(encoded)
      return
    }
    val value = encoded.single()
    val existing = this.values[field.name]
    if (existing is FhirElementNode && value is FhirElementNode) {
      // Keep the element that anchors and earlier values already point at.
      existing.mergeFrom(value)
    } else {
      this.values[field.name] = value
    }
  }

  /**
   * Merges complex [value] into this element, e.g. a fixed Identifier into the Identifier an item
   * maps to. Its fields are merged into this element's, see [mergeFrom].
   *
   * @throws IllegalArgumentException if [value] is not complex
   */
  fun merge(value: Any) {
    val encoded = encodeForField(value, descriptor).toTree(descriptor)
    require(encoded is FhirElementNode) {
      "Cannot merge ${value::class.simpleName} into ${descriptor.serialName}."
    }
    mergeFrom(encoded)
  }

  /** Merges [other] into this element: elements recursively, lists appended, the rest replaced. */
  private fun mergeFrom(other: FhirElementNode) {
    for ((name, value) in other.values) {
      val existing = values[name]
      when {
        existing is FhirElementNode && value is FhirElementNode -> existing.mergeFrom(value)
        existing is TreeList && value is TreeList -> existing.values.addAll(value.values)
        else -> values[name] = value
      }
    }
  }

  /** The JSON values of [field]: each list element, or its single value. */
  fun valuesOf(field: FhirField): List<JsonElement> =
    when (val value = values[field.name]) {
      null -> emptyList()
      is TreeList -> value.values.map { it.toJsonElement() }
      else -> listOf(value.toJsonElement())
    }

  override fun toJsonElement(): JsonElement = toJsonObject()

  /**
   * This element as JSON, with [resourceType] for a resource. Elements and lists left empty are
   * omitted, as FHIR elements must have content.
   */
  fun toJsonObject(resourceType: String? = null): JsonObject = buildJsonObject {
    resourceType?.let { put("resourceType", JsonPrimitive(it)) }
    for ((name, value) in values) {
      value.toJsonElement().takeUnless { it.isEmpty() }?.let { put(name, it) }
    }
  }

  private fun listFor(field: FhirField): TreeList =
    values[field.name] as? TreeList ?: TreeList().also { values[field.name] = it }

  private companion object {
    /**
     * Converts JSON for a value of [descriptor] into the tree, keeping complex values as elements.
     */
    fun JsonElement.toTree(descriptor: SerialDescriptor): TreeValue =
      when {
        this is JsonObject && descriptor.kind == StructureKind.CLASS ->
          FhirElementNode(descriptor).also { node ->
            for ((name, child) in this) {
              val index = descriptor.getElementIndex(name)
              node.values[name] =
                if (index == CompositeDecoder.UNKNOWN_NAME) {
                  TreeLiteral(child)
                } else {
                  child.toTree(descriptor.getElementDescriptor(index))
                }
            }
          }

        this is JsonArray && descriptor.kind == StructureKind.LIST ->
          TreeList(mapTo(mutableListOf()) { it.toTree(descriptor.getElementDescriptor(0)) })

        else -> TreeLiteral(this)
      }
  }
}

private class TreeList(val values: MutableList<TreeValue> = mutableListOf()) : TreeValue {
  override fun toJsonElement(): JsonElement = buildJsonArray {
    values.map { it.toJsonElement() }.filterNot { it.isEmpty() }.forEach(::add)
  }
}

/** True for JSON that carries no content: null, `{}` or `[]`. */
private fun JsonElement.isEmpty(): Boolean =
  this == JsonNull || (this is JsonObject && isEmpty()) || (this is JsonArray && isEmpty())

private class TreeLiteral(val value: JsonElement) : TreeValue {
  override fun toJsonElement(): JsonElement = value
}
