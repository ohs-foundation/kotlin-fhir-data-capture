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

import dev.ohs.fhir.datacapture.extensions.elementValue
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import kotlinx.serialization.json.JsonObject

/**
 * Recursively finds nested `definitionExtract` scopes below the Questionnaire root.
 *
 * The SDC definition-based rules say that item-level `definitionExtract` directives only create a
 * resource when the corresponding QuestionnaireResponse item has content, and that repeating items
 * create a distinct resource per repetition. This traversal enforces both rules while also carrying
 * inherited `extractAllocateId` variables down the tree.
 */
internal fun extractNestedDefinitionScopeEntries(
  pairs: List<QuestionnaireItemResponsePair>,
  questionnaire: Questionnaire,
  questionnaireResponse: QuestionnaireResponse,
  inheritedAllocateIds: Map<String, String>,
  resolveProfileResourceType: ((String) -> String?)?,
): List<JsonObject> =
  pairs.flatMap { pair ->
    pair.scopeInstances().flatMap { instance ->
      val instanceAllocateIds = inheritedAllocateIds + instance.allocatedIds

      extractEntriesForDefinitionScopeInstance(
        instance = instance,
        questionnaire = questionnaire,
        questionnaireResponse = questionnaireResponse,
        inheritedAllocateIds = instanceAllocateIds,
        resolveProfileResourceType = resolveProfileResourceType,
      ) +
        extractNestedDefinitionScopeEntries(
          pairs = instance.children,
          questionnaire = questionnaire,
          questionnaireResponse = questionnaireResponse,
          inheritedAllocateIds = instanceAllocateIds,
          resolveProfileResourceType = resolveProfileResourceType,
        )
    }
  }

/**
 * Splits a repeating non-group item into one pair per answer, each with its own `extractAllocateId`
 * values and the child items nested under that answer. Per SDC, an id allocated on a repeating item
 * is new for each iteration, and both the item's own `definitionExtract` and the scopes nested
 * under the same answer must see it. Any other pair is a single instance.
 *
 * Repeating groups are already split per repetition by [alignQuestionnaireItemsWithResponseItems].
 */
private fun QuestionnaireItemResponsePair.scopeInstances(): List<QuestionnaireItemResponsePair> {
  if (questionnaireItem.repeats?.value != true || questionnaireItem.isGroup()) {
    return listOf(this)
  }
  return responseItem.answer.map { answer ->
    QuestionnaireItemResponsePair(
      questionnaireItem = questionnaireItem,
      responseItem =
        responseItem
          .toBuilder()
          .apply {
            this.answer = mutableListOf(answer.toBuilder())
            this.item = mutableListOf()
          }
          .build(),
      children = alignQuestionnaireItemsWithResponseItems(questionnaireItem.item, answer.item),
    )
  }
}

private fun extractEntriesForDefinitionScopeInstance(
  instance: QuestionnaireItemResponsePair,
  questionnaire: Questionnaire,
  questionnaireResponse: QuestionnaireResponse,
  inheritedAllocateIds: Map<String, String>,
  resolveProfileResourceType: ((String) -> String?)?,
): List<JsonObject> {
  if (!hasResponseContent(instance.responseItem)) {
    return emptyList()
  }
  return instance.questionnaireItem.definitionExtractExtensions.mapNotNull { definitionExtract ->
    materializeValidEntryOrNull(
      scopeDescription =
        "item '${instance.questionnaireItem.linkId.value.orEmpty()}' definition '${definitionExtract.definition}'"
    ) {
      extractBundleEntryForDefinitionScope(
        definitionExtract = definitionExtract,
        questionnaire = questionnaire,
        questionnaireResponse = questionnaireResponse,
        scopeBase = instance.responseItem,
        scopeQuestionnaireItem = instance.questionnaireItem,
        scopePairs = listOf(instance),
        inheritedAllocateIds = inheritedAllocateIds,
        resolveProfileResourceType = resolveProfileResourceType,
      )
    }
  }
}

/**
 * Applies one aligned Questionnaire/QuestionnaireResponse item pair to the current resource scope.
 *
 * If the item's `Questionnaire.item.definition` belongs to the current `definitionExtract`
 * canonical, its answers populate the matching StructureDefinition path. Group items act as anchors
 * for repeated backbone/collection elements so descendant answers land in the same extracted object
 * instance, as described by the SDC parent/child matching rules.
 */
internal fun applyQuestionnairePairToDefinitionScope(
  pair: QuestionnaireItemResponsePair,
  questionnaire: Questionnaire,
  questionnaireResponse: QuestionnaireResponse,
  scopeCanonical: String,
  inheritedAllocateIds: Map<String, String>,
  rootAnchor: AnchorContext,
  parentAnchor: AnchorContext,
) {
  if (!hasResponseContent(pair.responseItem)) {
    return
  }

  val pairAllocateIds = inheritedAllocateIds + pair.allocatedIds

  val definitionPath =
    pair.questionnaireItem.definition?.value?.let(::parseDefinitionPath)?.takeIf {
      canonicalMatches(it.canonical, scopeCanonical)
    }
  val directAnchor =
    definitionPath?.let { path ->
      val anchorPath =
        computeItemAnchorPath(
          questionnaireItem = pair.questionnaireItem,
          fullPath = path.pathSegments,
        )

      // A child whose definition is not under its parent group's path (e.g. `Patient.birthDate`
      // inside a `Patient.name` group) is anchored at the resource root instead.
      val baseAnchor =
        if (anchorPath.startsWithPath(parentAnchor.path)) parentAnchor else rootAnchor
      if (anchorPath == baseAnchor.path) {
        baseAnchor
      } else {
        ensureDefinitionPathAnchor(
          parentAnchor = baseAnchor,
          anchorPath = anchorPath,
          appendFinalListElement = pair.questionnaireItem.isGroup(),
        )
      }
    }

  if (!pair.questionnaireItem.isGroup() && definitionPath != null) {
    val answerValues = pair.responseItem.answer.mapNotNull { it.elementValue }
    if (answerValues.isNotEmpty()) {
      writeValuesToDefinitionPath(
        rootAnchor = rootAnchor,
        anchor = directAnchor ?: rootAnchor,
        fullPath = definitionPath.pathSegments,
        rawValues = answerValues,
        failOnMultipleValuesForSingularElement = true,
      )
    }
  }

  applyDefinitionExtractValueDirectives(
    sourceExtensions = pair.questionnaireItem.extension,
    scopeCanonical = scopeCanonical,
    questionnaire = questionnaire,
    questionnaireResponse = questionnaireResponse,
    base = pair.responseItem,
    questionnaireItem = pair.questionnaireItem,
    responseItem = pair.responseItem,
    allocateIds = pairAllocateIds,
    rootAnchor = rootAnchor,
    parentAnchor = parentAnchor,
    directAnchor = directAnchor,
  )

  pair.children.forEach {
    if (it.questionnaireItem.startsOwnScopeFor(scopeCanonical)) return@forEach
    applyQuestionnairePairToDefinitionScope(
      pair = it,
      questionnaire = questionnaire,
      questionnaireResponse = questionnaireResponse,
      scopeCanonical = scopeCanonical,
      inheritedAllocateIds = pairAllocateIds,
      rootAnchor = rootAnchor,
      parentAnchor = directAnchor ?: parentAnchor,
    )
  }
}

/**
 * True when this item declares its own `definitionExtract` for [scopeCanonical]. Such an item
 * creates a separate resource, so an enclosing scope for the same canonical must not walk into it.
 */
internal fun Questionnaire.Item.startsOwnScopeFor(scopeCanonical: String): Boolean =
  definitionExtractExtensions.any { canonicalMatches(it.definition, scopeCanonical) }
