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
package dev.ohs.fhir.datacapture.extraction

import dev.ohs.fhir.model.r4.Patient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val GIVEN_ACROSS_REPETITIONS =
  "item.where(linkId = 'names').item.where(linkId = 'given').answer.value"

/** How `definitionExtractValue` FHIRPath expressions are evaluated. */
class DefinitionExtractionExpressionTest {
  @Test
  fun evaluatesItemExpressionsAgainstItemWithResourceBoundToResponse() {
    val patient =
      extractPatient(
        extensions =
          """
          ${definitionExtractValue(
          core("Patient.name.family"),
          "item.where(linkId = 'family').answer.value.where(%resource.status = 'completed')",
        )},
          ${definitionExtractValue(core("Patient.identifier.value"), "%resource.id")}
          """,
        responseId = "qr-1",
      )

    // Relative paths resolve against the item, while `%resource` is the QuestionnaireResponse.
    assertEquals(listOf("Doe"), patient.name.families)
    assertEquals(listOf("qr-1"), patient.identifier.map { it.value?.value })
  }

  @Test
  fun evaluatesRootExpressionsAgainstStandardResponseShape() {
    val patient =
      extract(
          questionnaireJson(
            items = repeatingGivenGroup(),
            extensions =
              "${definitionExtract(CORE_PATIENT)}, ${definitionExtractValue(core("Patient.name.given"), GIVEN_ACROSS_REPETITIONS)}",
          ),
          responseJson(givenRepetitions()),
        )
        .singleResource<Patient>()

    // Each repetition of the repeating group is its own response item.
    assertEquals(listOf("Ann", "Bea"), patient.name.single().given.map { it.value })
  }

  @Test
  fun evaluatesGroupExpressionsAgainstStandardResponseShape() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items = repeatingGivenGroup(),
              extensions =
                definitionExtractValue(core("Patient.name.given"), GIVEN_ACROSS_REPETITIONS),
            )
          ),
          responseJson(responseGroup("patient", givenRepetitions())),
        )
        .singleResource<Patient>()

    assertEquals(listOf("Ann", "Bea"), patient.name.single().given.map { it.value })
  }

  @Test
  fun evaluatesContextAndQuestionnaireVariables() {
    val patient =
      extractPatient(
        extensions =
          """
          ${definitionExtractValue(
          core("Patient.name.given"),
          "%context.item.where(linkId = 'family').answer.value.first() + '-given'",
        )},
          ${definitionExtractValue(core("Patient.identifier.system"), "%questionnaire.url")}
          """
      )

    assertEquals(listOf("Doe-given"), patient.name.single().given.map { it.value })
    assertEquals(listOf(QUESTIONNAIRE_URL), patient.identifier.map { it.system?.value })
  }

  @Test
  fun skipsDefinitionExtractValueWhoseExpressionIsEmpty() {
    val patient =
      extractPatient(
        extensions =
          definitionExtractValue(
            core("Patient.gender"),
            "item.where(linkId = 'missing').answer.value",
          )
      )

    assertNull(patient.gender)
  }

  @Test
  fun skipsDefinitionExtractValueWithNonFhirPathExpression() {
    val patient =
      extractPatient(
        extensions =
          definitionExtractValue(core("Patient.gender"), "'female'", language = "text/cql")
      )

    assertNull(patient.gender)
  }

  /** A repeating `names` group, without definitions, holding a `given` question. */
  private fun repeatingGivenGroup(): String =
    group("names", repeats = true, items = question("given"))

  /** Two repetitions of the `names` group, answering `given` with "Ann" and "Bea". */
  private fun givenRepetitions(): String =
    listOf("Ann", "Bea").joinToString { responseGroup("names", answered("given", string(it))) }

  /**
   * Extracts a Patient from a `patient` group with [extensions] whose `family` item (without a
   * definition) is answered "Doe".
   */
  private fun extractPatient(extensions: String, responseId: String? = null): Patient =
    extract(
        questionnaireJson(patientGroup(items = question("family"), extensions = extensions)),
        responseJson(responseGroup("patient", answered("family", string("Doe"))), id = responseId),
      )
      .singleResource<Patient>()
}
