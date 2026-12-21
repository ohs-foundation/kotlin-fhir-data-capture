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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.waitUntilDoesNotExist
import androidx.compose.ui.test.waitUntilExactlyOneExists
import dev.ohs.fhir.datacapture.theme.QuestionnaireTheme
import dev.ohs.fhir.datacapture.validation.NotValidated
import dev.ohs.fhir.datacapture.views.QuestionnaireViewItem
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import dev.ohs.fhir.model.r4.String as FhirString
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin_fhir_data_capture.contrib.barcode.generated.resources.Res
import kotlin_fhir_data_capture.contrib.barcode.generated.resources.allStringResources
import kotlinx.coroutines.test.TestResult
import org.jetbrains.compose.resources.getString
import org.ncgroup.kscan.Barcode
import org.ncgroup.kscan.BarcodeFormat
import org.ncgroup.kscan.BarcodeResult

@OptIn(ExperimentalTestApi::class)
class BarcodeItemViewFactoryTest {

  /** Every list of answers the widget has reported, oldest first. */
  private val reportedAnswers = mutableListOf<List<String?>>()

  private val permissionProvider = FakeCameraPermissionProvider()

  /** What the fake camera reports when [CAMERA] is clicked. */
  private var scanResult: BarcodeResult = scanned("12345")

  @Test
  fun noAnswer_shouldShowQuestionAndScanPrompt() = runBarcodeTest {
    setBarcodeItem(answer = null)

    onNodeWithText(QUESTION).assertIsDisplayed()
    onNodeWithText(SCAN_BARCODE).assertIsDisplayed()
    onNodeWithText(RESCAN).assertDoesNotExist()
  }

  @Test
  fun answer_shouldShowAnswerAndRescanPrompt() = runBarcodeTest {
    setBarcodeItem(answer = "98765")

    onNodeWithText("98765").assertIsDisplayed()
    onNodeWithText(RESCAN).assertIsDisplayed()
    onNodeWithText(SCAN_BARCODE).assertDoesNotExist()
  }

  @Test
  fun click_shouldOpenScannerAfterRequestingPermission() = runBarcodeTest {
    setBarcodeItem(answer = null)
    onNodeWithText(CAMERA).assertDoesNotExist()

    onNodeWithText(SCAN_BARCODE).performClick()

    waitUntilExactlyOneExists(hasText(CAMERA))
    permissionProvider.permissionRequests shouldBe 1
  }

  @Test
  fun scan_shouldSetAnswerAndCloseScanner() = runBarcodeTest {
    setBarcodeItem(answer = null)

    openScannerAndScan(from = SCAN_BARCODE)

    waitUntilExactlyOneExists(hasText("12345"))
    waitUntilDoesNotExist(hasText(CAMERA))
    reportedAnswers shouldBe listOf(listOf("12345"))
  }

  @Test
  fun rescan_shouldReplaceAnswer() = runBarcodeTest {
    setBarcodeItem(answer = "98765")

    openScannerAndScan(from = RESCAN)

    waitUntilExactlyOneExists(hasText("12345"))
    onNodeWithText("98765").assertDoesNotExist()
    reportedAnswers shouldBe listOf(listOf("12345"))
  }

  @Test
  fun blankScan_shouldClearAnswer() = runBarcodeTest {
    scanResult = scanned(" ")
    setBarcodeItem(answer = "98765")

    openScannerAndScan(from = RESCAN)

    waitUntilExactlyOneExists(hasText(SCAN_BARCODE))
    reportedAnswers shouldBe listOf(emptyList())
  }

  @Test
  fun failedScan_shouldKeepAnswerAndCloseScanner() = runBarcodeTest {
    scanResult = BarcodeResult.OnFailed(Exception("camera failed"))
    setBarcodeItem(answer = "98765")

    openScannerAndScan(from = RESCAN)

    waitUntilDoesNotExist(hasText(CAMERA))
    onNodeWithText("98765").assertIsDisplayed()
    reportedAnswers.shouldBeEmpty()
  }

  @Test
  fun cancelScanner_shouldKeepAnswerAndCloseScanner() = runBarcodeTest {
    setBarcodeItem(answer = "98765")
    onNodeWithText(RESCAN).performClick()
    waitUntilExactlyOneExists(hasText(CAMERA))

    onNodeWithText(CANCEL).performClick()

    waitUntilDoesNotExist(hasText(CAMERA))
    onNodeWithText("98765").assertIsDisplayed()
    reportedAnswers.shouldBeEmpty()
  }

  @Test
  fun permissionDenied_shouldShowPermissionMessageInsteadOfScanner() = runBarcodeTest {
    permissionProvider.isDenied = true
    setBarcodeItem(answer = null)

    onNodeWithText(SCAN_BARCODE).performClick()

    waitUntilExactlyOneExists(hasText(PERMISSION_REQUIRED))
    onNodeWithText(CAMERA).assertDoesNotExist()
  }

  @Test
  fun permissionDenied_openSettings_shouldOpenSettingsAndCloseMessage() = runBarcodeTest {
    permissionProvider.isDenied = true
    setBarcodeItem(answer = null)
    onNodeWithText(SCAN_BARCODE).performClick()
    waitUntilExactlyOneExists(hasText(OPEN_SETTINGS))

    onNodeWithText(OPEN_SETTINGS).performClick()

    waitUntilDoesNotExist(hasText(PERMISSION_REQUIRED))
    waitUntil { permissionProvider.settingsOpened == 1 }
  }

  @Test
  fun permissionDenied_cancel_shouldCloseMessageWithoutOpeningSettings() = runBarcodeTest {
    permissionProvider.isDenied = true
    setBarcodeItem(answer = null)
    onNodeWithText(SCAN_BARCODE).performClick()
    waitUntilExactlyOneExists(hasText(PERMISSION_REQUIRED))

    onNodeWithText(CANCEL).performClick()

    waitUntilDoesNotExist(hasText(PERMISSION_REQUIRED))
    permissionProvider.settingsOpened shouldBe 0
  }

  @Test
  fun permissionGrantedAfterDenial_shouldOpenScanner() = runBarcodeTest {
    permissionProvider.isDenied = true
    setBarcodeItem(answer = null)
    onNodeWithText(SCAN_BARCODE).performClick()
    waitUntilExactlyOneExists(hasText(PERMISSION_REQUIRED))
    onNodeWithText(CANCEL).performClick()
    waitUntilDoesNotExist(hasText(PERMISSION_REQUIRED))

    permissionProvider.isDenied = false
    onNodeWithText(SCAN_BARCODE).performClick()

    waitUntilExactlyOneExists(hasText(CAMERA))
  }

  /**
   * Runs [block] after loading the widget's strings. The browser targets fetch them asynchronously,
   * and the test framework does not wait for that, so they would be empty when assertions run.
   */
  private fun runBarcodeTest(block: suspend ComposeUiTest.() -> Unit): TestResult =
    runComposeUiTest {
      Res.allStringResources.values.forEach { getString(it) }
      block()
    }

  /** Shows the widget and, like the view model, feeds the answers it reports back into it. */
  private fun ComposeUiTest.setBarcodeItem(answer: String?) {
    var answers by mutableStateOf(listOfNotNull(answer).map(::stringAnswer))
    setContent {
      QuestionnaireTheme {
        BarcodeItemViewFactory.Content(
          questionnaireViewItem =
            QuestionnaireViewItem(
              Questionnaire.Item(
                linkId = FhirString(value = "barcode-item"),
                type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
                text = FhirString(value = QUESTION),
              ),
              QuestionnaireResponse.Item(
                linkId = FhirString(value = "barcode-item"),
                answer = answers,
              ),
              validationResult = NotValidated,
              answersChangedCallback = { _, _, newAnswers, _ ->
                reportedAnswers += newAnswers.map { it.value?.asString()?.value?.value }
                answers = newAnswers
              },
            ),
          cameraPermissionProvider = permissionProvider,
          cameraPreview = { modifier, onResult ->
            Button(onClick = { onResult(scanResult) }, modifier = modifier) { Text(CAMERA) }
          },
        )
      }
    }
  }

  private fun ComposeUiTest.openScannerAndScan(from: String) {
    onNodeWithText(from).performClick()
    waitUntilExactlyOneExists(hasText(CAMERA))
    onNodeWithText(CAMERA).performClick()
  }

  private class FakeCameraPermissionProvider : CameraPermissionProvider {
    var isDenied = false
    var permissionRequests = 0
    var settingsOpened = 0

    override suspend fun providePermission() {
      permissionRequests++
      if (isDenied) throw Exception("permission denied")
    }

    override fun openSettings() {
      settingsOpened++
    }
  }

  private companion object {
    const val QUESTION = "Scan the sample"
    const val CAMERA = "fake camera"
    const val SCAN_BARCODE = "SCAN BARCODE"
    const val RESCAN = "RE-SCAN"
    const val CANCEL = "Cancel"
    const val PERMISSION_REQUIRED = "Camera Permission Required"
    const val OPEN_SETTINGS = "Open Settings"

    fun scanned(data: String) =
      BarcodeResult.OnSuccess(Barcode(data, BarcodeFormat.FORMAT_QR_CODE, data.encodeToByteArray()))

    fun stringAnswer(value: String) =
      QuestionnaireResponse.Item.Answer(
        value = QuestionnaireResponse.Item.Answer.Value.String(value = FhirString(value = value))
      )
  }
}
