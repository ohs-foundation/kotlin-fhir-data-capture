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
import dev.ohs.fhir.datacapture.extensions.isGroup
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.datacapture.extraction.tree.choiceNameOf
import dev.ohs.fhir.datacapture.extraction.tree.fhirField
import dev.ohs.fhir.model.r4.Questionnaire

// Element paths here are lists of JSON field names below the resource, e.g. `[name, family]` for
// `Patient.name.family`, see [ParsedDefinition.elementPath].

/**
 * Writes [values] into the element at [elementPath], creating the elements between [anchor] and it.
 *
 * [answersOf] is set when [values] are an item's answers: several answers for a single-value
 * element then fail the extraction, also when they come from several items, see
 * [ExtractedResource.requireUnansweredSingleValueField]. Otherwise, for the result of a
 * `definitionExtractValue` expression, the first value is kept with a warning.
 */
internal fun writeValues(
  anchor: ElementAnchor,
  elementPath: List<String>,
  values: List<Any>,
  answersOf: ExtractedResource? = null,
) {
  val failOnMultipleValues = answersOf != null
  if (elementPath == anchor.path) {
    // The anchor's own element, e.g. a fixed Identifier on a group mapped to `Patient.identifier`.
    anchor.node.mergeValue(singleValue(values, elementPath, failOnMultipleValues))
    return
  }
  val parent = extendAnchor(anchor, elementPath.dropLast(1)).node
  val field = parent.field(elementPath.last(), sample = values.first())
  if (field.isList) {
    parent.write(field, values)
    return
  }
  val choiceName =
    elementPath.last().takeIf { it != field.name } ?: parent.descriptor.choiceNameOf(field.name)
  answersOf?.requireUnansweredSingleValueField(parent, field.name, choiceName, elementPath)
  val value = singleValue(values, elementPath, failOnMultipleValues)
  parent.write(field, listOf(value))
  // Recorded only once written, so that an answer that could not be written does not count.
  answersOf?.markSingleValueFieldAnswered(parent, field.name, choiceName)
}

/**
 * Returns the path of the element that holds the last list element on [elementPath] below [anchor],
 * e.g. `[contact]` for `Patient.contact.telecom.value` and `[]` (the resource) for
 * `Patient.identifier.value`, when [elementPath] ends in a single-value element; null otherwise.
 *
 * SDC repeats that list element for each answer of a repeating item, rather than putting several
 * answers into one single-value element. [sample] is one of the answers, to pick the variant of a
 * choice element.
 */
internal fun repeatedListElementParentPath(
  anchor: ElementAnchor,
  elementPath: List<String>,
  sample: Any,
): List<String>? {
  var descriptor = anchor.node.descriptor
  var listParentPath: List<String>? = null
  for (index in anchor.path.size until elementPath.size - 1) {
    val field = descriptor.fhirField(elementPath[index])
    if (field.isList) {
      listParentPath = elementPath.take(index)
    }
    descriptor = field.valueDescriptor
  }
  return listParentPath.takeUnless { descriptor.fhirField(elementPath.last(), sample).isList }
}

/**
 * The one value for the single-value element at [elementPath]. SDC treats several answers for a
 * single-value element as an error, so with [failOnMultipleValues] the whole extraction fails.
 * Otherwise the first value is kept with a warning.
 */
private fun singleValue(
  values: List<Any>,
  elementPath: List<String>,
  failOnMultipleValues: Boolean,
): Any {
  if (values.size > 1) {
    val message =
      "Element '${elementPath.toDottedPath()}' holds a single value but received ${values.size} " +
        "values."
    if (failOnMultipleValues) throw InvalidExtractionInputException(message)
    Logger.w("$message Using the first value and discarding the rest.")
  }
  return values.first()
}

/**
 * Returns the anchor at [anchorPath], creating the elements from [parentAnchor] down to it.
 *
 * Each list element on the way is a new element: per the SDC mapping table, an item or value below
 * a list element creates its own element (e.g. `Patient.identifier.value` creates an Identifier).
 * Values share one only through a common anchor: a group mapped to that element, or the same item.
 * A single-value element on the way is reused.
 *
 * @throws IllegalArgumentException if [anchorPath] is not [parentAnchor]'s path or below it
 */
internal fun extendAnchor(parentAnchor: ElementAnchor, anchorPath: List<String>): ElementAnchor {
  require(anchorPath.startsWithPath(parentAnchor.path)) {
    "Anchor path '${anchorPath.toDottedPath()}' must extend parent anchor " +
      "'${parentAnchor.path.toDottedPath()}'."
  }
  var anchor = parentAnchor
  for (segment in anchorPath.drop(parentAnchor.path.size)) {
    val node = anchor.node.appendOrGetChild(anchor.node.field(segment))
    anchor = ElementAnchor(path = anchor.path + segment, node = node, parent = anchor)
  }
  return anchor
}

/**
 * The path of the element that [questionnaireItem], whose definition names [elementPath], anchors:
 * for a group, the element itself, which the items below it write into; for a question, the
 * element's parent, which the answer is written into.
 */
internal fun itemAnchorPath(
  questionnaireItem: Questionnaire.Item,
  elementPath: List<String>,
): List<String> = if (questionnaireItem.isGroup) elementPath else valueAnchorPath(elementPath)

/** The path of the parent of the element at [elementPath]; empty for the resource's own fields. */
internal fun valueAnchorPath(elementPath: List<String>): List<String> =
  if (elementPath.size <= 1) emptyList() else elementPath.dropLast(1)

/** True when this path is [prefix] or below it. */
internal fun List<String>.startsWithPath(prefix: List<String>): Boolean =
  size >= prefix.size && take(prefix.size) == prefix

/** This element path as it appears in an element id, without the resource type: `name.family`. */
internal fun List<String>.toDottedPath(): String = joinToString(".")
