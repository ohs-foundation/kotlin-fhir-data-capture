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

import dev.ohs.fhir.datacapture.extensions.allocateIdVariableNames
import dev.ohs.fhir.datacapture.extensions.generateAllocatedFullUrl
import dev.ohs.fhir.datacapture.extensions.isRepeatedGroup
import dev.ohs.fhir.datacapture.extensions.splitByAnswer
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse

/**
 * Aligns Questionnaire items with their QuestionnaireResponse counterparts before extraction.
 *
 * The definition-based spec expects traversal to follow the Questionnaire structure from the root
 * through each item. Repeating groups are split into one pair per repetition and repeating
 * questions into one instance per answer, so each can establish its own extraction scope,
 * collection/backbone anchor and `extractAllocateId` ids. [responseItems] must have repeated groups
 * packed (see `packRepeatedGroups`).
 */
internal fun alignQuestionnaireItemsWithResponseItems(
  questionnaireItems: List<Questionnaire.Item>,
  responseItems: List<QuestionnaireResponse.Item>,
): List<QuestionnaireItemResponsePair> {
  val responseItemsByLinkId = responseItems.groupBy { it.linkId.value.orEmpty() }
  return questionnaireItems.flatMap { questionnaireItem ->
    val matchingResponseItems =
      responseItemsByLinkId[questionnaireItem.linkId.value.orEmpty()].orEmpty()
    when {
      questionnaireItem.isRepeatedGroup ->
        matchingResponseItems
          .flatMap { it.splitPackedRepetitions() }
          .map { repetition -> instancePair(questionnaireItem, repetition, repetition.item) }

      questionnaireItem.repeats?.value == true ->
        matchingResponseItems.map { responseItem ->
          QuestionnaireItemResponsePair(
            questionnaireItem = questionnaireItem,
            responseItem = responseItem,
            children = emptyList(),
            answerInstances =
              responseItem.splitByAnswer().map { answerItem ->
                instancePair(questionnaireItem, answerItem, answerItem.item)
              },
            allocatedIds = emptyMap(),
          )
        }

      else ->
        matchingResponseItems.map { responseItem ->
          val childResponseItems =
            if (questionnaireItem.isGroup()) {
              responseItem.item
            } else {
              responseItem.answer.flatMap { it.item }
            }
          instancePair(questionnaireItem, responseItem, childResponseItems)
        }
    }
  }
}

/** A pair for one item instance, with its children aligned and its own `extractAllocateId` ids. */
private fun instancePair(
  questionnaireItem: Questionnaire.Item,
  responseItem: QuestionnaireResponse.Item,
  childResponseItems: List<QuestionnaireResponse.Item>,
) =
  QuestionnaireItemResponsePair(
    questionnaireItem = questionnaireItem,
    responseItem = responseItem,
    children = alignQuestionnaireItemsWithResponseItems(questionnaireItem.item, childResponseItems),
    answerInstances = emptyList(),
    allocatedIds =
      questionnaireItem.allocateIdVariableNames.associateWith { generateAllocatedFullUrl() },
  )

/** Splits a packed repeated group into one item per repetition, holding that repetition's items. */
private fun QuestionnaireResponse.Item.splitPackedRepetitions(): List<QuestionnaireResponse.Item> =
  answer.map { repetition ->
    toBuilder()
      .apply {
        answer = mutableListOf()
        item = repetition.item.map { it.toBuilder() }.toMutableList()
      }
      .build()
  }

internal fun Questionnaire.Item.isGroup(): Boolean =
  type.value == Questionnaire.QuestionnaireItemType.Group

internal fun Questionnaire.Item.hasDefinitionExtractRecursively(): Boolean =
  extension.any { it.url == EXTENSION_DEFINITION_EXTRACT_URL } ||
    item.any { it.hasDefinitionExtractRecursively() }
