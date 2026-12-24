/*
 * Copyright 2022-2026 Open Health Stack Foundation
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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.ionspin.kotlin.bignum.decimal.BigDecimal
import dev.ohs.fhir.datacapture.LocalDataCaptureConfig
import dev.ohs.fhir.datacapture.extensions.hasCode
import dev.ohs.fhir.datacapture.extensions.hasDisplay
import dev.ohs.fhir.datacapture.extensions.itemMedia
import dev.ohs.fhir.datacapture.extensions.localizedFlyoverAnnotatedString
import dev.ohs.fhir.datacapture.extensions.toBigDecimalOrNull
import dev.ohs.fhir.datacapture.extensions.toCoding
import dev.ohs.fhir.datacapture.extensions.unitOption
import dev.ohs.fhir.datacapture.theme.QuestionnaireTheme
import dev.ohs.fhir.datacapture.validation.Invalid
import dev.ohs.fhir.datacapture.views.QuestionnaireViewItem
import dev.ohs.fhir.datacapture.views.components.DropDownAnswerOption
import dev.ohs.fhir.datacapture.views.components.DropDownItem
import dev.ohs.fhir.datacapture.views.components.EditTextFieldItem
import dev.ohs.fhir.datacapture.views.components.EditTextFieldState
import dev.ohs.fhir.datacapture.views.components.Header
import dev.ohs.fhir.datacapture.views.components.MediaItem
import dev.ohs.fhir.datacapture.views.components.getRequiredOrOptionalText
import dev.ohs.fhir.model.r4.Coding
import dev.ohs.fhir.model.r4.Decimal
import dev.ohs.fhir.model.r4.FhirDecimal
import dev.ohs.fhir.model.r4.Quantity
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import kotlinx.coroutines.launch

internal object QuantityViewFactory : QuestionnaireItemViewFactory {
  @Composable
  override fun Content(questionnaireViewItem: QuestionnaireViewItem) {
    val coroutineScope = rememberCoroutineScope()
    val text = remember(questionnaireViewItem) { uiInputText(questionnaireViewItem) }
    val isReadOnly =
      remember(questionnaireViewItem) {
        questionnaireViewItem.questionnaireItem.readOnly?.value ?: false
      }
    val requiredOptionalText = getRequiredOrOptionalText(questionnaireViewItem)
    val unitOptions =
      remember(questionnaireViewItem) { questionnaireViewItem.questionnaireItem.unitOption }
    val dropDownOptions =
      remember(unitOptions) { unitOptions.mapNotNull { it.toDropDownAnswerOption() } }
    val selectedOption =
      remember(questionnaireViewItem) {
        unitTextCoding(questionnaireViewItem)?.toDropDownAnswerOption()
          ?: dropDownOptions.singleOrNull() // Select if it has only one option
      }

    var quantity by
      remember(questionnaireViewItem) {
        mutableStateOf(UiQuantity(text, selectedOption?.findCoding(unitOptions)))
      }

    val validationUiMessage =
      remember(questionnaireViewItem.validationResult) {
        when (val validationResult = questionnaireViewItem.validationResult) {
          is Invalid -> validationResult.singleStringValidationMessage
          else -> null
        }
      }

    LaunchedEffect(quantity) {
      coroutineScope.launch { handleInput(questionnaireViewItem, quantity) }
    }

    val textInputDebounce = LocalDataCaptureConfig.current.textInputDebounce
    val composeViewQuestionnaireState =
      remember(questionnaireViewItem, textInputDebounce) {
        EditTextFieldState(
          initialInputText = text,
          handleTextInputChange = {
            val typedQuantity = UiQuantity(it, quantity.unitDropDown)
            quantity = typedQuantity
            // Handled here as well as in the effect above, so that the caller can wait for it.
            handleInput(questionnaireViewItem, typedQuantity)
          },
          coroutineScope = coroutineScope,
          debounce = textInputDebounce,
          hint = questionnaireViewItem.enabledDisplayItems.localizedFlyoverAnnotatedString,
          helperText = validationUiMessage.takeIf { !it.isNullOrBlank() } ?: requiredOptionalText,
          isError = !validationUiMessage.isNullOrBlank(),
          isReadOnly = isReadOnly,
          keyboardOptions =
            KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
          isMultiLine = false,
        )
      }
    DisposableEffect(composeViewQuestionnaireState) {
      onDispose { composeViewQuestionnaireState.dispose() }
    }

    Column(
      modifier =
        Modifier.fillMaxWidth()
          .padding(
            horizontal = QuestionnaireTheme.dimensions.itemMarginHorizontal,
            vertical = QuestionnaireTheme.dimensions.itemMarginVertical,
          )
    ) {
      Header(questionnaireViewItem)
      questionnaireViewItem.questionnaireItem.itemMedia?.let { MediaItem(it) }

      Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        EditTextFieldItem(
          modifier = Modifier.weight(1f),
          textFieldState = composeViewQuestionnaireState,
        )
        Spacer(modifier = Modifier.width(QuestionnaireTheme.dimensions.itemMarginHorizontal))
        DropDownItem(
          modifier = Modifier.weight(1f),
          enabled = !isReadOnly,
          selectedOption = selectedOption,
          isError = !validationUiMessage.isNullOrBlank(),
          options = dropDownOptions,
        ) { answerOption ->
          quantity = UiQuantity(quantity.value, answerOption?.findCoding(unitOptions))
        }
      }
    }
  }

  private suspend fun handleInput(questionnaireViewItem: QuestionnaireViewItem, input: UiQuantity) {
    var decimal: BigDecimal? = null
    var unit: Coding? = null

    // Read decimal value and unit from complete answer
    questionnaireViewItem.answers.singleOrNull()?.let {
      val quantity = it.value?.asQuantity()?.value
      decimal = quantity?.value?.value?.asBigDecimal()
      unit = quantity?.toCoding()
    }

    // Read decimal value and unit from partial answer
    questionnaireViewItem.draftAnswer?.let {
      when (it) {
        is BigDecimal -> decimal = it
        is Coding -> unit = it
      }
    }

    // Update decimal value and unit
    input.value?.let { decimal = it.toBigDecimalOrNull() }
    input.unitDropDown?.let { unit = it }

    val answer =
      if (decimal != null && unit != null) {
        // Both exist: Create the full Quantity Answer
        QuestionnaireResponse.Item.Answer(
          value =
            QuestionnaireResponse.Item.Answer.Value.Quantity(
              Quantity(
                value = Decimal(value = decimal?.let(FhirDecimal::fromBigDecimal)),
                unit = unit.display,
                code = unit.code,
                system = unit.system,
              )
            )
        )
      } else {
        // One or both are null: Use the non-null one as a draft, or clear if both null
        decimal ?: unit
      }
    when (answer) {
      null -> questionnaireViewItem.clearAnswer()
      is QuestionnaireResponse.Item.Answer -> questionnaireViewItem.setAnswer(answer)
      else -> questionnaireViewItem.setDraftAnswer(answer)
    }
  }

  private fun uiInputText(questionnaireViewItem: QuestionnaireViewItem): String =
    questionnaireViewItem.answers
      .singleOrNull()
      ?.value
      ?.asQuantity()
      ?.value
      ?.value
      ?.value
      ?.asBigDecimal()
      ?.toStringExpanded()
      ?: questionnaireViewItem.draftAnswer?.let { if (it is BigDecimal) it.toString() else "" }
      ?: ""

  private fun unitTextCoding(questionnaireViewItem: QuestionnaireViewItem) =
    questionnaireViewItem.answers.singleOrNull()?.value?.asQuantity()?.value?.toCoding()
      ?: questionnaireViewItem.draftAnswer?.let { it as? Coding }
      ?: questionnaireViewItem.questionnaireItem.initial
        .firstOrNull()
        ?.value
        ?.asQuantity()
        ?.value
        ?.toCoding()

  private fun Coding.toDropDownAnswerOption() =
    takeIf { it.hasCode() || it.hasDisplay() }
      ?.let { DropDownAnswerOption(elementValue = it, displayString = it.display?.value ?: "") }

  private fun DropDownAnswerOption.findCoding(options: List<Coding>) =
    options.find { elementValue == it }
}

private data class UiQuantity(val value: String?, val unitDropDown: Coding?)
