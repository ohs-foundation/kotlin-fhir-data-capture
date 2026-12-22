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
  }
}
