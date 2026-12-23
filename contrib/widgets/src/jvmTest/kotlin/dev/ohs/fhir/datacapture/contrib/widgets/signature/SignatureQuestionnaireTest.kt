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
package dev.ohs.fhir.datacapture.contrib.widgets.signature

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.waitUntilDoesNotExist
import androidx.compose.ui.test.waitUntilExactlyOneExists
import androidx.compose.ui.unit.dp
import dev.ohs.fhir.datacapture.Questionnaire
import dev.ohs.fhir.datacapture.QuestionnaireConfig
import dev.ohs.fhir.datacapture.QuestionnaireItemViewFactoryMatcher
import dev.ohs.fhir.datacapture.QuestionnaireItemViewFactoryMatchersProvider
import dev.ohs.fhir.datacapture.views.QuestionnaireViewItem
import dev.ohs.fhir.datacapture.views.factories.QuestionnaireItemViewFactory
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.decodeToImageBitmap

/** Renders the widget through the public API, the way an app that depends on this module does. */
@OptIn(ExperimentalTestApi::class)
class SignatureQuestionnaireTest {

  private var response: QuestionnaireResponse? = null

  private val widget = RecordingFactory()

  @Test
  fun matcherNotRegistered_shouldShowFilePicker() = runComposeUiTest {
    setForm(matchers = emptyList())

    waitUntilExactlyOneExists(hasText(QUESTION, substring = true))
    onNodeWithText("Upload File").assertIsDisplayed()
    onNodeWithContentDescription(PAD).assertDoesNotExist()
  }

  /**
   * The view model changes the list of answers in place, so the widget gets the same list instance
   * before and after a save.
   */
  @Test
  fun sign_shouldKeepDrawingAndStayUnlocked() = runComposeUiTest {
    setForm()

    sign()

    onNodeWithText("Clear").assertIsEnabled()
    onNodeWithText("Done").assertIsEnabled()
    onNodeWithText("Edit").assertDoesNotExist()
    padShowsInk() shouldBe true
  }

  @Test
  fun signThenScrollAwayAndBack_shouldShowLockedSignature() = runComposeUiTest {
    setForm(questionsBelow = 30)
    sign()

    onNode(hasScrollToIndexAction()).performScrollToIndex(30)
    waitUntilDoesNotExist(hasContentDescription(PAD))
    onNode(hasScrollToIndexAction()).performScrollToIndex(0)

    waitUntilExactlyOneExists(hasText("Edit"))
    waitUntil { padShowsInk() }
  }

  @Test
  fun signThenSubmit_shouldReturnPngAttachment() = runComposeUiTest {
    setForm()
    sign()

    onNodeWithText("Submit").performClick()

    waitUntil { response != null }
    val answer = response!!.item.first { it.linkId.value == "signature" }.answer.single()
    val attachment = answer.value?.asAttachment()?.value.shouldNotBeNull()
    attachment.contentType?.value shouldBe "image/png"
    Base64.decode(attachment.data!!.value!!).decodeToImageBitmap().height shouldBe 270
  }

  @Test
  fun submitWithoutSigning_shouldShowRequiredError() = runComposeUiTest {
    setForm()
    waitUntilExactlyOneExists(hasContentDescription(PAD))
    onNodeWithText(MISSING_ANSWER).assertDoesNotExist()

    onNodeWithText("Submit").performClick()
    waitUntilExactlyOneExists(hasText("Fix questions"))
    onNodeWithText("Fix questions").performClick()

    waitUntilExactlyOneExists(hasText(MISSING_ANSWER))
    response.shouldBeNull()
  }

  @Test
  fun signThenReview_shouldShowQuestionAsAnswered() = runComposeUiTest {
    setForm(config = QuestionnaireConfig(showReviewPage = true))
    sign()

    onNodeWithText("Review").performClick()

    waitUntilExactlyOneExists(hasText("Signature"))
  }

  private fun ComposeUiTest.setForm(
    questionsBelow: Int = 0,
    config: QuestionnaireConfig = QuestionnaireConfig(),
    matchers: List<QuestionnaireItemViewFactoryMatcher> =
      listOf(SignatureItemViewFactoryMatcher.copy(factory = widget)),
  ) {
    setContent {
      val coroutineScope = rememberCoroutineScope()
      Questionnaire(
        questionnaireJson = form(questionsBelow),
        config = config,
        matchersProvider =
          object : QuestionnaireItemViewFactoryMatchersProvider {
            override fun get() = matchers
          },
        onSubmit = { getResponse -> coroutineScope.launch { response = getResponse() } },
        onCancel = {},
      )
    }
  }

  /** Draws a line and waits until the form has the answer. */
  private fun ComposeUiTest.sign() {
    waitUntilExactlyOneExists(hasContentDescription(PAD))
    onNodeWithContentDescription(PAD).performTouchInput {
      down(Offset(50.dp.toPx(), 90.dp.toPx()))
      repeat(10) { moveBy(Offset(10.dp.toPx(), 0f)) }
      up()
    }
    waitUntil { widget.hasAnswer }
    waitForIdle()
  }

  private fun ComposeUiTest.padShowsInk(): Boolean {
    val image = onNodeWithContentDescription(PAD).captureToImage()
    val density = image.height / 180f
    return image.toPixelMap()[(100 * density).toInt(), (90 * density).toInt()].red < 0.5f
  }

  /** The signature widget. Also records whether the form has given it an answer. */
  private class RecordingFactory : QuestionnaireItemViewFactory {
    var hasAnswer = false

    @Composable
    override fun Content(questionnaireViewItem: QuestionnaireViewItem) {
      SideEffect { hasAnswer = questionnaireViewItem.answers.isNotEmpty() }
      SignatureItemViewFactoryMatcher.factory.Content(questionnaireViewItem)
    }
  }

  private companion object {
    const val QUESTION = "Signature of the patient"
    const val PAD = "Signature pad"
    const val MISSING_ANSWER = "Missing answer for required field."

    /** A required signature, followed by [questionsBelow] text questions to scroll to. */
    fun form(questionsBelow: Int) =
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "item": [
          {
            "linkId": "signature",
            "type": "attachment",
            "text": "$QUESTION",
            "required": true,
            "extension": [
              {
                "url": "http://hl7.org/fhir/StructureDefinition/questionnaire-itemControl",
                "valueCodeableConcept": {
                  "coding": [
                    {
                      "system": "http://aidbox.io/questionnaire-itemControl",
                      "code": "signature"
                    }
                  ]
                }
              }
            ]
          }
          ${(1..questionsBelow).joinToString("") { """, { "linkId": "q$it", "type": "string", "text": "Question $it" }""" }}
        ]
      }
      """
        .trimIndent()
  }
}
