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
import dev.ohs.fhir.datacapture.extensions.primitiveValueAsString
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import kotlin_fhir_data_capture.datacapture.generated.resources.Res
import kotlin_fhir_data_capture.datacapture.generated.resources.regex_validation_error_msg
import org.jetbrains.compose.resources.getString

internal const val REGEX_EXTENSION_URL = "http://hl7.org/fhir/StructureDefinition/regex"

/**
 * A validator to check if the answer matches a given regular expression.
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
    messageGenerator = { constraintValue: Extension.Value ->
      getString(
        Res.string.regex_validation_error_msg,
        constraintValue.asString()?.value?.value.toString(),
      )
    },
  )
