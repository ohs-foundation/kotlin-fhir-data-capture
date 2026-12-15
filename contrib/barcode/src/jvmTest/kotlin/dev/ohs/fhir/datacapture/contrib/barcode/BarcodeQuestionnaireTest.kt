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

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.waitUntilExactlyOneExists
import dev.ohs.fhir.datacapture.Questionnaire
import dev.ohs.fhir.datacapture.QuestionnaireItemViewFactoryMatcher
import dev.ohs.fhir.datacapture.QuestionnaireItemViewFactoryMatchersProvider
import dev.ohs.fhir.datacapture.views.QuestionnaireViewItem
import dev.ohs.fhir.datacapture.views.factories.QuestionnaireItemViewFactory
import kotlin.test.Test
import org.ncgroup.kscan.Barcode
import org.ncgroup.kscan.BarcodeFormat
import org.ncgroup.kscan.BarcodeResult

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

  /**
   * The view model changes the list of answers in place, so the widget gets the same list instance
   * before and after a scan.
   */
  @Test
  fun scanAndRescan_shouldShowLatestBarcode() = runComposeUiTest {
    val camera = FakeCameraFactory("12345")
    setContent {
      Questionnaire(
        questionnaireJson = BARCODE_QUESTIONNAIRE,
        matchersProvider =
          object : QuestionnaireItemViewFactoryMatchersProvider {
            override fun get() = listOf(QuestionnaireItemViewFactoryMatcher(camera) { true })
          },
        onSubmit = {},
        onCancel = {},
      )
    }
    waitUntilExactlyOneExists(hasText("SCAN BARCODE"))

    onNodeWithText("SCAN BARCODE").performClick()
    waitUntilExactlyOneExists(hasText(CAMERA))
    onNodeWithText(CAMERA).performClick()
    waitUntilExactlyOneExists(hasText("12345"))

    camera.barcode = "67890"
    onNodeWithText("RE-SCAN").performClick()
    waitUntilExactlyOneExists(hasText(CAMERA))
    onNodeWithText(CAMERA).performClick()
    waitUntilExactlyOneExists(hasText("67890"))
    onNodeWithText("12345").assertDoesNotExist()
  }

  /** The barcode widget with a button in place of the camera. Clicking it scans [barcode]. */
  private class FakeCameraFactory(var barcode: String) : QuestionnaireItemViewFactory {
    private val permissionProvider =
      object : CameraPermissionProvider {
        override suspend fun providePermission() = Unit

        override fun openSettings() = Unit
      }

    @Composable
    override fun Content(questionnaireViewItem: QuestionnaireViewItem) {
      BarcodeItemViewFactory.Content(
        questionnaireViewItem,
        permissionProvider,
        cameraPreview = { modifier, onResult ->
          Button(
            onClick = {
              onResult(
                BarcodeResult.OnSuccess(
                  Barcode(barcode, BarcodeFormat.FORMAT_QR_CODE, barcode.encodeToByteArray())
                )
              )
            },
            modifier = modifier,
          ) {
            Text(CAMERA)
          }
        },
      )
    }
  }

  private companion object {
    const val CAMERA = "fake camera"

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
