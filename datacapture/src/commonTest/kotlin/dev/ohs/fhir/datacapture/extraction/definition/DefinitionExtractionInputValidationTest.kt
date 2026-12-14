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

import dev.ohs.fhir.datacapture.extraction.DataExtractionException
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
  fun failsWhenSingularElementReceivesAnswersFromSeveralItems() {
    val birthDate = "\"valueDate\": \"1980-01-02\""
    assertFailsWith<DataExtractionException> {
      extract(
        questionnaireJson(
          patientGroup(
            items =
              """
              ${question("born", "date", core("Patient.birthDate"))},
              ${question("born-again", "date", core("Patient.birthDate"))}
              """
          )
        ),
        responseJson(
          responseGroup("patient", answered("born", birthDate), answered("born-again", birthDate))
        ),
      )
    }
    // Also as different types of one choice element, whether or not a definition names its type.
    listOf("Observation.value[x]", "Observation.valueString").forEach { textDefinition ->
      assertFailsWith<DataExtractionException>(textDefinition) {
        extractTextAndQuantityValue(textDefinition)
      }
    }
  }

  private fun extractTextAndQuantityValue(textDefinition: String) =
    extract(
      questionnaireJson(
        observationGroup(
          "obs",
          """
            ${question("text", definition = core(textDefinition))},
            ${question("quantity", "quantity", core("Observation.valueQuantity"))}
            """,
        )
      ),
      responseJson(
        responseGroup(
          "obs",
          answered("text", string("high")),
          answered("quantity", "\"valueQuantity\": { \"value\": 72 }"),
        )
      ),
    )

  @Test
  fun failsWhenGroupMappedToSingularElementRepeats() {
    val maritalText = question("marital-text", definition = core("Patient.maritalStatus.text"))
    fun marital(definition: String, items: String = maritalText) =
      group("marital", definition = definition, repeats = true, items = items)
    val repetitions =
      listOf("Married", "Single")
        .map { responseGroup("marital", answered("marital-text", string(it))) }
        .joinToString()

    listOf(
        // The group's element, and the element of a group it is nested in.
        marital(core("Patient.maritalStatus")) to repetitions,
        group("outer", marital(core("Patient.name")), definition = core("Patient.name")) to
          responseGroup("outer", repetitions),
      )
      .forEach { (items, response) ->
        assertFailsWith<DataExtractionException> {
          extract(
            questionnaireJson(patientGroup(items = items)),
            responseJson(responseGroup("patient", response)),
          )
        }
      }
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
  fun failsWhenResourceThatCannotBeBuiltIsReferenced() {
    // "X" is not an administrative gender, which only shows when the Patient is decoded.
    val exception =
      assertFailsWith<DataExtractionException> {
        extract(
          questionnaireJson(
            extensions = extractAllocateId("patientId"),
            items =
              """
              ${group(
              "patient",
              question("gender", definition = core("Patient.gender")),
              extensions = definitionExtract(CORE_PATIENT, "fullUrl" to "%patientId"),
            )},
              ${observationGroup(
              "observation",
              question("note"),
              extensions = definitionExtractValue(core("Observation.subject.reference"), "%patientId"),
            )}
              """,
          ),
          responseJson(
            """
            ${responseGroup("patient", answered("gender", string("X")))},
            ${responseGroup("observation", answered("note", string("x")))}
            """
          ),
        )
      }
    assertTrue(exception.message.orEmpty().contains("urn:uuid:"), exception.message)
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
  fun acceptsResponseReferencingQuestionnaireWithUrlById() {
    assertEquals(1, extractFamilyNameById(QUESTIONNAIRE_URL, "Questionnaire/intake").size)
  }

  @Test
  fun failsForResponseReferencingAnotherQuestionnaireId() {
    listOf(null, QUESTIONNAIRE_URL).forEach { url ->
      assertFailsWith<DataExtractionException> { extractFamilyNameById(url, "Questionnaire/other") }
    }
    assertFailsWith<DataExtractionException> {
      extractFamilyNameById(url = null, "https://ohs.dev/fhir/forms/other")
    }
    // An absolute URL is compared with the Questionnaire's canonical URL only, even when it ends in
    // the Questionnaire's id.
    assertFailsWith<DataExtractionException> {
      extractFamilyNameById(QUESTIONNAIRE_URL, "https://other.org/fhir/Questionnaire/intake")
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
