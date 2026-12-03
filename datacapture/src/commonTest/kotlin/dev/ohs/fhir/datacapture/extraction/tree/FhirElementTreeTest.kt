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
import dev.ohs.fhir.model.r4.Decimal
import dev.ohs.fhir.model.r4.FhirDecimal
import dev.ohs.fhir.model.r4.Identifier
import dev.ohs.fhir.model.r4.Observation
import dev.ohs.fhir.model.r4.Patient
import dev.ohs.fhir.model.r4.Quantity
import dev.ohs.fhir.model.r4.String as FhirString
import dev.ohs.fhir.model.r4.Uri
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

class FhirElementTreeTest {
  private val patient = FhirElementNode(Patient.serializer().descriptor)

  @Test
  fun childCreatesNewElementForListField() {
    patient.child(patient.field("name")).let { it.write(it.field("family"), listOf("Doe")) }
    patient.child(patient.field("name")).let { it.write(it.field("family"), listOf("Roe")) }

    assertEquals(
      listOf("Doe", "Roe"),
      decode<Patient>(patient, "Patient").name.map { it.family?.value },
    )
  }

  @Test
  fun childReusesSingleField() {
    patient.child(patient.field("maritalStatus")).let {
      it.write(it.field("text"), listOf("Married"))
    }
    patient.child(patient.field("maritalStatus")).let {
      it.write(it.field("coding"), listOf(dev.ohs.fhir.model.r4.Coding(code = Code(value = "M"))))
    }

    val maritalStatus = decode<Patient>(patient, "Patient").maritalStatus
    assertEquals("Married", maritalStatus?.text?.value)
    assertEquals(listOf("M"), maritalStatus?.coding?.map { it.code?.value })
  }

  @Test
  fun writeAppendsToListAndReplacesSingle() {
    val name = patient.child(patient.field("name"))
    name.write(name.field("given"), listOf("Ann"))
    name.write(name.field("given"), listOf("Bea", "Cy"))
    name.write(name.field("family"), listOf("Doe"))
    name.write(name.field("family"), listOf("Roe"))

    val decoded = decode<Patient>(patient, "Patient").name.single()
    assertEquals(listOf("Ann", "Bea", "Cy"), decoded.given.map { it.value })
    assertEquals("Roe", decoded.family?.value)
  }

  @Test
  fun fieldResolvesChoiceBySampleType() {
    val observation = FhirElementNode(Observation.serializer().descriptor)
    val quantity =
      Quantity(value = Decimal(value = FhirDecimal.fromBigDecimal(BigDecimal.fromInt(72))))

    assertEquals("valueQuantity", observation.field("value", quantity).name)
    assertEquals(
      "effectiveDateTime",
      observation.field("effective", FhirPathDate.fromString("2024-05-01")).name,
    )
    assertEquals("valueQuantity", observation.field("valueQuantity").name)
  }

  @Test
  fun mergeAddsComplexValueFields() {
    val identifier = patient.child(patient.field("identifier"))
    identifier.write(identifier.field("value"), listOf("123"))
    identifier.merge(Identifier(system = Uri(value = "https://ohs.dev/mrn")))

    val decoded = decode<Patient>(patient, "Patient").identifier.single()
    assertEquals("https://ohs.dev/mrn" to "123", decoded.system?.value to decoded.value?.value)
  }

  @Test
  fun valuesOfReturnsWrittenValues() {
    val meta = patient.child(patient.field("meta"))
    meta.write(meta.field("profile"), listOf("https://ohs.dev/p"))

    assertEquals(listOf(JsonPrimitive("https://ohs.dev/p")), meta.valuesOf(meta.field("profile")))
  }

  @Test
  fun fieldThrowsForUnknownName() {
    assertFailsWith<IllegalArgumentException> { patient.field("nickname") }
  }

  @Test
  fun fieldThrowsForChoiceWithoutVariantForValue() {
    val observation = FhirElementNode(Observation.serializer().descriptor)
    assertFailsWith<IllegalArgumentException> {
      observation.field("effective", FhirString(value = "x"))
    }
  }

  @Test
  fun childThrowsForPrimitiveField() {
    assertFailsWith<IllegalArgumentException> { patient.child(patient.field("gender")) }
  }

  @Test
  fun mergeThrowsForPrimitiveValue() {
    val identifier = patient.child(patient.field("identifier"))
    assertFailsWith<IllegalArgumentException> { identifier.merge("123") }
  }

  private inline fun <reified T> decode(node: FhirElementNode, resourceType: String): T =
    json.decodeFromJsonElement(
      dev.ohs.fhir.model.r4.Resource.serializer(),
      node.toJsonObject(resourceType),
    ) as T

  private companion object {
    val json = Json { explicitNulls = false }
  }
}
