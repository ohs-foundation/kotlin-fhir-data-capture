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
package dev.ohs.fhir.datacapture

import dev.ohs.fhir.datacapture.extensions.FhirR4String
import dev.ohs.fhir.model.r4.Integer
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class QuestionnaireViewModelTest {

  @BeforeTest
  fun setUp() {
    setTestMainDispatcher()
  }

  @AfterTest
  fun tearDown() {
    resetTestMainDispatcher()
  }

  @Test
  fun questionnaireStateFlow_firstState_shouldUseCalculatedAnswers() = runTest {
    val viewModel =
      QuestionnaireViewModel(
        mapOf(EXTRA_QUESTIONNAIRE_JSON_STRING to HEAVY_WEIGHT_QUESTIONNAIRE),
        DataCaptureConfig(),
      )

    val firstState =
      viewModel.questionnaireStateFlow.first { it.displayMode !is DisplayMode.InitMode }

    // `heavy-weight-note` is enabled by the calculated answer to `double-weight`.
    assertEquals(
      listOf("weight", "double-weight", "heavy-weight-note"),
      firstState.items.filterIsInstance<QuestionnaireAdapterItem.Question>().map { it.id },
    )
  }

  @Test
  fun calculatedExpression_shouldBeEvaluatedForEachInstanceOfARepeatedGroup() = runTest {
    val viewModel = repeatedGroupViewModel()
    viewModel.questionnaireStateFlow.first { it.displayMode !is DisplayMode.InitMode }

    assertEquals(listOf(2, 4), viewModel.doubledInEachInstance())
  }

  @Test
  fun calculatedExpression_shouldBeRecalculatedForTheEditedInstanceOfARepeatedGroup() = runTest {
    val viewModel = repeatedGroupViewModel()
    val state = viewModel.questionnaireStateFlow.first { it.displayMode !is DisplayMode.InitMode }

    state.items
      .filterIsInstance<QuestionnaireAdapterItem.Question>()
      .filter { it.item.questionnaireItem.linkId.value == "qty" }[1]
      .item
      .setAnswer(
        QuestionnaireResponse.Item.Answer(
          value = QuestionnaireResponse.Item.Answer.Value.Integer(Integer(value = 5))
        )
      )

    assertEquals(listOf(2, 10), viewModel.doubledInEachInstance())
  }

  @Test
  fun calculatedExpression_referencingItsOwnItem_shouldLoad() = runTest {
    val viewModel =
      QuestionnaireViewModel(
        mapOf(EXTRA_QUESTIONNAIRE_JSON_STRING to SELF_REFERENCING_QUESTIONNAIRE),
        DataCaptureConfig(),
      )
    viewModel.questionnaireStateFlow.first { it.displayMode !is DisplayMode.InitMode }

    assertEquals(
      4,
      viewModel
        .getQuestionnaireResponse()
        .item
        .single { it.linkId == FhirR4String(value = "x") }
        .answer
        .single()
        .value
        ?.asInteger()
        ?.value
        ?.value,
    )
  }

  private fun repeatedGroupViewModel() =
    QuestionnaireViewModel(
      mapOf(
        EXTRA_QUESTIONNAIRE_JSON_STRING to REPEATED_GROUP_QUESTIONNAIRE,
        EXTRA_QUESTIONNAIRE_RESPONSE_JSON_STRING to REPEATED_GROUP_RESPONSE,
      ),
      DataCaptureConfig(),
    )

  private suspend fun QuestionnaireViewModel.doubledInEachInstance(): List<Int?> =
    getQuestionnaireResponse().item.map { instance ->
      instance.item
        .single { it.linkId == FhirR4String(value = "doubled") }
        .answer
        .singleOrNull()
        ?.value
        ?.asInteger()
        ?.value
        ?.value
    }

  private companion object {
    val HEAVY_WEIGHT_QUESTIONNAIRE =
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "item": [
          {
            "linkId": "weight",
            "text": "Weight",
            "type": "integer",
            "initial": [{ "valueInteger": 40 }]
          },
          {
            "linkId": "double-weight",
            "text": "Double weight",
            "type": "integer",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                "valueExpression": {
                  "language": "text/fhirpath",
                  "expression": "%resource.repeat(item).where(linkId='weight').answer.value * 2"
                }
              }
            ]
          },
          {
            "linkId": "heavy-weight-note",
            "text": "Heavy weight note",
            "type": "string",
            "enableWhen": [
              { "question": "double-weight", "operator": ">", "answerInteger": 50 }
            ]
          }
        ]
      }
      """

    /** `doubled` uses the group variable `qty`, read from the group instance via `%context`. */
    val REPEATED_GROUP_QUESTIONNAIRE =
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "item": [
          {
            "linkId": "group",
            "text": "Group",
            "type": "group",
            "repeats": true,
            "extension": [
              {
                "url": "http://hl7.org/fhir/StructureDefinition/variable",
                "valueExpression": {
                  "name": "qty",
                  "language": "text/fhirpath",
                  "expression": "%context.item.where(linkId='qty').answer.value"
                }
              }
            ],
            "item": [
              { "linkId": "qty", "text": "Quantity", "type": "integer" },
              {
                "linkId": "doubled",
                "text": "Doubled",
                "type": "integer",
                "extension": [
                  {
                    "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                    "valueExpression": { "language": "text/fhirpath", "expression": "%qty * 2" }
                  }
                ]
              }
            ]
          }
        ]
      }
      """

    /** `x` is twice `a`, and only calculated while `x` is unanswered. */
    val SELF_REFERENCING_QUESTIONNAIRE =
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "item": [
          {
            "linkId": "a",
            "text": "A",
            "type": "integer",
            "initial": [{ "valueInteger": 2 }]
          },
          {
            "linkId": "x",
            "text": "X",
            "type": "integer",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                "valueExpression": {
                  "language": "text/fhirpath",
                  "expression": "iif(%resource.repeat(item).where(linkId='x').answer.empty(), %resource.repeat(item).where(linkId='a').answer.value * 2, {})"
                }
              }
            ]
          }
        ]
      }
      """

    val REPEATED_GROUP_RESPONSE =
      """
      {
        "resourceType": "QuestionnaireResponse",
        "status": "in-progress",
        "item": [
          {
            "linkId": "group",
            "item": [
              { "linkId": "qty", "answer": [{ "valueInteger": 1 }] },
              { "linkId": "doubled" }
            ]
          },
          {
            "linkId": "group",
            "item": [
              { "linkId": "qty", "answer": [{ "valueInteger": 2 }] },
              { "linkId": "doubled" }
            ]
          }
        ]
      }
      """
  }
}
