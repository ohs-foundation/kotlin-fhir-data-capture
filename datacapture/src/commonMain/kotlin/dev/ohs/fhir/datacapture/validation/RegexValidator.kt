/*
 * Copyright 2023-2026 Open Health Stack Foundation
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
package dev.ohs.fhir.datacapture.validation

import co.touchlab.kermit.Logger
import dev.ohs.fhir.datacapture.extensions.entryFormat
import dev.ohs.fhir.datacapture.extensions.primitiveValueAsString
import dev.ohs.fhir.model.r4.Expression
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import kotlin_fhir_data_capture.datacapture.generated.resources.Res
import kotlin_fhir_data_capture.datacapture.generated.resources.regex_validation_error_msg
import kotlin_fhir_data_capture.datacapture.generated.resources.regex_validation_error_msg_with_entry_format
import org.jetbrains.compose.resources.getString

internal const val REGEX_EXTENSION_URL = "http://hl7.org/fhir/StructureDefinition/regex"

/**
 * A validator to check if the answer matches a given regular expression. The error message gives
 * the item's entry format (see https://hl7.org/fhir/R4/extension-entryformat.html) if it has one,
 * and not the regular expression.
 *
 * <p>Only primitive types permitted in questionnaires response are subjected to this validation.
 * See https://www.hl7.org/fhir/valueset-item-type.html#expansion
 */
internal object RegexValidator :
  AnswerExtensionConstraintValidator(
    url = REGEX_EXTENSION_URL,
    predicate =
      predicate@{ constraintValue: Extension.Value, answer: QuestionnaireResponse.Item.Answer ->
        val regex = constraintValue.asString()?.value?.value
        val answerString = answer.primitiveValueAsString
        if (regex == null || answerString == null) {
          return@predicate false
        }
        try {
          !regex.toRegex().matches(answerString)
        } catch (e: IllegalArgumentException) {
          Logger.w("Can't parse regex: $regex", e)
          false
        }
      },
    messageGenerator = { getString(Res.string.regex_validation_error_msg) },
  ) {
  override suspend fun validate(
    questionnaireItem: Questionnaire.Item,
    answer: QuestionnaireResponse.Item.Answer,
    expressionEvaluator: suspend (Expression) -> Any?,
  ): ConstraintValidator.Result {
    val result = super.validate(questionnaireItem, answer, expressionEvaluator)
    val entryFormat = questionnaireItem.entryFormat
    if (result.isValid || entryFormat.isNullOrBlank()) return result
    return ConstraintValidator.Result(
      false,
      getString(Res.string.regex_validation_error_msg_with_entry_format, entryFormat),
    )
  }
}
