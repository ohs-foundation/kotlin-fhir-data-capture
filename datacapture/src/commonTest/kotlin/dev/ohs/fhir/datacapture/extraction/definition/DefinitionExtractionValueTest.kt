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

import dev.ohs.fhir.model.r4.Observation
import dev.ohs.fhir.model.r4.Patient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How answers and `definitionExtractValue` values are written into the extracted resource. */
class DefinitionExtractionValueTest {
  @Test
  fun writesFixedValuesOfEveryTypeAtTheQuestionnaireRoot() {
    // A root-level definitionExtract creates its resource even when nothing was answered.
    val observation =
      extract(
          questionnaireJson(
            items = question("unused"),
            extensions =
              listOf(
                  definitionExtract(CORE_OBSERVATION),
                  fixed("Observation.id", "\"valueId\": \"obs-1\""),
                  fixed("Observation.status", "\"valueCode\": \"final\""),
                  fixed("Observation.code", "\"valueCodeableConcept\": { \"text\": \"Height\" }"),
                  fixed("Observation.issued", "\"valueInstant\": \"2026-01-02T03:04:05Z\""),
                  fixed(
                    "Observation.meta",
                    "\"valueMeta\": { \"tag\": [ { \"code\": \"extracted\" } ] }",
                  ),
                  fixed(
                    "Observation.value[x]",
                    "\"valueRange\": { \"low\": { \"value\": 1 }, \"high\": { \"value\": 2 } }",
                  ),
                )
                .joinToString(),
          ),
          responseJson(items = ""),
        )
        .singleResource<Observation>()

    assertEquals("obs-1", observation.id)
    assertEquals("2026-01-02T03:04:05Z", observation.issued?.value.toString())
    assertEquals(listOf("extracted"), observation.meta?.tag?.map { it.code?.value })
    val range = observation.`value`?.asRange()?.value
    assertEquals(
      listOf("1", "2"),
      listOf(range?.low, range?.high).map { it?.value?.value?.toString() },
    )
  }

  @Test
  fun mergesItemAnswersIntoFixedComplexValues() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              extensions =
                fixed(
                  "Patient.maritalStatus",
                  "\"valueCodeableConcept\": { \"coding\": [ { \"code\": \"M\" } ] }",
                ),
              items =
                """
                ${question("marital-text", definition = core("Patient.maritalStatus.text"))},
                ${question(
              "mrn",
              definition = core("Patient.identifier.value"),
              // SDC: a value on the item itself goes into the item's own Identifier.
              extensions = fixed("Patient.identifier.system", "\"valueUri\": \"https://ohs.dev/mrn\""),
            )}
                """,
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              answered("marital-text", string("Married")),
              answered("mrn", string("12345")),
            )
          ),
        )
        .singleResource<Patient>()

    assertEquals("Married", patient.maritalStatus?.text?.value)
    assertEquals(listOf("M"), patient.maritalStatus?.coding?.map { it.code?.value })
    val identifier = patient.identifier.single()
    assertEquals("https://ohs.dev/mrn", identifier.system?.value)
    assertEquals("12345", identifier.value?.value)
  }

  @Test
  fun mergesFixedValueForGroupElementIntoEachRepetition() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                group(
                  "mrn",
                  definition = core("Patient.identifier"),
                  repeats = true,
                  extensions =
                    fixed(
                      "Patient.identifier",
                      "\"valueIdentifier\": { \"system\": \"https://ohs.dev/mrn\" }",
                    ),
                  items = question("value", definition = core("Patient.identifier.value")),
                )
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              responseGroup("mrn", answered("value", string("123"))),
              responseGroup("mrn", answered("value", string("456"))),
            )
          ),
        )
        .singleResource<Patient>()

    // SDC: a `definitionExtractValue` on an item with a definition applies to that item's element.
    assertEquals(
      listOf("https://ohs.dev/mrn" to "123", "https://ohs.dev/mrn" to "456"),
      patient.identifier.map { it.system?.value to it.value?.value },
    )
  }

  @Test
  fun promotesCodingAnswerToCodeableConceptForChoiceWithoutCodingVariant() {
    val observation =
      extract(
          questionnaireJson(
            observationGroup(
              "smoking",
              question("smoking-status", "choice", core("Observation.value[x]")),
            )
          ),
          responseJson(
            responseGroup(
              "smoking",
              answered(
                "smoking-status",
                """
                "valueCoding": {
                  "system": "http://snomed.info/sct",
                  "code": "266919005",
                  "display": "Never smoked tobacco"
                }
                """,
              ),
            )
          ),
        )
        .singleResource<Observation>()

    // R4 Observation.value[x] has no Coding variant.
    val coding = observation.`value`?.asCodeableConcept()?.value?.coding?.single()
    assertEquals(
      listOf("http://snomed.info/sct", "266919005", "Never smoked tobacco"),
      listOf(coding?.system?.value, coding?.code?.value, coding?.display?.value),
    )
  }

  @Test
  fun resolvesChoiceTypesFromAnswerExplicitPathAndTypeSlice() {
    val observations =
      extract(
          questionnaireJson(
            """
            ${observationGroup("inferred", question("inferred-value", definition = core("Observation.value[x]")))},
            ${observationGroup("explicit", question("explicit-value", "quantity", core("Observation.valueQuantity")))},
            ${observationGroup("slice", question("slice-value", "quantity", core("Observation.value[x]:valueQuantity")))}
            """
          ),
          responseJson(
            """
            ${responseGroup("inferred", answered("inferred-value", string("high")))},
            ${responseGroup("explicit", answered("explicit-value", "\"valueQuantity\": { \"value\": 72, \"unit\": \"kg\" }"))},
            ${responseGroup("slice", answered("slice-value", "\"valueQuantity\": { \"value\": 180, \"unit\": \"cm\" }"))}
            """
          ),
        )
        .resources<Observation>()

    assertEquals("high", observations[0].`value`?.asString()?.value?.value)
    assertEquals(
      listOf("72" to "kg", "180" to "cm"),
      observations.drop(1).map {
        val quantity = it.`value`?.asQuantity()?.value
        quantity?.value?.value?.toString() to quantity?.unit?.value
      },
    )
  }

  @Test
  fun writesDateToDateTimeVariantOfChoiceWithoutDateVariant() {
    val observations =
      extract(
          questionnaireJson(
            """
            ${observationGroup("answer", question("answer-date", "date", core("Observation.effective[x]")))},
            ${observationGroup(
            "expression",
            question("expression-date", "boolean"),
            extensions = definitionExtractValue(core("Observation.effective[x]"), "@2024-06-02"),
          )}
            """
          ),
          responseJson(
            """
            ${responseGroup("answer", answered("answer-date", "\"valueDate\": \"2024-05-01\""))},
            ${responseGroup("expression", answered("expression-date", "\"valueBoolean\": true"))}
            """
          ),
        )
        .resources<Observation>()

    // R4 Observation.effective[x] has dateTime but no date variant.
    assertEquals(
      listOf("2024-05-01", "2024-06-02"),
      observations.map { it.effective?.asDateTime()?.value?.value?.toString() },
    )
  }

  @Test
  fun writesFreeTextAnswerAsCodeableConceptText() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(items = question("marital", "open-choice", core("Patient.maritalStatus")))
          ),
          responseJson(responseGroup("patient", answered("marital", string("Partnered")))),
        )
        .singleResource<Patient>()

    // An open-choice answer may be free text, which goes into the CodeableConcept's text.
    assertEquals("Partnered", patient.maritalStatus?.text?.value)
    assertTrue(patient.maritalStatus?.coding.orEmpty().isEmpty())
  }

  @Test
  fun convertsCodingToCodeAndStringToReference() {
    val observation =
      extract(
          questionnaireJson(
            group(
              "observation",
              extensions =
                """
                ${definitionExtract(CORE_OBSERVATION)},
                ${definitionExtractValue(core("Observation.code.text"), "'Status'")}
                """,
              items =
                """
                ${question("status", "choice", core("Observation.status"))},
                ${question("subject", definition = core("Observation.subject"))}
                """,
            )
          ),
          responseJson(
            responseGroup(
              "observation",
              answered(
                "status",
                "\"valueCoding\": { \"system\": \"http://hl7.org/fhir/observation-status\", \"code\": \"final\" }",
              ),
              answered("subject", string("Patient/p1")),
            )
          ),
        )
        .singleResource<Observation>()

    assertEquals("final", observation.status.value?.code)
    assertEquals("Patient/p1", observation.subject?.reference?.value)
  }

  @Test
  fun writesIntegerAnswerIntoStringElement() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(items = question("nid", "integer", core("Patient.identifier.value")))
          ),
          responseJson(responseGroup("patient", answered("nid", "\"valueInteger\": 12345"))),
        )
        .singleResource<Patient>()

    assertEquals(listOf("12345"), patient.identifier.map { it.value?.value })
  }

  @Test
  fun mergesAnswerForComplexElementIntoElementOfItsGroup() {
    val observation =
      extract(
          questionnaireJson(
            observationGroup(
              "weight",
              group(
                "quantity",
                definition = core("Observation.valueQuantity"),
                items =
                  """
                  ${question("code", definition = core("Observation.valueQuantity.code"))},
                  ${question("value", "quantity", core("Observation.valueQuantity"))}
                  """,
              ),
            )
          ),
          responseJson(
            responseGroup(
              "weight",
              responseGroup(
                "quantity",
                answered("code", string("kg")),
                answered("value", "\"valueQuantity\": { \"value\": 72, \"unit\": \"kilogram\" }"),
              ),
            )
          ),
        )
        .singleResource<Observation>()

    val quantity = observation.`value`?.asQuantity()?.value
    assertEquals(
      listOf("72", "kilogram", "kg"),
      listOf(quantity?.value?.value?.toString(), quantity?.unit?.value, quantity?.code?.value),
    )
  }

  @Test
  fun writesSlicedElementToTheBaseElement() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(items = question("mrn", definition = core("Patient.identifier:mrn.value")))
          ),
          responseJson(responseGroup("patient", answered("mrn", string("12345")))),
        )
        .singleResource<Patient>()

    assertEquals(listOf("12345"), patient.identifier.map { it.value?.value })
  }

  @Test
  fun matchesVersionedAndUnversionedCanonicalsInDefinitionExtractAndItemDefinition() {
    val patient =
      extract(
          questionnaireJson(
            group(
              "patient",
              extensions = definitionExtract("$CORE_PATIENT|4.0.1"),
              items =
                """
                ${question("family", definition = "$CORE_PATIENT|4.0.1#Patient.name.family")},
                ${question("birthDate", "date", core("Patient.birthDate"))}
                """,
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              answered("family", string("Doe")),
              answered("birthDate", "\"valueDate\": \"1980-01-02\""),
            )
          ),
        )
        .singleResource<Patient>()

    assertEquals(listOf("Doe"), patient.name.families)
    assertEquals("1980-01-02", patient.birthDate?.value.toString())
    // The core Patient StructureDefinition is not a profile, so no meta.profile is added.
    assertNull(patient.meta)
  }

  @Test
  fun infersCustomProfileResourceTypeFromDefinitionExtractValueHint() {
    val patient =
      extract(
          questionnaireJson(
            group(
              "patient",
              extensions =
                """
                ${definitionExtract(MY_PATIENT_PROFILE)},
                ${fixedDefinitionExtractValue("$MY_PATIENT_PROFILE#Patient.active", "\"valueBoolean\": true")}
                """,
              items = question("note"),
            )
          ),
          responseJson(responseGroup("patient", answered("note", string("x")))),
        )
        .singleResource<Patient>()

    assertEquals(true, patient.active?.value)
    assertEquals(listOf(MY_PATIENT_PROFILE), patient.meta?.profile?.map { it.value })
  }

  @Test
  fun resolvesCustomProfileResourceTypeWithResolverWhenNoHintExists() {
    val patient =
      extract(
          questionnaireJson(
            group("patient", question("note"), extensions = definitionExtract(MY_PATIENT_PROFILE))
          ),
          responseJson(responseGroup("patient", answered("note", string("x")))),
          resolveProfileResourceType = { "Patient".takeIf { _ -> it == MY_PATIENT_PROFILE } },
        )
        .singleResource<Patient>()

    assertEquals(listOf(MY_PATIENT_PROFILE), patient.meta?.profile?.map { it.value })
  }

  /** A fixed `definitionExtractValue` for the core element [elementId]. */
  private fun fixed(elementId: String, valueJson: String): String =
    fixedDefinitionExtractValue(core(elementId), valueJson)

  @Test
  fun skipsOnlyTheItemOrDefinitionExtractValueThatCannotBeWritten() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                """
                ${familyQuestion()},
                ${question("typo", definition = core("Patient.brithDate"))},
                ${question("other-type", definition = "$CORE_PATIENT#Person.name.given")},
                ${question("wrong-value", definition = core("Patient.maritalStatus.coding"))},
                ${question("slice", definition = core("Patient.extension:birthPlace.value[x]"))},
                ${question("bad-born", "quantity", core("Patient.birthDate"))},
                ${question("born", "date", core("Patient.birthDate"))}
                """,
              extensions =
                """
                ${definitionExtractValue(core("Patient.noSuchElement"), "'x'")},
                ${definitionExtractValue(core("Patient.name.given"), "item.where(")},
                ${fixed("Patient.active", "\"valueBoolean\": true")}
                """,
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              answered("family", string("Doe")),
              answered("typo", string("1980-01-02")),
              answered("other-type", string("Jane")),
              answered("wrong-value", string("M")),
              answered("slice", string("Nairobi")),
              answered("bad-born", "\"valueQuantity\": { \"value\": 1980 }"),
              answered("born", "\"valueDate\": \"1980-01-02\""),
            )
          ),
        )
        .singleResource<Patient>()

    // SDC: log the error and continue; the rest of the resource is still extracted.
    assertEquals(listOf("Doe" to emptyList()), patient.name.map { it.family?.value to it.given })
    assertEquals(true, patient.active?.value)
    // An answer that could not be written does not count as an answer for its element.
    assertEquals("1980-01-02", patient.birthDate?.value.toString())
  }
}
