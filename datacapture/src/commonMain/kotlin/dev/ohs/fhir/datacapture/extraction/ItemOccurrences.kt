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
package dev.ohs.fhir.datacapture.extraction

import dev.ohs.fhir.datacapture.extensions.isGroup
import dev.ohs.fhir.datacapture.extensions.itemsUnderAnswers
import dev.ohs.fhir.datacapture.extensions.splitByAnswer
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse

/**
 * One occurrence of a Questionnaire item that extraction extracts once: [baseContext] is what its
 * expressions are evaluated against, and [childResponseItems] the response items of its child
 * items.
 */
internal data class ItemOccurrence(
  val baseContext: QuestionnaireResponse.Item,
  val childResponseItems: List<QuestionnaireResponse.Item>,
)

/**
 * Splits this item's [matchingResponseItems], in the standard QuestionnaireResponse shape, into the
 * occurrences SDC extracts once each.
 *
 * Each group response item (a repetition of a repeating group) is one occurrence with its child
 * items. A repeating question gives one occurrence per answer, a copy of its response item that
 * holds only that answer, as SDC extracts an item-level resource once per answer. Another question
 * is one occurrence, whose child items are those nested under its answers.
 */
internal fun Questionnaire.Item.toOccurrences(
  matchingResponseItems: List<QuestionnaireResponse.Item>
): List<ItemOccurrence> =
  matchingResponseItems.flatMap { responseItem ->
    when {
      isGroup ->
        listOf(ItemOccurrence(baseContext = responseItem, childResponseItems = responseItem.item))

      repeats?.value == true ->
        responseItem.splitByAnswer().map { answerItem ->
          ItemOccurrence(baseContext = answerItem, childResponseItems = answerItem.item)
        }

      else ->
        listOf(
          ItemOccurrence(
            baseContext = responseItem,
            childResponseItems = responseItem.itemsUnderAnswers(),
          )
        )
    }
  }
