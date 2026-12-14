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
import dev.ohs.fhir.datacapture.extensions.isGroup
import dev.ohs.fhir.datacapture.extensions.itemsUnderAnswers
import dev.ohs.fhir.datacapture.extensions.splitByAnswer
import dev.ohs.fhir.datacapture.extraction.newUuidUrn
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse

/**
 * Matches [questionnaireItems] with [responseItems] by `linkId`, recursively, into the item
 * instances that extraction walks. SDC walks the Questionnaire's structure and reads the answers
 * from the QuestionnaireResponse.
 *
 * Each repetition of a repeating group becomes its own instance, and a repeating question gets one
 * instance per answer, see [ItemInstance]. Each instance then extracts its own resources, writes
 * into its own list element, and allocates its own `extractAllocateId` ids. [responseItems] are in
 * the standard QuestionnaireResponse shape, where each repetition of a repeating group is its own
 * item.
 */
internal fun alignQuestionnaireItemsWithResponseItems(
  questionnaireItems: List<Questionnaire.Item>,
  responseItems: List<QuestionnaireResponse.Item>,
): List<ItemInstance> {
  val responseItemsByLinkId = responseItems.groupBy { it.linkId.value.orEmpty() }
  return questionnaireItems.flatMap { questionnaireItem ->
    val matchingResponseItems =
      responseItemsByLinkId[questionnaireItem.linkId.value.orEmpty()].orEmpty()
    when {
      // Each repetition of a repeating group is already its own response item.
      questionnaireItem.isGroup ->
        matchingResponseItems.map { responseItem ->
          itemInstance(questionnaireItem, responseItem, responseItem.item)
        }

      questionnaireItem.repeats?.value == true ->
        matchingResponseItems.map { responseItem ->
          ItemInstance(
            questionnaireItem = questionnaireItem,
            responseItem = responseItem,
            children = emptyList(),
            answerInstances =
              responseItem.splitByAnswer().map { answerItem ->
                itemInstance(questionnaireItem, answerItem, answerItem.item)
              },
            allocateIds = emptyMap(),
          )
        }

      else ->
        matchingResponseItems.map { responseItem ->
          itemInstance(questionnaireItem, responseItem, responseItem.itemsUnderAnswers())
        }
    }
  }
}

/** One item instance, with its children matched and its own `extractAllocateId` ids. */
private fun itemInstance(
  questionnaireItem: Questionnaire.Item,
  responseItem: QuestionnaireResponse.Item,
  childResponseItems: List<QuestionnaireResponse.Item>,
) =
  ItemInstance(
    questionnaireItem = questionnaireItem,
    responseItem = responseItem,
    children = alignQuestionnaireItemsWithResponseItems(questionnaireItem.item, childResponseItems),
    answerInstances = emptyList(),
    allocateIds = questionnaireItem.allocateIdVariableNames.associateWith { newUuidUrn() },
  )
