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
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.datacapture.extraction.tree.choiceNameOf
import dev.ohs.fhir.datacapture.extraction.tree.fhirField

/**
 * Writes extracted answer/fixed/calculated values into the StructureDefinition path named by
 * `Questionnaire.item.definition` or `definitionExtractValue.definition`.
 *
 * This implements the spec rule that intermediate resource elements do not need matching
 * Questionnaire items; the extractor creates the missing backbone/data type objects as needed and
 * only enforces cardinality when the target leaf is singular. [answersFor] is the resource being
 * built when [rawValues] are an item's answers, so that answers of several items for one
 * single-value element fail, see [ScopeResource.requireUnansweredSingleValueField].
 */
internal fun writeValuesToDefinitionPath(
  anchor: AnchorContext,
  fullPath: List<String>,
  rawValues: List<Any>,
  failOnMultipleValuesForSingularElement: Boolean = false,
  answersFor: ScopeResource? = null,
) {
  if (fullPath == anchor.path) {
    // The anchor's own element, e.g. a fixed Identifier on a group mapped to `Patient.identifier`.
    anchor.node.merge(singleValue(rawValues, fullPath, failOnMultipleValuesForSingularElement))
    return
  }
  val parent = ensureDefinitionPathAnchor(anchor, fullPath.dropLast(1)).node
  val field = parent.field(fullPath.last(), sample = rawValues.first())
  if (field.isList) {
    parent.write(field, rawValues)
    return
  }
  val choiceName =
    fullPath.last().takeIf { it != field.name } ?: parent.descriptor.choiceNameOf(field.name)
  answersFor?.requireUnansweredSingleValueField(parent, field.name, choiceName, fullPath)
  val value = singleValue(rawValues, fullPath, failOnMultipleValuesForSingularElement)
  parent.write(field, listOf(value))
  // Recorded only once written, so that an answer that could not be written does not count.
  answersFor?.markSingleValueFieldAnswered(parent, field.name, choiceName)
}

/**
 * When [fullPath] below [anchor] ends in a single-value element under a list element, e.g.
 * `Patient.identifier.value`, the path of the element holding the last such list: SDC repeats the
 * last list element on the path for each answer of a repeating item, rather than putting several
 * answers into one single-value element. Null when the path has no such list element.
 */
internal fun repeatedListElementParentPath(
  anchor: AnchorContext,
  fullPath: List<String>,
  sample: Any,
): List<String>? {
  var descriptor = anchor.node.descriptor
  var listParentPath: List<String>? = null
  for (index in anchor.path.size until fullPath.size - 1) {
    val field = descriptor.fhirField(fullPath[index])
    if (field.isList) {
      listParentPath = fullPath.take(index)
    }
    descriptor = field.valueDescriptor
  }
  return listParentPath.takeUnless { descriptor.fhirField(fullPath.last(), sample).isList }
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
  var anchor = parentAnchor
  for (segment in anchorPath.drop(parentAnchor.path.size)) {
    val node = anchor.node.child(anchor.node.field(segment))
    anchor = AnchorContext(path = anchor.path + segment, node = node, parent = anchor)
  }
  return anchor
}
