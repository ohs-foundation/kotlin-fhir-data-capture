/*
 * Copyright 2025-2026 Open Health Stack Foundation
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
package dev.ohs.fhir.datacapture.views.factories

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.requestFocus
import dev.ohs.fhir.datacapture.DataCaptureConfig
import dev.ohs.fhir.datacapture.LocalDataCaptureConfig
import dev.ohs.fhir.datacapture.extensions.EXTENSION_ENTRY_FORMAT_URL
import dev.ohs.fhir.datacapture.extensions.FhirR4Boolean
import dev.ohs.fhir.datacapture.extensions.FhirR4String
import dev.ohs.fhir.datacapture.runComposeUiTest
import dev.ohs.fhir.datacapture.theme.QuestionnaireTheme
import dev.ohs.fhir.datacapture.validation.Invalid
import dev.ohs.fhir.datacapture.validation.NotValidated
import dev.ohs.fhir.datacapture.views.QuestionTextConfiguration
import dev.ohs.fhir.datacapture.views.QuestionnaireViewItem
import dev.ohs.fhir.datacapture.views.components.EDIT_TEXT_FIELD_TEST_TAG
import dev.ohs.fhir.datacapture.views.components.ERROR_TEXT_AT_HEADER_TEST_TAG
import dev.ohs.fhir.datacapture.views.components.QUESTION_HEADER_TAG
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.Integer
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Duration

@OptIn(ExperimentalTestApi::class)
class SingleLineTextInputFactoryTest {

  @Composable
  fun QuestionnaireEditTextSingleLineView(questionnaireViewItem: QuestionnaireViewItem) {
    // The debounce uses a real delay(), which runComposeUiTest's virtual clock does not resume on
    // non-Android targets (https://github.com/JetBrains/compose-multiplatform/issues/4805).
    // EditTextFieldStateTest covers the debounce itself.
    CompositionLocalProvider(
      LocalDataCaptureConfig provides DataCaptureConfig(textInputDebounce = Duration.ZERO)
    ) {
      QuestionnaireTheme { SingleLineTextInputFactory.Content(questionnaireViewItem) }
    }
  }

  @Test
  fun shouldSetQuestionnaireHeader() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
              text = FhirR4String(value = "Question?"),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
          )
      )
    }

    onNodeWithTag(QUESTION_HEADER_TAG).assertTextEquals("Question?")
  }

  @Test
  fun shouldShowEntryFormatAsPlaceholder() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
              extension =
                listOf(
                  Extension(
                    url = EXTENSION_ENTRY_FORMAT_URL,
                    value = Extension.Value.String(value = FhirR4String(value = "8 digits")),
                  )
                ),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
          )
      )
    }

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).requestFocus()

    onNodeWithText("8 digits", useUnmergedTree = true).assertIsDisplayed()
  }

  @Test
  fun shouldSetInputText() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
            ),
            QuestionnaireResponse.Item(
              linkId = FhirR4String(value = "string-item"),
              answer =
                listOf(
                  QuestionnaireResponse.Item.Answer(
                    value =
                      QuestionnaireResponse.Item.Answer.Value.String(
                        value = FhirR4String(value = "Answer")
                      )
                  )
                ),
            ),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
          )
      )
    }

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("Answer")
  }

  @Test
  fun shouldSetInputTextToEmpty() = runComposeUiTest {
    var questionnaireViewItem by
      mutableStateOf(
        QuestionnaireViewItem(
          Questionnaire.Item(
            linkId = FhirR4String(value = "string-item"),
            type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
          ),
          QuestionnaireResponse.Item(
            linkId = FhirR4String(value = "string-item"),
            answer =
              listOf(
                QuestionnaireResponse.Item.Answer(
                  value =
                    QuestionnaireResponse.Item.Answer.Value.String(
                      value = FhirR4String(value = "Answer")
                    )
                )
              ),
          ),
          validationResult = NotValidated,
          answersChangedCallback = { _, _, _, _ -> },
        )
      )

    setContent { QuestionnaireEditTextSingleLineView(questionnaireViewItem) }

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("Answer")

    questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "string-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
        ),
        QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
        validationResult = NotValidated,
        answersChangedCallback = { _, _, _, _ -> },
      )

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("")
  }

  @Test
  fun shouldSetQuestionnaireResponseItemAnswer() = runComposeUiTest {
    var answers: List<QuestionnaireResponse.Item.Answer>? = null
    val questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "string-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
        ),
        QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
        validationResult = NotValidated,
        answersChangedCallback = { _, _, result, _ -> answers = result },
      )

    setContent { QuestionnaireEditTextSingleLineView(questionnaireViewItem) }
    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).performTextReplacement("Answer")
    waitUntil { answers != null }

    answers!!.single().value!!.asString()!!.value.value!!.shouldBe("Answer")
  }

  @Test
  fun shouldSetQuestionnaireResponseItemAnswerToEmpty() = runComposeUiTest {
    val questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "string-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
        ),
        QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
        validationResult = NotValidated,
        answersChangedCallback = { _, _, _, _ -> },
      )
    setContent { QuestionnaireEditTextSingleLineView(questionnaireViewItem) }
    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).performTextReplacement("")
    waitForIdle()

    questionnaireViewItem.answers.shouldBeEmpty()
  }

  @Test
  fun displayValidationResult_noError_shouldShowNoErrorMessage() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
              extension =
                listOf(
                  Extension(
                    url = "http://hl7.org/fhir/StructureDefinition/minLength",
                    value = Extension.Value.Integer(value = Integer(value = 10)),
                  )
                ),
            ),
            QuestionnaireResponse.Item(
              linkId = FhirR4String(value = "string-item"),
              answer =
                listOf(
                  QuestionnaireResponse.Item.Answer(
                    value =
                      QuestionnaireResponse.Item.Answer.Value.String(
                        value = FhirR4String(value = "hello there")
                      )
                  )
                ),
            ),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
          )
      )
    }

    onNodeWithContentDescription("Error").assertDoesNotExist()
  }

  @Test
  fun displayValidationResult_error_shouldShowErrorMessage() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
              extension =
                listOf(
                  Extension(
                    url = "http://hl7.org/fhir/StructureDefinition/minLength",
                    value = Extension.Value.Integer(value = Integer(value = 10)),
                  )
                ),
            ),
            QuestionnaireResponse.Item(
              linkId = FhirR4String(value = "string-item"),
              answer =
                listOf(
                  QuestionnaireResponse.Item.Answer(
                    value =
                      QuestionnaireResponse.Item.Answer.Value.String(
                        value = FhirR4String(value = "hello")
                      )
                  )
                ),
            ),
            validationResult =
              Invalid(
                listOf("The minimum number of characters that are permitted in the answer is: 10")
              ),
            answersChangedCallback = { _, _, _, _ -> },
          )
      )
    }

    onNodeWithContentDescription("Error").assertIsDisplayed()
    onNodeWithText("The minimum number of characters that are permitted in the answer is: 10")
      .assertIsDisplayed()
  }

  @Test
  fun hidesErrorTextviewInTheHeader() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
          )
      )
    }

    onNodeWithTag(ERROR_TEXT_AT_HEADER_TEST_TAG).assertDoesNotExist()
  }

  @Test
  fun bindReadOnlyShouldDisableView() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
              readOnly = FhirR4Boolean(value = true),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
          )
      )
    }

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertIsNotEnabled()
  }

  @Test
  fun showAsterisk() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
              text = FhirR4String(value = "Question?"),
              required = FhirR4Boolean(value = true),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
            questionViewTextConfiguration = QuestionTextConfiguration(showAsterisk = true),
          )
      )
    }

    onNodeWithTag(QUESTION_HEADER_TAG).assertTextEquals("Question? *")
  }

  @Test
  fun hideAsterisk() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
              text = FhirR4String(value = "Question?"),
              required = FhirR4Boolean(value = true),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
            questionViewTextConfiguration = QuestionTextConfiguration(showAsterisk = false),
          )
      )
    }

    onNodeWithTag(QUESTION_HEADER_TAG).assertTextEquals("Question?")
  }

  @Test
  fun showsRequiredText() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
              required = FhirR4Boolean(value = true),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
            questionViewTextConfiguration = QuestionTextConfiguration(showRequiredText = true),
          )
      )
    }

    onNodeWithText("Required", substring = true).assertIsDisplayed()
  }

  @Test
  fun hideRequiredText() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
              required = FhirR4Boolean(value = true),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
            questionViewTextConfiguration = QuestionTextConfiguration(showRequiredText = false),
          )
      )
    }

    onNodeWithText("Required").assertDoesNotExist()
  }

  @Test
  fun showOptionalText() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
            questionViewTextConfiguration = QuestionTextConfiguration(showOptionalText = true),
          )
      )
    }

    onNodeWithText("Optional", substring = true).assertIsDisplayed()
  }

  @Test
  fun hideOptionalText() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextSingleLineView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "string-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "string-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
            questionViewTextConfiguration = QuestionTextConfiguration(showOptionalText = false),
          )
      )
    }

    onNodeWithText("Optional").assertDoesNotExist()
  }

  @Test
  fun displaysCorrectTextOnQuestionnaireViewItemAnswerUpdate() = runComposeUiTest {
    var questionnaireViewItem by
      mutableStateOf(
        QuestionnaireViewItem(
          Questionnaire.Item(
            linkId = FhirR4String(value = "string-item"),
            type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
            text = FhirR4String(value = "First Name"),
          ),
          QuestionnaireResponse.Item(
            linkId = FhirR4String(value = "string-item"),
            answer =
              listOf(
                QuestionnaireResponse.Item.Answer(
                  value =
                    QuestionnaireResponse.Item.Answer.Value.String(
                      value = FhirR4String(value = "Jane")
                    )
                )
              ),
          ),
          validationResult = NotValidated,
          answersChangedCallback = { _, _, _, _ -> },
        )
      )

    setContent { QuestionnaireEditTextSingleLineView(questionnaireViewItem) }
    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("Jane")

    questionnaireViewItem =
      questionnaireViewItem.copy(
        questionnaireResponseItem =
          QuestionnaireResponse.Item(
            linkId = FhirR4String(value = "string-item"),
            answer =
              listOf(
                QuestionnaireResponse.Item.Answer(
                  value =
                    QuestionnaireResponse.Item.Answer.Value.String(
                      value = FhirR4String(value = "Janette")
                    )
                )
              ),
          )
      )

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("Janette")
  }
}
