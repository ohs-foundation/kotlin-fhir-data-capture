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

import dev.ohs.fhir.datacapture.extraction.OmittedCondition
import dev.ohs.fhir.model.r4.Condition
import dev.ohs.fhir.model.r4.Observation
import dev.ohs.fhir.model.r4.Patient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** `Bundle.entry` metadata: `fullUrl`, `extractAllocateId` ids and `request`. */
class DefinitionExtractionBundleEntryTest {
  @Test
  fun usesFullUrlExpressionAndFallsBackToGeneratedUrnUuid() {
    val entries =
      extract(
          questionnaireJson(
            """
            ${group(
            "patient",
            extensions =
            definitionExtract(
              CORE_PATIENT,
              "fullUrl" to "'http://example.org/fhir/Patient/' + item.where(linkId='mrn').answer.value",
            ),
            items = "${question("mrn")}, ${familyQuestion()}",
          )},
            ${group(
            "practitioner",
            extensions =
            definitionExtract(
              "$CORE_STRUCTURE_DEFINITION/Practitioner",
              "fullUrl" to "item.where(linkId='unanswered').answer.value",
            ),
            items =
            "${question("unanswered")}, ${question("practitioner-family", definition = core("Practitioner.name.family"))}",
          )},
            ${observationGroup("observation", question("note"))}
            """
          ),
          responseJson(
            """
            ${responseGroup("patient", answered("mrn", string("MRN-123")), answered("family", string("Doe")))},
            ${responseGroup("practitioner", answered("practitioner-family", string("Roe")))},
            ${responseGroup("observation", answered("note", string("x")))}
            """
          ),
        )
        .entry

    assertEquals(
      listOf("Patient", "Practitioner", "Observation"),
      entries.map { it.resource?.let { resource -> resource::class.simpleName } },
    )
    val (patient, practitioner, observation) = entries.map { it.fullUrlValue }
    assertEquals("http://example.org/fhir/Patient/MRN-123", patient)
    // An empty fullUrl expression result and a missing fullUrl both fall back to a urn:uuid.
    assertUrnUuid(practitioner)
    assertUrnUuid(observation)
    assertNotEquals(practitioner, observation)
  }

  @Test
  fun sharesQuestionnaireLevelAllocatedIdBetweenFullUrlAndReferences() {
    val bundle =
      extract(
        questionnaireJson(
          extensions = extractAllocateId("patientId"),
          items =
            """
            ${group("patient", familyQuestion(), extensions = definitionExtract(CORE_PATIENT, "fullUrl" to "%patientId"))},
            ${observationGroup(
            "observation",
            question("note"),
            extensions = definitionExtractValue(core("Observation.subject.reference"), "%patientId"),
          )}
            """,
        ),
        responseJson(
          """
          ${responseGroup("patient", answered("family", string("Doe")))},
          ${responseGroup("observation", answered("note", string("x")))}
          """
        ),
      )

    val patientFullUrl = bundle.entriesOf<Patient>().single().fullUrlValue
    val observationEntry = bundle.entriesOf<Observation>().single()
    assertUrnUuid(patientFullUrl)
    assertEquals(
      patientFullUrl,
      (observationEntry.resource as Observation).subject?.reference?.value,
    )
    assertNotEquals(patientFullUrl, observationEntry.fullUrlValue)
  }

  @Test
  fun allocatesDistinctIdsPerRepeatedGroupInstanceAndSharesThemWithNestedScopes() {
    val severityObservation =
      observationGroup(
        "severity-observation",
        question("severity", definition = core("Observation.valueString")),
        extensions =
          """
          ${definitionExtractValue(core("Observation.focus.reference"), "%conditionId")},
          ${definitionExtractValue(core("Observation.subject.reference"), "%patientId")}
          """,
      )
    val conditionGroup =
      group(
        "condition",
        repeats = true,
        extensions =
          """
          ${extractAllocateId("conditionId")},
          ${definitionExtract(CORE_CONDITION, "fullUrl" to "%conditionId")},
          ${definitionExtractValue(core("Condition.subject.reference"), "%patientId")},
          ${definitionExtractValue(core("Condition.identifier.value"), "%conditionId")}
          """,
        items =
          "${question("condition-text", definition = core("Condition.code.text"))}, $severityObservation",
      )
    fun conditionResponse(text: String, severity: String) =
      responseGroup(
        "condition",
        answered("condition-text", string(text)),
        responseGroup("severity-observation", answered("severity", string(severity))),
      )
    val bundle =
      extract(
        questionnaireJson(
          extensions = extractAllocateId("patientId"),
          items =
            """
            ${group("patient", familyQuestion(), extensions = definitionExtract(CORE_PATIENT, "fullUrl" to "%patientId"))},
            $conditionGroup
            """,
        ),
        responseJson(
          """
          ${responseGroup("patient", answered("family", string("Doe")))},
          ${conditionResponse("Asthma", "mild")},
          ${conditionResponse("Diabetes", "severe")}
          """
        ),
      )

    val patientFullUrl = bundle.entriesOf<Patient>().single().fullUrlValue
    assertUrnUuid(patientFullUrl)
    val conditionEntries = bundle.entriesOf<Condition>()
    val conditions = conditionEntries.map { it.resource as Condition }
    val observations = bundle.resources<Observation>()
    assertEquals(listOf("Asthma", "Diabetes"), conditions.map { it.code?.text?.value })

    // Each repetition gets its own id, used by its entry fullUrl and its own directives.
    val conditionFullUrls = conditionEntries.map { it.fullUrlValue }
    conditionFullUrls.forEach(::assertUrnUuid)
    assertEquals(2, conditionFullUrls.toSet().size)
    assertTrue(patientFullUrl !in conditionFullUrls)
    assertEquals(conditionFullUrls, conditions.map { it.identifier.single().value?.value })

    // Every resource references the single Questionnaire-level Patient id.
    assertEquals(
      List(4) { patientFullUrl },
      conditions.map { it.subject.reference?.value } +
        observations.map { it.subject?.reference?.value },
    )

    // Each Observation focuses on the Condition of its own repetition.
    assertEquals(
      listOf("mild", "severe"),
      observations.map { it.`value`?.asString()?.value?.value },
    )
    assertEquals(conditionFullUrls, observations.map { it.focus.single().reference?.value })
  }

  @Test
  fun sharesPerAnswerAllocatedIdWithScopesNestedUnderRepeatingQuestion() {
    val conditionQuestion =
      question(
        "condition",
        repeats = true,
        definition = core("Condition.code.text"),
        extensions =
          """
          ${extractAllocateId("cId")},
          ${definitionExtract(CORE_CONDITION, "fullUrl" to "%cId")},
          ${definitionExtractValue(core("Condition.subject.reference"), "'Patient/p1'")}
          """,
        items =
          observationGroup(
            "severity-observation",
            question("severity", definition = core("Observation.valueString")),
            extensions = definitionExtractValue(core("Observation.focus.reference"), "%cId"),
          ),
      )
    fun conditionAnswer(text: String, severity: String) =
      """
      {
        ${string(text)},
        "item": [ ${responseGroup("severity-observation", answered("severity", string(severity)))} ]
      }
      """
    val bundle =
      extract(
        questionnaireJson(conditionQuestion),
        responseJson(
          """
          {
            "linkId": "condition",
            "answer": [ ${conditionAnswer("Asthma", "mild")}, ${conditionAnswer("Diabetes", "severe")} ]
          }
          """
        ),
      )

    val conditionEntries = bundle.entriesOf<Condition>()
    val observations = bundle.resources<Observation>()
    assertEquals(
      listOf("Asthma", "Diabetes"),
      conditionEntries.map { (it.resource as Condition).code?.text?.value },
    )
    val conditionFullUrls = conditionEntries.map { it.fullUrlValue }
    conditionFullUrls.forEach(::assertUrnUuid)
    assertEquals(2, conditionFullUrls.toSet().size, "Each answer needs its own allocated id")
    assertEquals(
      listOf("mild", "severe"),
      observations.map { it.`value`?.asString()?.value?.value },
    )
    assertEquals(conditionFullUrls, observations.map { it.focus.single().reference?.value })
  }

  @Test
  fun exposesEveryAnswersAllocatedIdToRepeatingQuestionsOwnExpressions() {
    val bundle =
      extract(
        questionnaireJson(
          observationGroup(
            "visit",
            question(
              "condition",
              repeats = true,
              definition = core("Condition.code.text"),
              extensions =
                """
                ${extractAllocateId("cId")},
                ${definitionExtract(CORE_CONDITION, "fullUrl" to "%cId")},
                ${definitionExtractValue(core("Condition.subject.reference"), "'Patient/p1'")},
                ${definitionExtractValue(core("Observation.derivedFrom"), "%'cId'")}
                """,
            ),
          )
        ),
        responseJson(
          responseGroup("visit", answered("condition", string("Asthma"), string("Diabetes")))
        ),
      )

    // The item's expressions are evaluated once for all answers, so `%cId` holds each answer's id.
    val conditionFullUrls = bundle.entriesOf<Condition>().map { it.fullUrlValue }
    assertEquals(2, conditionFullUrls.toSet().size)
    assertEquals(
      conditionFullUrls,
      bundle.resources<Observation>().single().derivedFrom.map { it.reference?.value },
    )
  }

  @Test
  fun usesPutWithResourceIdWhenIdIsPopulatedAndPostOtherwise() {
    val bundle =
      extract(
        questionnaireJson(
          """
          ${patientGroup(items = "${question("id", definition = core("Patient.id"))}, ${familyQuestion()}")},
          ${group("new", familyQuestion("new-family"), extensions = definitionExtract(CORE_PATIENT))}
          """
        ),
        responseJson(
          """
          ${responseGroup("patient", answered("id", string("p1")), answered("family", string("Existing")))},
          ${responseGroup("new", answered("new-family", string("New")))}
          """
        ),
      )

    assertEquals(
      listOf("PUT" to "Patient/p1", "POST" to "Patient"),
      bundle.entry.map { it.request?.method?.value?.code to it.request?.url?.value },
    )
    assertEquals("p1", bundle.resources<Patient>().first().id)
  }

  @Test
  fun evaluatesConditionalRequestFields() {
    val request =
      extract(
          questionnaireJson(
            group(
              "patient",
              familyQuestion(),
              extensions =
                definitionExtract(
                  CORE_PATIENT,
                  "ifNoneMatch" to "'*'",
                  "ifModifiedSince" to "'2026-01-02T03:04:05Z'",
                  "ifMatch" to "'W/1'",
                  "ifNoneExist" to "'family=' + item.where(linkId = 'family').answer.value.first()",
                ),
            )
          ),
          responseJson(responseGroup("patient", answered("family", string("Doe")))),
        )
        .entry
        .single()
        .request

    assertEquals("*", request?.ifNoneMatch?.value)
    assertEquals("2026-01-02T03:04:05Z", request?.ifModifiedSince?.value.toString())
    assertEquals("W/1", request?.ifMatch?.value)
    assertEquals("family=Doe", request?.ifNoneExist?.value)
  }

  @Test
  fun leavesOutEntryPropertyWhoseExpressionFailsOrHasNoValue() {
    // SDC: "If no value is evaluated, then the element is not extracted", and an expression error
    // is logged and processing continues with the next property. The entries are still extracted.
    val outcome =
      extractWithOutcome(
        questionnaireJson(
          """
          ${group(
            "broken",
            familyQuestion("broken-family"),
            extensions =
            definitionExtract(
              CORE_PATIENT,
              "fullUrl" to "'urn:uuid:' + item.where(",
              "ifNoneExist" to "'family=' + item.where(",
              "ifModifiedSince" to "'not an instant'",
            ),
          )},
          ${group(
            "empty",
            familyQuestion("empty-family"),
            extensions =
            definitionExtract(
              CORE_PATIENT,
              "ifNoneExist" to "item.where(linkId = 'nid').answer.value",
              "ifMatch" to "item.where(linkId = 'nid').answer.value",
              "ifNoneMatch" to "item.where(linkId = 'nid').answer.value",
              "ifModifiedSince" to "item.where(linkId = 'nid').answer.value",
            ),
          )}
          """
        ),
        responseJson(
          """
          ${responseGroup("broken", answered("broken-family", string("Broken")))},
          ${responseGroup("empty", answered("empty-family", string("Empty")))}
          """
        ),
      )
    val bundle = outcome.bundle

    assertEquals(
      listOf(listOf("Broken"), listOf("Empty")),
      bundle.resources<Patient>().map { it.name.families },
    )
    bundle.entry.forEach { entry ->
      val request = entry.request
      assertEquals("POST" to "Patient", request?.method?.value?.code to request?.url?.value)
      assertEquals(null, request?.ifNoneExist)
      assertEquals(null, request?.ifMatch)
      assertEquals(null, request?.ifNoneMatch)
      assertEquals(null, request?.ifModifiedSince)
    }
    // A fullUrl expression that fails is treated as having no value: a new urn:uuid is allocated.
    assertUrnUuid(bundle.entry.first().fullUrlValue)
    // The conditions left out are reported; `ifModifiedSince` is not a condition on the write.
    val (broken, empty) = bundle.entry.map { it.fullUrlValue }
    assertEquals(
      listOf(
        OmittedCondition(broken, "ifNoneExist", "'family=' + item.where("),
        OmittedCondition(empty, "ifNoneMatch", "item.where(linkId = 'nid').answer.value"),
        OmittedCondition(empty, "ifMatch", "item.where(linkId = 'nid').answer.value"),
        OmittedCondition(empty, "ifNoneExist", "item.where(linkId = 'nid').answer.value"),
      ),
      outcome.omittedConditions,
    )
  }
}
