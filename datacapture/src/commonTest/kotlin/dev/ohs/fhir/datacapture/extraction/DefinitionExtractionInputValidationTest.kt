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
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Invalid Questionnaires and QuestionnaireResponses, which fail the whole extraction. */
class DefinitionExtractionInputValidationTest {
  @Test
  fun failsWhenSingularElementReceivesMultipleAnswers() {
    // SDC: multiple answers mapped into a single-value element are an error.
    val exception =
      assertFailsWith<DataExtractionException> {
        extract(
          questionnaireJson(
            patientGroup(
              items =
                """
                ${familyQuestion()},
                ${question("gender", "choice", core("Patient.gender"))},
                ${question("birthDate", "date", core("Patient.birthDate"))}
                """
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              answered("family", string("Doe")),
              answered(
                "gender",
                "\"valueCoding\": { \"system\": \"http://hl7.org/fhir/administrative-gender\", \"code\": \"female\" }",
              ),
              answered(
                "birthDate",
                "\"valueDate\": \"1980-01-02\"",
                "\"valueDate\": \"1990-05-05\"",
              ),
            )
          ),
        )
      }
    assertTrue(exception.message.orEmpty().contains("birthDate"), exception.message)
  }

  @Test
  fun failsWhenGroupMappedToSingularElementRepeats() {
    val exception =
      assertFailsWith<DataExtractionException> {
        extract(
          questionnaireJson(
            patientGroup(
              items =
                group(
                  "marital",
                  definition = core("Patient.maritalStatus"),
                  repeats = true,
                  items = question("marital-text", definition = core("Patient.maritalStatus.text")),
                )
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              responseGroup("marital", answered("marital-text", string("Married"))),
              responseGroup("marital", answered("marital-text", string("Single"))),
            )
          ),
        )
      }
    assertTrue(exception.message.orEmpty().contains("maritalStatus"), exception.message)
  }

  @Test
  fun failsWhenQuestionDefinitionNamesTheResource() {
    assertFailsWith<DataExtractionException> {
      extract(
        questionnaireJson(
          patientGroup(items = question("family", definition = "$CORE_PATIENT#Patient"))
        ),
        responseJson(responseGroup("patient", answered("family", string("Doe")))),
      )
    }
  }

  @Test
  fun failsWhenItemDefinitionHasNoElementPath() {
    val exception =
      assertFailsWith<DataExtractionException> {
        extract(
          questionnaireJson(patientGroup(items = question("family", definition = CORE_PATIENT))),
          responseJson(responseGroup("patient", answered("family", string("Doe")))),
        )
      }
    assertTrue(exception.message.orEmpty().contains("'#'"), exception.message)
  }

  @Test
  fun failsWhenItemHasTwoDefinitionExtractsForTheSameCanonical() {
    // SDC: a definitionExtract definition SHALL be unique in the scope it is introduced in.
    assertFailsWith<DataExtractionException> {
      extract(
        questionnaireJson(patientGroup(extensions = definitionExtract(CORE_PATIENT))),
        responseJson(responseGroup("patient", answered("family", string("Doe")))),
      )
    }
  }

  @Test
  fun ignoresItemDefinitionForAnotherCanonical() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                "${familyQuestion()}, ${question("bp", definition = "https://ohs.dev/fhir/DataElement/bp")}"
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              answered("family", string("Doe")),
              answered("bp", string("120/80")),
            )
          ),
        )
        .singleResource<Patient>()

    // `item.definition` may link to any definition; only those for the scope's canonical are read.
    assertEquals(listOf("Doe"), patient.name.families)
  }

  @Test
  fun ignoresDefinitionExtractValueForAnotherCanonical() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              extensions =
                definitionExtractValue("https://ohs.dev/fhir/StructureDefinition/Other", "'x'")
            )
          ),
          responseJson(responseGroup("patient", answered("family", string("Doe")))),
        )
        .singleResource<Patient>()

    assertEquals(listOf("Doe"), patient.name.families)
  }

  @Test
  fun acceptsVersionedResponseCanonicalForQuestionnaireOfThatVersion() {
    assertEquals(1, extractFamilyName(questionnaireVersion = "1.0", "$QUESTIONNAIRE_URL|1.0").size)
  }

  @Test
  fun failsForResponseToDifferentQuestionnaireVersion() {
    assertFailsWith<DataExtractionException> {
      extractFamilyName(questionnaireVersion = "2.0", "$QUESTIONNAIRE_URL|1.0")
    }
  }

  @Test
  fun failsForResponseToDifferentQuestionnaireUrl() {
    assertFailsWith<DataExtractionException> {
      extractFamilyName(questionnaireVersion = null, "https://ohs.dev/fhir/Questionnaire/other")
    }
  }

  private fun extractFamilyName(
    questionnaireVersion: String?,
    responseQuestionnaire: String,
  ): List<Patient> =
    extract(
        questionnaireJson(patientGroup(), version = questionnaireVersion),
        responseJson(
          responseGroup("patient", answered("family", string("Doe"))),
          questionnaire = responseQuestionnaire,
        ),
      )
      .resources()

  @Test
  fun acceptsResponseReferencingQuestionnaireWithoutUrlById() {
    listOf("Questionnaire/intake", "https://ohs.dev/fhir/Questionnaire/intake").forEach {
      assertEquals(1, extractFamilyNameById(url = null, responseQuestionnaire = it).size, it)
    }
  }

  @Test
  fun failsForResponseReferencingAnotherQuestionnaireId() {
    listOf(null, QUESTIONNAIRE_URL).forEach { url ->
      assertFailsWith<DataExtractionException> { extractFamilyNameById(url, "Questionnaire/other") }
    }
    assertFailsWith<DataExtractionException> {
      extractFamilyNameById(url = null, "https://ohs.dev/fhir/forms/other")
    }
  }

  private fun extractFamilyNameById(url: String?, responseQuestionnaire: String): List<Patient> =
    extract(
        questionnaireJson(patientGroup(), url = url, id = "intake"),
        responseJson(
          responseGroup("patient", answered("family", string("Doe"))),
          questionnaire = responseQuestionnaire,
        ),
      )
      .resources()
}
