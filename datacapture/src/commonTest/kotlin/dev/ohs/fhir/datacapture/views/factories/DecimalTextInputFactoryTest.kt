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
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextReplacement
import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import dev.ohs.fhir.datacapture.DataCaptureConfig
import dev.ohs.fhir.datacapture.LocalDataCaptureConfig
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
import dev.ohs.fhir.datacapture.views.components.UNIT_TEXT_TEST_TAG
import dev.ohs.fhir.model.r4.Code
import dev.ohs.fhir.model.r4.Coding
import dev.ohs.fhir.model.r4.Decimal
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.FhirDecimal
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Duration

@OptIn(ExperimentalTestApi::class)
class DecimalTextInputFactoryTest {

  @Composable
  fun QuestionnaireEditTextDecimalView(questionnaireViewItem: QuestionnaireViewItem) {
    // The debounce uses a real delay(), which runComposeUiTest's virtual clock does not resume on
    // non-Android targets (https://github.com/JetBrains/compose-multiplatform/issues/4805).
    // EditTextFieldStateTest covers the debounce itself.
    CompositionLocalProvider(
      LocalDataCaptureConfig provides DataCaptureConfig(textInputDebounce = Duration.ZERO)
    ) {
      QuestionnaireTheme { DecimalTextInputFactory.Content(questionnaireViewItem) }
    }
  }

  @Test
  fun shouldSetQuestionnaireHeader() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
              text = FhirR4String(value = "Question?"),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
          )
      )
    }

    onNodeWithTag(QUESTION_HEADER_TAG).assertTextEquals("Question?")
  }

  @Test
  fun shouldSetInputText() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
            ),
            QuestionnaireResponse.Item(
              linkId = FhirR4String(value = "decimal-item"),
              answer =
                listOf(
                  QuestionnaireResponse.Item.Answer(
                    value =
                      QuestionnaireResponse.Item.Answer.Value.Decimal(
                        value = Decimal(value = FhirDecimal.fromBigDecimal("1.1".toBigDecimal()))
                      )
                  )
                ),
            ),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
          )
      )
    }

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("1.1")
  }

  @Test
  fun shouldSetInputTextToEmpty() = runComposeUiTest {
    var questionnaireViewItem by
      mutableStateOf(
        QuestionnaireViewItem(
          Questionnaire.Item(
            linkId = FhirR4String(value = "decimal-item"),
            type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
          ),
          QuestionnaireResponse.Item(
            linkId = FhirR4String(value = "decimal-item"),
            answer =
              listOf(
                QuestionnaireResponse.Item.Answer(
                  value =
                    QuestionnaireResponse.Item.Answer.Value.Decimal(
                      value = Decimal(value = FhirDecimal.fromBigDecimal("1.1".toBigDecimal()))
                    )
                )
              ),
          ),
          validationResult = NotValidated,
          answersChangedCallback = { _, _, _, _ -> },
        )
      )

    setContent { QuestionnaireEditTextDecimalView(questionnaireViewItem) }

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("1.1")

    questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "decimal-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
        ),
        QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
        validationResult = NotValidated,
        answersChangedCallback = { _, _, _, _ -> },
      )

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("")
  }

  @Test
  fun shouldSetUnitText() = runComposeUiTest {
    val questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "decimal-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
          extension =
            listOf(
              Extension(
                url = "http://hl7.org/fhir/StructureDefinition/questionnaire-unit",
                value = Extension.Value.Coding(value = Coding(code = Code(value = "kg"))),
              )
            ),
        ),
        QuestionnaireResponse.Item(
          linkId = FhirR4String(value = "decimal-item"),
          answer =
            listOf(
              QuestionnaireResponse.Item.Answer(
                value =
                  QuestionnaireResponse.Item.Answer.Value.Decimal(
                    value = Decimal(value = FhirDecimal.fromBigDecimal("1.1".toBigDecimal()))
                  )
              )
            ),
        ),
        validationResult = NotValidated,
        answersChangedCallback = { _, _, _, _ -> },
      )

    setContent { QuestionnaireEditTextDecimalView(questionnaireViewItem) }

    onNodeWithTag(UNIT_TEXT_TEST_TAG).assertIsDisplayed().assertTextEquals("kg")
  }

  @Test
  fun shouldClearUnitText() = runComposeUiTest {
    var questionnaireViewItem by
      mutableStateOf(
        QuestionnaireViewItem(
          Questionnaire.Item(
            linkId = FhirR4String(value = "decimal-item"),
            type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
            extension =
              listOf(
                Extension(
                  url = "http://hl7.org/fhir/StructureDefinition/questionnaire-unit",
                  value = Extension.Value.Coding(value = Coding(code = Code("kg"))),
                )
              ),
          ),
          QuestionnaireResponse.Item(
            linkId = FhirR4String(value = "decimal-item"),
            answer =
              listOf(
                QuestionnaireResponse.Item.Answer(
                  value =
                    QuestionnaireResponse.Item.Answer.Value.Decimal(
                      value = Decimal(value = FhirDecimal.fromBigDecimal("1.1".toBigDecimal()))
                    )
                )
              ),
          ),
          validationResult = NotValidated,
          answersChangedCallback = { _, _, _, _ -> },
        )
      )

    setContent { QuestionnaireEditTextDecimalView(questionnaireViewItem) }
    questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "decimal-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
        ),
        QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
        validationResult = NotValidated,
        answersChangedCallback = { _, _, _, _ -> },
      )

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("")
    onNodeWithTag(UNIT_TEXT_TEST_TAG).assertDoesNotExist()
  }

  @Test
  fun shouldSetQuestionnaireResponseItemAnswerIfTextIsValid() = runComposeUiTest {
    var answers: List<QuestionnaireResponse.Item.Answer>? = null
    val questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "decimal-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
        ),
        QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
        validationResult = NotValidated,
        answersChangedCallback = { _, _, result, _ -> answers = result },
      )

    setContent { QuestionnaireEditTextDecimalView(questionnaireViewItem) }
    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).performTextReplacement("1.1")
    waitUntil { answers != null }

    answers!!.single().value?.asDecimal()?.value?.value?.asBigDecimal().shouldBe(1.1.toBigDecimal())
  }

  @Test
  fun shouldSetQuestionnaireResponseItemAnswerToEmpty() = runComposeUiTest {
    val questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "decimal-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
        ),
        QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
        validationResult = NotValidated,
        answersChangedCallback = { _, _, _, _ -> },
      )
    setContent { QuestionnaireEditTextDecimalView(questionnaireViewItem) }
    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).performTextReplacement("")
    waitForIdle()

    questionnaireViewItem.answers.shouldBeEmpty()
  }

  @Test
  fun shouldSetDraftAnswerIfTextIsInvalid() = runComposeUiTest {
    var draftAnswer: Any? = null
    val questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "decimal-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
        ),
        QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
        validationResult = NotValidated,
        answersChangedCallback = { _, _, _, result -> draftAnswer = result },
      )
    setContent { QuestionnaireEditTextDecimalView(questionnaireViewItem) }
    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).performTextReplacement("1.1.1.1")
    waitUntil { draftAnswer != null }

    (draftAnswer as String).shouldBe("1.1.1.1")
  }

  @Test
  fun displayValidationResultShouldShowNoErrorMessage() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
              extension =
                listOf(
                  Extension(
                    url = "http://hl7.org/fhir/StructureDefinition/minValue",
                    value =
                      Extension.Value.Decimal(
                        value = Decimal(value = FhirDecimal.fromBigDecimal("2.2".toBigDecimal()))
                      ),
                  ),
                  Extension(
                    url = "http://hl7.org/fhir/StructureDefinition/maxValue",
                    value =
                      Extension.Value.Decimal(
                        value = Decimal(value = FhirDecimal.fromBigDecimal("4.4".toBigDecimal()))
                      ),
                  ),
                ),
            ),
            QuestionnaireResponse.Item(
              linkId = FhirR4String(value = "decimal-item"),
              answer =
                listOf(
                  QuestionnaireResponse.Item.Answer(
                    value =
                      QuestionnaireResponse.Item.Answer.Value.Decimal(
                        value = Decimal(value = FhirDecimal.fromBigDecimal("3.3".toBigDecimal()))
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
  fun displayValidationResultShouldShowErrorMessage() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
              extension =
                listOf(
                  Extension(
                    url = "http://hl7.org/fhir/StructureDefinition/minValue",
                    value =
                      Extension.Value.Decimal(
                        value = Decimal(value = FhirDecimal.fromBigDecimal("2.1".toBigDecimal()))
                      ),
                  ),
                  Extension(
                    url = "http://hl7.org/fhir/StructureDefinition/maxValue",
                    value =
                      Extension.Value.Decimal(
                        value = Decimal(value = FhirDecimal.fromBigDecimal("4.2".toBigDecimal()))
                      ),
                  ),
                ),
            ),
            QuestionnaireResponse.Item(
              linkId = FhirR4String(value = "decimal-item"),
              answer =
                listOf(
                  QuestionnaireResponse.Item.Answer(
                    value =
                      QuestionnaireResponse.Item.Answer.Value.Decimal(
                        value = Decimal(value = FhirDecimal.fromBigDecimal("1.1".toBigDecimal()))
                      )
                  )
                ),
            ),
            validationResult = Invalid(listOf("Minimum value allowed is:2.1")),
            answersChangedCallback = { _, _, _, _ -> },
          )
      )
    }

    onNodeWithContentDescription("Error").assertIsDisplayed()
    onNodeWithText("Minimum value allowed is:2.1").assertIsDisplayed()
  }

  @Test
  fun hidesErrorTextviewInTheHeader() = runComposeUiTest {
    setContent {
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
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
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
              readOnly = FhirR4Boolean(value = true),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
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
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
              text = FhirR4String(value = "Question?"),
              required = FhirR4Boolean(value = true),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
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
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
              text = FhirR4String(value = "Question?"),
              required = FhirR4Boolean(value = true),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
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
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
              required = FhirR4Boolean(value = true),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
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
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
              required = FhirR4Boolean(value = true),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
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
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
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
      QuestionnaireEditTextDecimalView(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirR4String(value = "decimal-item"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
            ),
            QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
            validationResult = NotValidated,
            answersChangedCallback = { _, _, _, _ -> },
            questionViewTextConfiguration = QuestionTextConfiguration(showOptionalText = false),
          )
      )
    }

    onNodeWithText("Optional").assertDoesNotExist()
  }

  @Test
  fun bindAgainShouldRemovePreviousText() = runComposeUiTest {
    var questionnaireViewItem by
      mutableStateOf(
        QuestionnaireViewItem(
          Questionnaire.Item(
            linkId = FhirR4String(value = "decimal-item"),
            type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
          ),
          QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
          validationResult = NotValidated,
          answersChangedCallback = { _, _, _, _ -> },
          draftAnswer = "1.1.1.1",
        )
      )

    setContent { QuestionnaireEditTextDecimalView(questionnaireViewItem) }

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG, useUnmergedTree = true).assertTextEquals("1.1.1.1")

    questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "decimal-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
        ),
        QuestionnaireResponse.Item(linkId = FhirR4String(value = "decimal-item")),
        validationResult = NotValidated,
        answersChangedCallback = { _, _, _, _ -> },
      )

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG, useUnmergedTree = true).assertTextEquals("")
  }

  @Test
  fun displaysCorrectTextOnQuestionnaireViewItemAnswerUpdate() = runComposeUiTest {
    var questionnaireViewItem by
      mutableStateOf(
        QuestionnaireViewItem(
          Questionnaire.Item(
            linkId = FhirR4String(value = "decimal-item"),
            type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
            text = FhirR4String(value = "Weight"),
          ),
          QuestionnaireResponse.Item(
            linkId = FhirR4String(value = "decimal-item"),
            answer =
              listOf(
                QuestionnaireResponse.Item.Answer(
                  value =
                    QuestionnaireResponse.Item.Answer.Value.Decimal(
                      value = Decimal(value = FhirDecimal.fromBigDecimal("124.5".toBigDecimal()))
                    )
                )
              ),
          ),
          validationResult = NotValidated,
          answersChangedCallback = { _, _, _, _ -> },
        )
      )

    setContent { QuestionnaireEditTextDecimalView(questionnaireViewItem) }
    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("124.5")

    questionnaireViewItem =
      questionnaireViewItem.copy(
        questionnaireResponseItem =
          QuestionnaireResponse.Item(
            linkId = FhirR4String(value = "decimal-item"),
            answer =
              listOf(
                QuestionnaireResponse.Item.Answer(
                  value =
                    QuestionnaireResponse.Item.Answer.Value.Decimal(
                      value = Decimal(value = FhirDecimal.fromBigDecimal("124.578".toBigDecimal()))
                    )
                )
              ),
          )
      )
    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("124.578")
  }

  @Test
  fun shouldKeepTypedTextWhenSavedAnswerIsFormattedDifferently() = runComposeUiTest {
    // As in the view model, the answers are replaced in place and the view item is re-emitted.
    val responseItem =
      QuestionnaireResponse.Item(
        linkId = FhirR4String(value = "decimal-item"),
        answer = mutableListOf(),
      )
    var saveCount = 0
    var questionnaireViewItem: QuestionnaireViewItem? by mutableStateOf(null, neverEqualPolicy())
    questionnaireViewItem =
      QuestionnaireViewItem(
        Questionnaire.Item(
          linkId = FhirR4String(value = "decimal-item"),
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
        ),
        responseItem,
        validationResult = NotValidated,
        answersChangedCallback = { _, item, answers, _ ->
          (item.answer as MutableList).apply {
            clear()
            addAll(answers)
          }
          saveCount++
          questionnaireViewItem = questionnaireViewItem!!.copy()
        },
      )

    lateinit var focusManager: FocusManager
    setContent {
      focusManager = LocalFocusManager.current
      QuestionnaireEditTextDecimalView(questionnaireViewItem!!)
    }

    // Each step changes the saved value, and the saved value is formatted differently from the
    // typed text (e.g. `1.` is saved as 1, `2.50` as 2.5).
    listOf("1.", "2.50", "1.00", "1.005").forEach { text ->
      val savesBefore = saveCount
      onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).performTextReplacement(text)
      waitUntil { saveCount > savesBefore }
      waitForIdle()
      onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals(text)
      // The typed text stays after the field loses focus.
      runOnIdle { focusManager.clearFocus() }
      waitForIdle()
      onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals(text)
    }
    responseItem.answer
      .single()
      .value
      ?.asDecimal()
      ?.value
      ?.value
      ?.asBigDecimal()
      .shouldBe("1.005".toBigDecimal())
  }

  @Test
  fun shouldShowAnswerReplacedInPlaceWithDifferentValue() = runComposeUiTest {
    // As in the view model when a calculatedExpression changes the answer.
    val responseItem =
      QuestionnaireResponse.Item(
        linkId = FhirR4String(value = "decimal-item"),
        answer = mutableListOf(decimalAnswer("1")),
      )
    var questionnaireViewItem by
      mutableStateOf(
        QuestionnaireViewItem(
          Questionnaire.Item(
            linkId = FhirR4String(value = "decimal-item"),
            type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
          ),
          responseItem,
          validationResult = NotValidated,
          answersChangedCallback = { _, _, _, _ -> },
        ),
        neverEqualPolicy(),
      )

    setContent { QuestionnaireEditTextDecimalView(questionnaireViewItem) }
    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("1")

    (responseItem.answer as MutableList).apply {
      clear()
      add(decimalAnswer("3.5"))
    }
    questionnaireViewItem = questionnaireViewItem.copy()

    onNodeWithTag(EDIT_TEXT_FIELD_TEST_TAG).assertTextEquals("3.5")
  }

  private fun decimalAnswer(value: String) =
    QuestionnaireResponse.Item.Answer(
      value =
        QuestionnaireResponse.Item.Answer.Value.Decimal(
          value = Decimal(value = FhirDecimal.fromBigDecimal(value.toBigDecimal()))
        )
    )
}
