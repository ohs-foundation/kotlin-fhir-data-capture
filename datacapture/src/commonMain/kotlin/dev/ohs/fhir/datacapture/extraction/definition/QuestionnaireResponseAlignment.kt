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

import dev.ohs.fhir.datacapture.extensions.isGroup
import dev.ohs.fhir.datacapture.extraction.ItemOccurrence
import dev.ohs.fhir.datacapture.extraction.allocateIds
import dev.ohs.fhir.datacapture.extraction.toOccurrences
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse

/**
 * Matches [questionnaireItems] with [responseItems] by `linkId`, recursively, into one
 * [ItemInstance] per occurrence of each item (see [toOccurrences]). A repeating question also gets
 * one instance per response item that holds its per-answer instances.
 */
internal fun alignQuestionnaireItemsWithResponseItems(
  questionnaireItems: List<Questionnaire.Item>,
  responseItems: List<QuestionnaireResponse.Item>,
): List<ItemInstance> {
  val responseItemsByLinkId = responseItems.groupBy { it.linkId.value }
  return questionnaireItems.flatMap { questionnaireItem ->
    responseItemsByLinkId[questionnaireItem.linkId.value].orEmpty().flatMap { responseItem ->
      val instances =
        questionnaireItem.toOccurrences(listOf(responseItem)).map {
          itemInstance(questionnaireItem, it)
        }
      if (!questionnaireItem.isGroup && questionnaireItem.repeats?.value == true) {
        listOf(
          ItemInstance(
            questionnaireItem = questionnaireItem,
            responseItem = responseItem,
            children = emptyList(),
            answerInstances = instances,
            allocateIds = emptyMap(),
          )
        )
      } else {
        instances
      }
    }
  }
}

/**
 * The instance of one [occurrence], with its children matched and its own `extractAllocateId` ids.
 */
private fun itemInstance(questionnaireItem: Questionnaire.Item, occurrence: ItemOccurrence) =
  ItemInstance(
    questionnaireItem = questionnaireItem,
    responseItem = occurrence.baseContext,
    children =
      alignQuestionnaireItemsWithResponseItems(
        questionnaireItem.item,
        occurrence.childResponseItems,
      ),
    answerInstances = emptyList(),
    allocateIds = questionnaireItem.allocateIds(),
  )
