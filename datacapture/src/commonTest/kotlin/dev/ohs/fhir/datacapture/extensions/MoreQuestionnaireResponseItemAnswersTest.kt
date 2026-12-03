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
package dev.ohs.fhir.datacapture.extensions

import com.ionspin.kotlin.bignum.decimal.toBigDecimal
import dev.ohs.fhir.model.r4.Code
import dev.ohs.fhir.model.r4.Coding
import dev.ohs.fhir.model.r4.Date
import dev.ohs.fhir.model.r4.DateTime
import dev.ohs.fhir.model.r4.Decimal
import dev.ohs.fhir.model.r4.FhirDate
import dev.ohs.fhir.model.r4.FhirDateTime
import dev.ohs.fhir.model.r4.FhirDecimal
import dev.ohs.fhir.model.r4.Quantity
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import dev.ohs.fhir.model.r4.Time
import dev.ohs.fhir.model.r4.Uri
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.UtcOffset

class MoreQuestionnaireResponseItemAnswersTest {

  private fun answer(value: QuestionnaireResponse.Item.Answer.Value?) =
    QuestionnaireResponse.Item.Answer.Builder().apply { this.value = value }.build()

  @Test
  fun primitiveValueAsString_string_shouldReturnValue() {
    val value = QuestionnaireResponse.Item.Answer.Value.String(value = FhirR4String(value = "abc"))
    assertEquals("abc", answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_boolean_shouldReturnTrueOrFalse() {
    val value =
      QuestionnaireResponse.Item.Answer.Value.Boolean(value = FhirR4Boolean(value = false))
    assertEquals("false", answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_integer_shouldReturnDigits() {
    val value = QuestionnaireResponse.Item.Answer.Value.Integer(value = FhirR4Integer(value = -12))
    assertEquals("-12", answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_decimal_shouldReturnValueAsWritten() {
    val value =
      QuestionnaireResponse.Item.Answer.Value.Decimal(
        value = Decimal(value = FhirDecimal.fromString("12.50"))
      )
    assertEquals("12.50", answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_decimalFromBigDecimal_shouldReturnValueWithoutExponent() {
    val value =
      QuestionnaireResponse.Item.Answer.Value.Decimal(
        value = Decimal(value = FhirDecimal.fromBigDecimal("0.00001234".toBigDecimal()))
      )
    assertEquals("0.00001234", answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_date_shouldReturnIsoDate() {
    val value =
      QuestionnaireResponse.Item.Answer.Value.Date(
        value = Date(value = FhirDate.Date(LocalDate(2021, 6, 1)))
      )
    assertEquals("2021-06-01", answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_dateTime_shouldReturnIsoDateTimeWithOffset() {
    val value =
      QuestionnaireResponse.Item.Answer.Value.DateTime(
        value =
          DateTime(
            value = FhirDateTime.DateTime(LocalDateTime(2021, 6, 1, 18, 0, 0), UtcOffset(hours = 3))
          )
      )
    assertEquals("2021-06-01T18:00:00+03:00", answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_time_shouldReturnTimeWithSeconds() {
    val value = QuestionnaireResponse.Item.Answer.Value.Time(value = Time(value = LocalTime(18, 0)))
    assertEquals("18:00:00", answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_uri_shouldReturnValue() {
    val value =
      QuestionnaireResponse.Item.Answer.Value.Uri(value = Uri(value = "https://www.hl7.org/"))
    assertEquals("https://www.hl7.org/", answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_coding_shouldReturnNull() {
    val value =
      QuestionnaireResponse.Item.Answer.Value.Coding(value = Coding(code = Code(value = "a")))
    assertNull(answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_quantity_shouldReturnNull() {
    val value =
      QuestionnaireResponse.Item.Answer.Value.Quantity(
        value = Quantity(value = Decimal(value = FhirDecimal.fromBigDecimal("1.5".toBigDecimal())))
      )
    assertNull(answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_stringWithoutValue_shouldReturnNull() {
    val value = QuestionnaireResponse.Item.Answer.Value.String(value = FhirR4String())
    assertNull(answer(value).primitiveValueAsString)
  }

  @Test
  fun primitiveValueAsString_noValue_shouldReturnNull() {
    assertNull(answer(null).primitiveValueAsString)
  }
}
