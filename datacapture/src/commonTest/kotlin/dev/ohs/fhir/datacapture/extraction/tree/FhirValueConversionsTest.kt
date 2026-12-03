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
package dev.ohs.fhir.datacapture.extraction.tree

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import dev.ohs.fhir.fhirpath.types.FhirPathDate
import dev.ohs.fhir.model.r4.Code
import dev.ohs.fhir.model.r4.CodeableConcept
import dev.ohs.fhir.model.r4.Coding
import dev.ohs.fhir.model.r4.Decimal
import dev.ohs.fhir.model.r4.FhirDecimal
import dev.ohs.fhir.model.r4.Identifier
import dev.ohs.fhir.model.r4.Period
import dev.ohs.fhir.model.r4.Quantity
import dev.ohs.fhir.model.r4.Reference
import dev.ohs.fhir.model.r4.String as FhirString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class FhirValueConversionsTest {
  private val coding = Coding(code = Code(value = "M"))

  @Test
  fun choiceCandidatesIncludeWiderTypes() {
    assertEquals(listOf("Coding", "CodeableConcept"), choiceTypeCandidates(coding))
    assertEquals(
      listOf("Date", "DateTime"),
      choiceTypeCandidates(FhirPathDate.fromString("2024-05-01")),
    )
    assertEquals(listOf("Boolean"), choiceTypeCandidates(true))
  }

  @Test
  fun wrapsCodingForCodeableConcept() {
    val encoded = encodeForField(coding, CodeableConcept.serializer().descriptor).jsonObject
    assertEquals(
      "M",
      encoded.getValue("coding").toString().let {
        Regex("\"code\":\"(\\w+)\"").find(it)?.groupValues?.get(1)
      },
    )
  }

  @Test
  fun writesStringAsReference() {
    val reference = Reference.serializer().descriptor
    assertEquals(
      "Patient/p1",
      encodeForField(FhirString(value = "Patient/p1"), reference)
        .jsonObject
        .getValue("reference")
        .jsonPrimitive
        .content,
    )
    assertEquals(
      "Patient/p2",
      encodeForField("Patient/p2", reference).jsonObject.getValue("reference").jsonPrimitive.content,
    )
  }

  @Test
  fun keepsCodeAndReferenceForPrimitive() {
    assertEquals(
      JsonPrimitive("M"),
      encodeForField(coding, field(Identifier.serializer().descriptor, "system")),
    )
    assertEquals(
      JsonPrimitive("Patient/p1"),
      encodeForField(
        Reference(reference = FhirString(value = "Patient/p1")),
        field(Identifier.serializer().descriptor, "system"),
      ),
    )
  }

  @Test
  fun keepsQuantityValueForDecimal() {
    val quantity =
      Quantity(value = Decimal(value = FhirDecimal.fromBigDecimal(BigDecimal.fromInt(72))))
    assertEquals(
      "72",
      encodeForField(quantity, field(Quantity.serializer().descriptor, "value"))
        .jsonPrimitive
        .content,
    )
  }

  @Test
  fun throwsForComplexValueInPrimitive() {
    assertFailsWith<IllegalArgumentException> {
      encodeForField(Period(), field(Identifier.serializer().descriptor, "system"))
    }
  }

  private fun field(parent: SerialDescriptor, name: String): SerialDescriptor =
    parent.getElementDescriptor(parent.getElementIndex(name))
}
