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

import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import dev.ohs.fhir.datacapture.extensions.EXTENSION_ENTRY_FORMAT_URL
import dev.ohs.fhir.model.r4.Code
import dev.ohs.fhir.model.r4.Coding
import dev.ohs.fhir.model.r4.Decimal
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.FhirDecimal
import dev.ohs.fhir.model.r4.Integer
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import dev.ohs.fhir.model.r4.String as FhirString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class RegexValidatorTest {

  @Test
  fun shouldReturnValidResultIfRegexExtensionIsNotPresent() = runTest {
    val questionnaireItem =
      Questionnaire.Item.Builder(
          linkId = FhirString.Builder().apply { value = "link-id" },
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
        )
        .build()
    val answer =
      QuestionnaireResponse.Item.Answer.Builder()
        .apply {
          value =
            QuestionnaireResponse.Item.Answer.Value.String(
              value = FhirString(value = "some answer")
            )
        }
        .build()

    val result = RegexValidator.validate(questionnaireItem, answer) { null }

    assertTrue(result.isValid)
  }

  @Test
  fun shouldReturnValidResultIfAnswerMatchesRegex() = runTest {
    val questionnaireItem =
      Questionnaire.Item.Builder(
          linkId = FhirString.Builder().apply { value = "link-id" },
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
        )
        .apply {
          extension =
            mutableListOf(
              Extension.Builder(url = REGEX_EXTENSION_URL).apply {
                value =
                  Extension.Value.String(
                    value = FhirString.Builder().apply { value = "^[0-9]+$" }.build()
                  )
              }
            )
        }
        .build()
    val answer =
      QuestionnaireResponse.Item.Answer.Builder()
        .apply {
          value =
            QuestionnaireResponse.Item.Answer.Value.String(value = FhirString(value = "12345"))
        }
        .build()

    val result = RegexValidator.validate(questionnaireItem, answer) { null }

    assertTrue(result.isValid)
  }

  @Test
  fun shouldReturnInvalidResultIfAnswerDoesNotMatchRegex() = runTest {
    val questionnaireItem =
      Questionnaire.Item.Builder(
          linkId = FhirString.Builder().apply { value = "link-id" },
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
        )
        .apply {
          extension =
            mutableListOf(
              Extension.Builder(url = REGEX_EXTENSION_URL).apply {
                value =
                  Extension.Value.String(
                    value = FhirString.Builder().apply { value = "^[0-9]+$" }.build()
                  )
              }
            )
        }
        .build()
    val answer =
      QuestionnaireResponse.Item.Answer.Builder()
        .apply {
          value =
            QuestionnaireResponse.Item.Answer.Value.String(value = FhirString(value = "123a45"))
        }
        .build()

    val result = RegexValidator.validate(questionnaireItem, answer) { null }

    assertFalse(result.isValid)
    assertEquals("The answer is not in the expected format", result.errorMessage)
  }

  @Test
  fun shouldGiveEntryFormatInErrorMessageIfAnswerDoesNotMatchRegex() = runTest {
    val questionnaireItem =
      Questionnaire.Item.Builder(
          linkId = FhirString.Builder().apply { value = "link-id" },
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
        )
        .apply {
          extension =
            mutableListOf(
              Extension.Builder(url = REGEX_EXTENSION_URL).apply {
                value =
                  Extension.Value.String(
                    value = FhirString.Builder().apply { value = "^[0-9]{8}$" }.build()
                  )
              },
              Extension.Builder(url = EXTENSION_ENTRY_FORMAT_URL).apply {
                value =
                  Extension.Value.String(
                    value = FhirString.Builder().apply { value = "8 digits" }.build()
                  )
              },
            )
        }
        .build()
    val answer =
      QuestionnaireResponse.Item.Answer.Builder()
        .apply {
          value = QuestionnaireResponse.Item.Answer.Value.String(value = FhirString(value = "1234"))
        }
        .build()

    val result = RegexValidator.validate(questionnaireItem, answer) { null }

    assertFalse(result.isValid)
    assertEquals("The answer is not in the expected format: 8 digits", result.errorMessage)
  }

  @Test
  fun shouldReturnValidResultIfIntegerAnswerMatchesRegex() = runTest {
    val questionnaireItem =
      Questionnaire.Item.Builder(
          linkId = FhirString.Builder().apply { value = "link-id" },
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Integer),
        )
        .apply {
          extension =
            mutableListOf(
              Extension.Builder(url = REGEX_EXTENSION_URL).apply {
                value =
                  Extension.Value.String(
                    value = FhirString.Builder().apply { value = "^[0-9]{4}$" }.build()
                  )
              }
            )
        }
        .build()
    val answer =
      QuestionnaireResponse.Item.Answer.Builder()
        .apply {
          value = QuestionnaireResponse.Item.Answer.Value.Integer(value = Integer(value = 1234))
        }
        .build()

    val result = RegexValidator.validate(questionnaireItem, answer) { null }

    assertTrue(result.isValid)
  }

  @Test
  fun shouldReturnInvalidResultIfIntegerAnswerDoesNotMatchRegex() = runTest {
    val questionnaireItem =
      Questionnaire.Item.Builder(
          linkId = FhirString.Builder().apply { value = "link-id" },
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Integer),
        )
        .apply {
          extension =
            mutableListOf(
              Extension.Builder(url = REGEX_EXTENSION_URL).apply {
                value =
                  Extension.Value.String(
                    value = FhirString.Builder().apply { value = "^[0-9]{2}$" }.build()
                  )
              }
            )
        }
        .build()
    val answer =
      QuestionnaireResponse.Item.Answer.Builder()
        .apply {
          value = QuestionnaireResponse.Item.Answer.Value.Integer(value = Integer(value = 1234))
        }
        .build()

    val result = RegexValidator.validate(questionnaireItem, answer) { null }

    assertFalse(result.isValid)
  }

  @Test
  fun shouldReturnValidResultIfDecimalAnswerMatchesRegex() = runTest {
    val questionnaireItem =
      Questionnaire.Item.Builder(
          linkId = FhirString.Builder().apply { value = "link-id" },
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
        )
        .apply {
          extension =
            mutableListOf(
              Extension.Builder(url = REGEX_EXTENSION_URL).apply {
                value =
                  Extension.Value.String(
                    value = FhirString.Builder().apply { value = "^[0-9]+\\.[0-9]$" }.build()
                  )
              }
            )
        }
        .build()
    val answer =
      QuestionnaireResponse.Item.Answer.Builder()
        .apply {
          value =
            QuestionnaireResponse.Item.Answer.Value.Decimal(
              value = Decimal(value = FhirDecimal.fromBigDecimal("12.5".toBigDecimal()))
            )
        }
        .build()

    val result = RegexValidator.validate(questionnaireItem, answer) { null }

    assertTrue(result.isValid)
  }

  @Test
  fun shouldReturnInvalidResultIfDecimalAnswerDoesNotMatchRegex() = runTest {
    val questionnaireItem =
      Questionnaire.Item.Builder(
          linkId = FhirString.Builder().apply { value = "link-id" },
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Decimal),
        )
        .apply {
          extension =
            mutableListOf(
              Extension.Builder(url = REGEX_EXTENSION_URL).apply {
                value =
                  Extension.Value.String(
                    value = FhirString.Builder().apply { value = "^[0-9]+$" }.build()
                  )
              }
            )
        }
        .build()
    val answer =
      QuestionnaireResponse.Item.Answer.Builder()
        .apply {
          value =
            QuestionnaireResponse.Item.Answer.Value.Decimal(
              value = Decimal(value = FhirDecimal.fromBigDecimal("12.5".toBigDecimal()))
            )
        }
        .build()

    val result = RegexValidator.validate(questionnaireItem, answer) { null }

    assertFalse(result.isValid)
  }

  @Test
  fun shouldReturnValidResultIfAnswerIsNotOfAPrimitiveType() = runTest {
    val questionnaireItem =
      Questionnaire.Item.Builder(
          linkId = FhirString.Builder().apply { value = "link-id" },
          type = Enumeration(value = Questionnaire.QuestionnaireItemType.Choice),
        )
        .apply {
          extension =
            mutableListOf(
              Extension.Builder(url = REGEX_EXTENSION_URL).apply {
                value =
                  Extension.Value.String(
                    value = FhirString.Builder().apply { value = "^[0-9]+$" }.build()
                  )
              }
            )
        }
        .build()
    val answer =
      QuestionnaireResponse.Item.Answer.Builder()
        .apply {
          value =
            QuestionnaireResponse.Item.Answer.Value.Coding(
              value = Coding(code = Code(value = "a-long-code"))
            )
        }
        .build()

    val result = RegexValidator.validate(questionnaireItem, answer) { null }

    assertTrue(result.isValid)
  }
}
