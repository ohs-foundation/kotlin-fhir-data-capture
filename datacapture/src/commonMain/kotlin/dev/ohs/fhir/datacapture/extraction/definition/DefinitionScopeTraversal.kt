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
import dev.ohs.fhir.datacapture.extensions.elementValue
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.model.r4.Bundle

/**
 * Recursively finds nested `definitionExtract` scopes below the Questionnaire root.
 *
 * The SDC definition-based rules say that item-level `definitionExtract` directives only create a
 * resource when the corresponding QuestionnaireResponse item has answers (see
 * [QuestionnaireItemResponsePair.hasContentForScope]), and that repeating items create a distinct
 * resource per repetition. This traversal enforces both rules while also carrying inherited
 * `extractAllocateId` variables down the tree.
 */
internal fun extractNestedDefinitionScopeEntries(
  pairs: List<QuestionnaireItemResponsePair>,
  inputs: ExtractionInputs,
  inheritedAllocateIds: Map<String, String>,
): List<Bundle.Entry> =
  pairs.flatMap { pair ->
    pair.scopeInstances.flatMap { instance ->
      val allocateIds = inheritedAllocateIds + instance.allocatedIds
      extractEntriesForScopeInstance(instance, inputs, allocateIds) +
        extractNestedDefinitionScopeEntries(instance.children, inputs, allocateIds)
    }
  }

private fun extractEntriesForScopeInstance(
  instance: QuestionnaireItemResponsePair,
  inputs: ExtractionInputs,
  allocateIds: Map<String, String>,
): List<Bundle.Entry> {
  val scope =
    ExpressionScope(
      inputs = inputs,
      base = instance.responseItem,
      questionnaireItem = instance.questionnaireItem,
      allocateIds = allocateIds,
    )
  return instance.definitionExtracts.mapNotNull { definitionExtract ->
    if (!instance.hasContentForScope(definitionExtract.definition)) {
      return@mapNotNull null
    }
    materializeValidEntryOrNull(
      scopeDescription =
        "item '${instance.questionnaireItem.linkId.value.orEmpty()}' definition '${definitionExtract.definition}'"
    ) {
      extractBundleEntryForDefinitionScope(definitionExtract, scope, listOf(instance))
    }
  }
}

/**
 * Applies one aligned Questionnaire/QuestionnaireResponse item pair to [resource].
 *
 * If the item's `Questionnaire.item.definition` belongs to the resource's canonical, its answers
 * populate the matching StructureDefinition path. Group items act as anchors for repeated
 * backbone/collection elements so descendant answers land in the same extracted object instance, as
 * described by the SDC parent/child matching rules.
 *
 * An item that cannot be written, e.g. because its `definition` names an element that does not
 * exist, is logged and skipped with the items below it; the rest of the resource is still
 * extracted. Dropping the whole resource would leave references to it from other resources of the
 * Bundle dangling.
 */
internal fun applyQuestionnairePairToDefinitionScope(
  pair: QuestionnaireItemResponsePair,
  resource: ScopeResource,
  inputs: ExtractionInputs,
  inheritedAllocateIds: Map<String, String>,
  parentAnchor: AnchorContext,
) {
  if (!pair.hasContent) {
    return
  }
  try {
    applyPairWithContent(pair, resource, inputs, inheritedAllocateIds, parentAnchor)
  } catch (exception: InvalidExtractionInputException) {
    throw exception
  } catch (exception: Exception) {
    // SDC: log the error and continue as if the item produced no data.
    Logger.w(
      "Skipping item '${pair.questionnaireItem.linkId.value.orEmpty()}' in definition-based " +
        "extraction because it could not be written.",
      exception,
    )
  }
}

private fun applyPairWithContent(
  pair: QuestionnaireItemResponsePair,
  resource: ScopeResource,
  inputs: ExtractionInputs,
  inheritedAllocateIds: Map<String, String>,
  parentAnchor: AnchorContext,
) {
  val allocateIds = inheritedAllocateIds + pair.allocatedIds
  val definitionPath = pair.definitionPathFor(resource.canonical)
  definitionPath?.let(resource::requireResourceTypeOf)
  if (definitionPath?.pathSegments?.isEmpty() == true && !pair.questionnaireItem.isGroup()) {
    throw InvalidExtractionInputException(
      "Question '${pair.questionnaireItem.linkId.value.orEmpty()}' has definition " +
        "'${pair.questionnaireItem.definition?.value}', which names a resource and not one of its " +
        "elements."
    )
  }
  val anchorPath =
    definitionPath?.let { computeItemAnchorPath(pair.questionnaireItem, it.pathSegments) }
  // A child whose definition is not under its parent group's path (e.g. `Patient.birthDate` inside
  // a `Patient.name` group) is anchored at their nearest common ancestor instead.
  val baseAnchor = anchorPath?.let(parentAnchor::nearestAnchorContaining) ?: parentAnchor

  // Several answers to a single-value element under a list element, e.g. a repeating
  // `Patient.identifier.value`: each answer gets its own list element, with the item's values and
  // child items, as if it were a repetition.
  val firstAnswer = pair.responseItem.answer.firstNotNullOfOrNull { it.elementValue }
  val repeatedListParentPath =
    if (definitionPath != null && firstAnswer != null && pair.answerInstances.size > 1) {
      repeatedListElementParentPath(baseAnchor, definitionPath.pathSegments, firstAnswer)
    } else {
      null
    }
  if (repeatedListParentPath != null) {
    // Only the last list element repeats: the answers share the elements above it.
    val sharedAnchor = ensureDefinitionPathAnchor(baseAnchor, repeatedListParentPath)
    for (answer in pair.answerInstances) {
      applyQuestionnairePairToDefinitionScope(
        answer,
        resource,
        inputs,
        inheritedAllocateIds,
        sharedAnchor,
      )
    }
    return
  }

  val directAnchor =
    anchorPath?.let {
      val anchor =
        if (it == baseAnchor.path) {
          baseAnchor
        } else {
          ensureDefinitionPathAnchor(parentAnchor = baseAnchor, anchorPath = it)
        }
      if (pair.questionnaireItem.isGroup()) resource.claimGroupElement(anchor, pair)
      anchor
    }

  if (!pair.questionnaireItem.isGroup() && definitionPath != null) {
    val answerValues = pair.responseItem.answer.mapNotNull { it.elementValue }
    if (answerValues.isNotEmpty()) {
      writeValuesToDefinitionPath(
        anchor = directAnchor ?: resource.root,
        fullPath = definitionPath.pathSegments,
        rawValues = answerValues,
        failOnMultipleValuesForSingularElement = true,
        answersFor = resource,
      )
    }
  }

  applyDefinitionExtractValueDirectives(
    directives = pair.definitionExtractValues,
    resource = resource,
    scope =
      ExpressionScope(
        inputs,
        pair.responseItem,
        pair.questionnaireItem,
        allocateIds,
        pair.answerAllocatedIds,
      ),
    parentAnchor = parentAnchor,
    directAnchor = directAnchor,
  )

  for (instance in pair.scopeInstances) {
    for (child in instance.children) {
      if (child.startsOwnScopeFor(resource.canonical)) continue
      applyQuestionnairePairToDefinitionScope(
        pair = child,
        resource = resource,
        inputs = inputs,
        inheritedAllocateIds = allocateIds + instance.allocatedIds,
        parentAnchor = directAnchor ?: parentAnchor,
      )
    }
  }
}
