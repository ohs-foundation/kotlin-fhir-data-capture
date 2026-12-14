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
package dev.ohs.fhir.datacapture.contrib.barcode

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.waitUntilExactlyOneExists
import dev.ohs.fhir.datacapture.Questionnaire
import dev.ohs.fhir.datacapture.QuestionnaireItemViewFactoryMatchersProvider
import kotlin.test.Test

/** Renders the widget through the public API, the way an app that depends on this module does. */
@OptIn(ExperimentalTestApi::class)
class BarcodeQuestionnaireTest {

  @Test
  fun matcherRegistered_shouldRenderBarcodeWidget() = runComposeUiTest {
    setContent {
      Questionnaire(
        questionnaireJson = BARCODE_QUESTIONNAIRE,
        matchersProvider =
          object : QuestionnaireItemViewFactoryMatchersProvider {
            override fun get() = listOf(BarcodeItemViewFactoryMatcher)
          },
        onSubmit = {},
        onCancel = {},
      )
    }

    waitUntilExactlyOneExists(hasText("Barcode Widget"))
    onNodeWithText("SCAN BARCODE").assertIsDisplayed()
  }

  @Test
  fun matcherNotRegistered_shouldNotRenderBarcodeWidget() = runComposeUiTest {
    setContent {
      Questionnaire(questionnaireJson = BARCODE_QUESTIONNAIRE, onSubmit = {}, onCancel = {})
    }

    waitUntilExactlyOneExists(hasText("Barcode Widget"))
    onNodeWithText("SCAN BARCODE").assertDoesNotExist()
  }

  private companion object {
    val BARCODE_QUESTIONNAIRE =
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "item": [
          {
            "linkId": "barcode",
            "type": "string",
            "text": "Barcode Widget",
            "extension": [
              {
                "url": "https://github.com/google/android-fhir/StructureDefinition/questionnaire-itemControl",
                "valueCodeableConcept": {
                  "coding": [
                    {
                      "system": "https://github.com/google/android-fhir/questionnaire-item-control",
                      "code": "barcode"
                    }
                  ]
                }
              }
            ]
          }
        ]
      }
      """
        .trimIndent()
  }
}
