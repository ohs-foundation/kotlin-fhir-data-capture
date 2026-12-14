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
package dev.ohs.fhir.datacapture.extraction.definition

import dev.ohs.fhir.model.r4.Bundle
import dev.ohs.fhir.model.r4.Observation
import dev.ohs.fhir.model.r4.Patient
import dev.ohs.fhir.model.r4.RelatedPerson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin_fhir_data_capture.datacapture.generated.resources.Res
import kotlinx.coroutines.test.runTest

/**
 * The definition-based extraction examples of the SDC IG (STU4), extracted from our own responses.
 *
 * The Questionnaires are copied from https://hl7.org/fhir/uv/sdc/extraction.html (CC0), with two
 * fixes so that they extract valid R4, which the typed model requires:
 * - extract-complex-defn3 sets `telecom.use` to `phone` and `telecom.system` to `mobile`; the codes
 *   are swapped, as `phone` is a ContactPoint system and `mobile` a use.
 * - Demographics never sets the required `RelatedPerson.patient`; a `definitionExtractValue` on the
 *   `relative` group now sets it from the `patient.id` answer.
 *
 * The IG publishes no response or expected Bundle for them, so each expectation follows from the
 * spec's definition-based extraction rules.
 */
class DefinitionExtractionSpecExamplesTest {
  @Test
  fun extractsDemographicsExample() = runTest {
    val bundle = extractExample("sdc_example_demographics")

    assertEquals(
      listOf("Patient", "RelatedPerson", "RelatedPerson"),
      bundle.entry.map { it.resource?.let { resource -> resource::class.simpleName } },
    )
    // A resource with an id (here from the hidden id item) is a PUT, otherwise a POST.
    assertEquals(
      listOf("PUT Patient/p1", "PUT RelatedPerson/r1", "POST RelatedPerson"),
      bundle.entry.map { "${it.request?.method?.value?.code} ${it.request?.url?.value}" },
    )

    val patient = bundle.resources<Patient>().single()
    assertEquals("1980-03-04", patient.birthDate?.value?.toString())
    // One HumanName per repetition of the group mapped to Patient.name; repeating answers fill the
    // `given` list.
    assertEquals(
      listOf("Doe" to listOf("Jane", "Ann"), "Smith" to listOf("Jane")),
      patient.name.map { name -> name.family?.value to name.given.map { it.value } },
    )

    // One RelatedPerson per repetition of the repeating group carrying the definitionExtract.
    val relatives = bundle.resources<RelatedPerson>()
    assertEquals(
      listOf(listOf("MTH"), listOf("FTH")),
      relatives.map { relative ->
        relative.relationship.flatMap { concept -> concept.coding.map { it.code?.value } }
      },
    )
    assertEquals(
      listOf("Doe" to listOf("Mary"), "Doe" to listOf("John")),
      relatives.map { relative ->
        relative.name.single().let { it.family?.value to it.given.map { given -> given.value } }
      },
    )
    assertEquals(listOf("Patient/p1", "Patient/p1"), relatives.map { it.patient.reference?.value })
  }

  @Test
  fun extractsComplexDefinitionExtractExample() = runTest {
    val bundle = extractExample("sdc_example_extract_complex_defn3")

    // `complication` maps to Observation, but no definitionExtract covers it, so it adds nothing.
    assertEquals(
      listOf("Patient", "RelatedPerson", "RelatedPerson", "Observation", "Observation"),
      bundle.entry.map { it.resource?.let { resource -> resource::class.simpleName } },
    )
    // The root's allocated id is the Patient's fullUrl and every reference to it.
    val patientEntry = bundle.entriesOf<Patient>().single()
    val patientFullUrl = patientEntry.fullUrlValue
    assertUrnUuid(patientFullUrl)

    val patient = patientEntry.resource as Patient
    val name = patient.name.single()
    assertEquals("John Q Smith", name.text?.value)
    assertEquals(listOf("John", "Q"), name.given.map { it.value })
    assertEquals("Smith", name.family?.value)
    assertEquals("male", patient.gender?.value?.code)
    assertEquals("1970-01-01", patient.birthDate?.value?.toString())
    // Fixed values on the `ihi` item go into the Identifier holding its answer.
    val identifier = patient.identifier.single()
    assertEquals(
      listOf("National Identifier (IHI)", "http://example.org/nhio", "8003608166690503"),
      listOf(identifier.type?.text?.value, identifier.system?.value, identifier.value?.value),
    )
    assertEquals(
      listOf(Triple("phone", "mobile", "0400 000 000")),
      patient.telecom.map { Triple(it.system?.value?.code, it.use?.value?.code, it.`value`?.value) },
    )

    val relatives = bundle.resources<RelatedPerson>()
    assertEquals(
      listOf(patientFullUrl, patientFullUrl),
      relatives.map { it.patient.reference?.value },
    )
    assertEquals(listOf("Jane Smith", "Bob Smith"), relatives.map { it.name.single().text?.value })
    assertEquals(
      listOf(listOf("0411 111 111"), emptyList()),
      relatives.map { relative -> relative.telecom.map { it.`value`?.value } },
    )
    assertEquals(
      listOf(listOf("N"), emptyList()),
      relatives.map { relative ->
        relative.relationship.flatMap { concept -> concept.coding.map { it.code?.value } }
      },
    )

    val observations = bundle.resources<Observation>()
    assertEquals(
      listOf("8302-2" to ("1.8" to "m"), "29463-7" to ("80" to "kg")),
      observations.map { observation ->
        val quantity = observation.`value`?.asQuantity()?.value
        observation.code.coding.single().code?.value to
          (quantity?.value?.value?.toString() to quantity?.unit?.value)
      },
    )
    observations.forEach { observation ->
      assertEquals("final", observation.status.value?.code)
      assertEquals(patientFullUrl, observation.subject?.reference?.value)
      assertEquals(
        "2024-02-03T04:05:06Z",
        observation.effective?.asDateTime()?.value?.value?.toString(),
      )
      assertEquals("2024-02-03T04:05:06Z", observation.issued?.value?.toString())
      assertEquals(listOf("Practitioner/pr1"), observation.performer.map { it.reference?.value })
      assertEquals(
        listOf("QuestionnaireResponse/qr1"),
        observation.derivedFrom.map { it.reference?.value },
      )
    }
  }

  private suspend fun extractExample(name: String): Bundle =
    extract(
      Res.readBytes("files/${name}_questionnaire.json").decodeToString(),
      Res.readBytes("files/${name}_response.json").decodeToString(),
    )
}
