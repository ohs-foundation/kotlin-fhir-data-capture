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

import dev.ohs.fhir.datacapture.extraction.definition.DefinitionExtractionEngine
import dev.ohs.fhir.model.r4.Bundle
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class DefinitionExtractionEngineTest {
  private val json = Json {
    explicitNulls = false
    encodeDefaults = false
  }

  @Test
  fun failsWhenSingularElementReceivesMultipleAnswers() = runTest {
    val questionnaire =
      questionnaire(
        """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/demographics",
        "status": "active",
        "item": [
          {
            "linkId": "patient",
            "type": "group",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Patient"
                  }
                ]
              }
            ],
            "item": [
              {
                "linkId": "family",
                "type": "string",
                "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
              },
              {
                "linkId": "gender",
                "type": "choice",
                "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.gender"
              },
              {
                "linkId": "birthDate",
                "type": "date",
                "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.birthDate"
              }
            ]
          }
        ]
      }
      """
      )
    val questionnaireResponse =
      questionnaireResponse(
        """
      {
        "resourceType": "QuestionnaireResponse",
        "questionnaire": "https://ohs.dev/fhir/Questionnaire/demographics",
        "status": "completed",
        "item": [
          {
            "linkId": "patient",
            "item": [
              {
                "linkId": "family",
                "answer": [
                  { "valueString": "Doe" }
                ]
              },
              {
                "linkId": "gender",
                "answer": [
                  {
                    "valueCoding": {
                      "system": "http://hl7.org/fhir/administrative-gender",
                      "code": "female"
                    }
                  }
                ]
              },
              {
                "linkId": "birthDate",
                "answer": [
                  { "valueDate": "1980-01-02" },
                  { "valueDate": "1990-05-05" }
                ]
              }
            ]
          }
        ]
      }
      """
      )

    // SDC: multiple answers mapped into a single-value element are an error. The response does not
    // match the Questionnaire, so the whole extraction fails.
    val exception =
      assertFailsWith<DataExtractionException> {
        DefinitionExtractionEngine.extractByDefinition(
          questionnaire = questionnaire,
          questionnaireResponse = questionnaireResponse,
        )
      }
    assertTrue(exception.message.orEmpty().contains("birthDate"), exception.message)
  }

  @Test
  fun extractsEachRepeatedGroupInstanceAsSeparateListElement() = runTest {
    /**
     * A repeating group (Patient.name) must produce one HumanName array element per repetition,
     * with each repetition's child answers landing on that same element rather than being merged.
     */
    val questionnaire =
      questionnaire(
        """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/patient-names",
        "status": "active",
        "item": [
          {
            "linkId": "patient",
            "type": "group",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Patient"
                  }
                ]
              }
            ],
            "item": [
              {
                "linkId": "name",
                "type": "group",
                "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name",
                "repeats": true,
                "item": [
                  {
                    "linkId": "given",
                    "type": "string",
                    "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.given"
                  },
                  {
                    "linkId": "family",
                    "type": "string",
                    "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
                  }
                ]
              }
            ]
          }
        ]
      }
      """
      )
    val questionnaireResponse =
      questionnaireResponse(
        """
      {
        "resourceType": "QuestionnaireResponse",
        "questionnaire": "https://ohs.dev/fhir/Questionnaire/patient-names",
        "status": "completed",
        "item": [
          {
            "linkId": "patient",
            "item": [
              {
                "linkId": "name",
                "item": [
                  {
                    "linkId": "given",
                    "answer": [
                      { "valueString": "Jane" }
                    ]
                  },
                  {
                    "linkId": "family",
                    "answer": [
                      { "valueString": "Doe" }
                    ]
                  }
                ]
              },
              {
                "linkId": "name",
                "item": [
                  {
                    "linkId": "given",
                    "answer": [
                      { "valueString": "Janie" }
                    ]
                  },
                  {
                    "linkId": "family",
                    "answer": [
                      { "valueString": "Smith" }
                    ]
                  }
                ]
              }
            ]
          }
        ]
      }
      """
      )

    val result =
      DefinitionExtractionEngine.extractByDefinition(
        questionnaire = questionnaire,
        questionnaireResponse = questionnaireResponse,
      )

    val patientEntry = bundleEntryObjects(result).single()
    assertEquals("Patient", resourceType(patientEntry))

    val names = resourceOf(patientEntry).getValue("name").jsonArray
    assertEquals(2, names.size)

    assertEquals(
      "Jane",
      names[0].jsonObject.getValue("given").jsonArray.single().jsonPrimitive.content,
    )
    assertEquals("Doe", names[0].jsonObject.getValue("family").jsonPrimitive.content)

    assertEquals(
      "Janie",
      names[1].jsonObject.getValue("given").jsonArray.single().jsonPrimitive.content,
    )
    assertEquals("Smith", names[1].jsonObject.getValue("family").jsonPrimitive.content)
  }

  @Test
  fun usesFullUrlExpressionAndFallsBackToGeneratedUrnUuid() = runTest {
    /**
     * `definitionExtract.fullUrl` is evaluated against the scope's response item. When it is
     * absent, or evaluates to nothing, the engine must still emit a unique `urn:uuid:` fullUrl.
     */
    val questionnaire =
      questionnaire(
        """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/full-urls",
        "status": "active",
        "item": [
          {
            "linkId": "patient",
            "type": "group",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Patient"
                  },
                  {
                    "url": "fullUrl",
                    "valueString": "'http://example.org/fhir/Patient/' + item.where(linkId='mrn').answer.value"
                  }
                ]
              }
            ],
            "item": [
              {
                "linkId": "mrn",
                "type": "string"
              },
              {
                "linkId": "family",
                "type": "string",
                "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
              }
            ]
          },
          {
            "linkId": "practitioner",
            "type": "group",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Practitioner"
                  },
                  {
                    "url": "fullUrl",
                    "valueString": "item.where(linkId='unanswered').answer.value"
                  }
                ]
              }
            ],
            "item": [
              {
                "linkId": "unanswered",
                "type": "string"
              },
              {
                "linkId": "practitioner-family",
                "type": "string",
                "definition": "http://hl7.org/fhir/StructureDefinition/Practitioner#Practitioner.name.family"
              }
            ]
          },
          {
            "linkId": "observation",
            "type": "group",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Observation"
                  }
                ]
              },
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                "extension": [
                  {
                    "url": "definition",
                    "valueUri": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.code.text"
                  },
                  {
                    "url": "expression",
                    "valueExpression": {
                      "language": "text/fhirpath",
                      "expression": "'Observation'"
                    }
                  }
                ]
              }
            ],
            "item": [
              {
                "linkId": "status",
                "type": "choice",
                "definition": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.status"
              }
            ]
          }
        ]
      }
      """
      )
    val questionnaireResponse =
      questionnaireResponse(
        """
      {
        "resourceType": "QuestionnaireResponse",
        "questionnaire": "https://ohs.dev/fhir/Questionnaire/full-urls",
        "status": "completed",
        "item": [
          {
            "linkId": "patient",
            "item": [
              { "linkId": "mrn", "answer": [ { "valueString": "MRN-123" } ] },
              { "linkId": "family", "answer": [ { "valueString": "Doe" } ] }
            ]
          },
          {
            "linkId": "practitioner",
            "item": [
              { "linkId": "practitioner-family", "answer": [ { "valueString": "Roe" } ] }
            ]
          },
          {
            "linkId": "observation",
            "item": [
              {
                "linkId": "status",
                "answer": [
                  {
                    "valueCoding": {
                      "system": "http://hl7.org/fhir/observation-status",
                      "code": "final"
                    }
                  }
                ]
              }
            ]
          }
        ]
      }
      """
      )

    val entries =
      bundleEntryObjects(
        DefinitionExtractionEngine.extractByDefinition(
          questionnaire = questionnaire,
          questionnaireResponse = questionnaireResponse,
        )
      )
    assertEquals(listOf("Patient", "Practitioner", "Observation"), entries.map { resourceType(it) })

    val (patientEntry, practitionerEntry, observationEntry) = entries
    assertEquals("http://example.org/fhir/Patient/MRN-123", fullUrlOf(patientEntry))

    // Empty fullUrl expression result and missing fullUrl both fall back to a generated urn:uuid.
    assertUrnUuid(fullUrlOf(practitionerEntry))
    assertUrnUuid(fullUrlOf(observationEntry))
    assertNotEquals(fullUrlOf(practitionerEntry), fullUrlOf(observationEntry))
  }

  @Test
  fun sharesQuestionnaireLevelAllocatedIdBetweenFullUrlAndReferences() = runTest {
    /**
     * A Questionnaire-level `extractAllocateId` reserves one id for the whole extraction, so the
     * Patient's fullUrl and the Observation's subject reference must resolve to the same value.
     */
    val questionnaire =
      questionnaire(
        """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/allocated-ids",
        "status": "active",
        "extension": [
          {
            "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-extractAllocateId",
            "valueString": "patientId"
          }
        ],
        "item": [
          {
            "linkId": "patient",
            "type": "group",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Patient"
                  },
                  {
                    "url": "fullUrl",
                    "valueString": "%patientId"
                  }
                ]
              }
            ],
            "item": [
              {
                "linkId": "family",
                "type": "string",
                "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
              }
            ]
          },
          {
            "linkId": "observation",
            "type": "group",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Observation"
                  }
                ]
              },
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                "extension": [
                  {
                    "url": "definition",
                    "valueUri": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.code.text"
                  },
                  {
                    "url": "expression",
                    "valueExpression": {
                      "language": "text/fhirpath",
                      "expression": "'Observation'"
                    }
                  }
                ]
              },
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                "extension": [
                  {
                    "url": "definition",
                    "valueUri": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.subject.reference"
                  },
                  {
                    "url": "expression",
                    "valueExpression": {
                      "language": "text/fhirpath",
                      "expression": "%patientId"
                    }
                  }
                ]
              }
            ],
            "item": [
              {
                "linkId": "status",
                "type": "choice",
                "definition": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.status"
              }
            ]
          }
        ]
      }
      """
      )
    val questionnaireResponse =
      questionnaireResponse(
        """
      {
        "resourceType": "QuestionnaireResponse",
        "questionnaire": "https://ohs.dev/fhir/Questionnaire/allocated-ids",
        "status": "completed",
        "item": [
          {
            "linkId": "patient",
            "item": [
              { "linkId": "family", "answer": [ { "valueString": "Doe" } ] }
            ]
          },
          {
            "linkId": "observation",
            "item": [
              {
                "linkId": "status",
                "answer": [
                  {
                    "valueCoding": {
                      "system": "http://hl7.org/fhir/observation-status",
                      "code": "final"
                    }
                  }
                ]
              }
            ]
          }
        ]
      }
      """
      )

    val entries =
      bundleEntryObjects(
        DefinitionExtractionEngine.extractByDefinition(
          questionnaire = questionnaire,
          questionnaireResponse = questionnaireResponse,
        )
      )
    val patientEntry = entries.single { resourceType(it) == "Patient" }
    val observationEntry = entries.single { resourceType(it) == "Observation" }

    val patientFullUrl = fullUrlOf(patientEntry)
    assertUrnUuid(patientFullUrl)
    assertEquals(patientFullUrl, subjectReferenceOf(observationEntry))
    assertNotEquals(patientFullUrl, fullUrlOf(observationEntry))
  }

  @Test
  fun allocatesDistinctIdsPerRepeatedGroupInstanceAndSharesThemWithNestedScopes() = runTest {
    /**
     * An item-level `extractAllocateId` on a repeating group is allocated once per repetition. Each
     * repetition's Condition must get its own fullUrl, the nested Observation in the same
     * repetition must reference that Condition, and all of them must still share the
     * Questionnaire-level Patient id.
     */
    val questionnaire =
      questionnaire(
        """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/repeated-allocated-ids",
        "status": "active",
        "extension": [
          {
            "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-extractAllocateId",
            "valueString": "patientId"
          }
        ],
        "item": [
          {
            "linkId": "patient",
            "type": "group",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Patient"
                  },
                  {
                    "url": "fullUrl",
                    "valueString": "%patientId"
                  }
                ]
              }
            ],
            "item": [
              {
                "linkId": "family",
                "type": "string",
                "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
              }
            ]
          },
          {
            "linkId": "condition",
            "type": "group",
            "repeats": true,
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-extractAllocateId",
                "valueString": "conditionId"
              },
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Condition"
                  },
                  {
                    "url": "fullUrl",
                    "valueString": "%conditionId"
                  }
                ]
              },
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                "extension": [
                  {
                    "url": "definition",
                    "valueUri": "http://hl7.org/fhir/StructureDefinition/Condition#Condition.subject.reference"
                  },
                  {
                    "url": "expression",
                    "valueExpression": {
                      "language": "text/fhirpath",
                      "expression": "%patientId"
                    }
                  }
                ]
              },
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                "extension": [
                  {
                    "url": "definition",
                    "valueUri": "http://hl7.org/fhir/StructureDefinition/Condition#Condition.identifier.value"
                  },
                  {
                    "url": "expression",
                    "valueExpression": {
                      "language": "text/fhirpath",
                      "expression": "%conditionId"
                    }
                  }
                ]
              }
            ],
            "item": [
              {
                "linkId": "condition-text",
                "type": "string",
                "definition": "http://hl7.org/fhir/StructureDefinition/Condition#Condition.code.text"
              },
              {
                "linkId": "severity-observation",
                "type": "group",
                "extension": [
                  {
                    "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                    "extension": [
                      {
                        "url": "definition",
                        "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Observation"
                      }
                    ]
                  },
                  {
                    "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                    "extension": [
                      {
                        "url": "definition",
                        "valueUri": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.code.text"
                      },
                      {
                        "url": "expression",
                        "valueExpression": {
                          "language": "text/fhirpath",
                          "expression": "'Observation'"
                        }
                      }
                    ]
                  },
                  {
                    "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                    "extension": [
                      {
                        "url": "definition",
                        "valueUri": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.status"
                      },
                      {
                        "url": "expression",
                        "valueExpression": {
                          "language": "text/fhirpath",
                          "expression": "'final'"
                        }
                      }
                    ]
                  },
                  {
                    "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                    "extension": [
                      {
                        "url": "definition",
                        "valueUri": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.focus.reference"
                      },
                      {
                        "url": "expression",
                        "valueExpression": {
                          "language": "text/fhirpath",
                          "expression": "%conditionId"
                        }
                      }
                    ]
                  },
                  {
                    "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                    "extension": [
                      {
                        "url": "definition",
                        "valueUri": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.subject.reference"
                      },
                      {
                        "url": "expression",
                        "valueExpression": {
                          "language": "text/fhirpath",
                          "expression": "%patientId"
                        }
                      }
                    ]
                  }
                ],
                "item": [
                  {
                    "linkId": "severity",
                    "type": "string",
                    "definition": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.valueString"
                  }
                ]
              }
            ]
          }
        ]
      }
      """
      )
    val questionnaireResponse =
      questionnaireResponse(
        """
      {
        "resourceType": "QuestionnaireResponse",
        "questionnaire": "https://ohs.dev/fhir/Questionnaire/repeated-allocated-ids",
        "status": "completed",
        "item": [
          {
            "linkId": "patient",
            "item": [
              { "linkId": "family", "answer": [ { "valueString": "Doe" } ] }
            ]
          },
          {
            "linkId": "condition",
            "item": [
              { "linkId": "condition-text", "answer": [ { "valueString": "Asthma" } ] },
              {
                "linkId": "severity-observation",
                "item": [
                  { "linkId": "severity", "answer": [ { "valueString": "mild" } ] }
                ]
              }
            ]
          },
          {
            "linkId": "condition",
            "item": [
              { "linkId": "condition-text", "answer": [ { "valueString": "Diabetes" } ] },
              {
                "linkId": "severity-observation",
                "item": [
                  { "linkId": "severity", "answer": [ { "valueString": "severe" } ] }
                ]
              }
            ]
          }
        ]
      }
      """
      )

    val entries =
      bundleEntryObjects(
        DefinitionExtractionEngine.extractByDefinition(
          questionnaire = questionnaire,
          questionnaireResponse = questionnaireResponse,
        )
      )
    val patientFullUrl = fullUrlOf(entries.single { resourceType(it) == "Patient" })
    assertUrnUuid(patientFullUrl)

    val conditionEntries = entries.filter { resourceType(it) == "Condition" }
    val observationEntries = entries.filter { resourceType(it) == "Observation" }
    assertEquals(2, conditionEntries.size)
    assertEquals(2, observationEntries.size)

    assertEquals(
      listOf("Asthma", "Diabetes"),
      conditionEntries.map {
        resourceOf(it).getValue("code").jsonObject.getValue("text").jsonPrimitive.content
      },
    )

    val conditionFullUrls = conditionEntries.map(::fullUrlOf)
    conditionFullUrls.forEach(::assertUrnUuid)
    assertEquals(2, conditionFullUrls.toSet().size, "Each repetition needs its own allocated id")
    assertTrue(patientFullUrl !in conditionFullUrls)

    // A directive on the repeating group itself sees the same allocated id as its entry fullUrl.
    assertEquals(
      conditionFullUrls,
      conditionEntries.map {
        resourceOf(it)
          .getValue("identifier")
          .jsonArray
          .single()
          .jsonObject
          .getValue("value")
          .jsonPrimitive
          .content
      },
    )

    // Every Condition and Observation references the single Questionnaire-level Patient id.
    (conditionEntries + observationEntries).forEach {
      assertEquals(patientFullUrl, subjectReferenceOf(it))
    }

    // Each Observation focuses on the Condition allocated in its own repetition.
    assertEquals(
      listOf("mild", "severe"),
      observationEntries.map { resourceOf(it).getValue("valueString").jsonPrimitive.content },
    )
    assertEquals(
      conditionFullUrls,
      observationEntries.map {
        resourceOf(it)
          .getValue("focus")
          .jsonArray
          .single()
          .jsonObject
          .getValue("reference")
          .jsonPrimitive
          .content
      },
    )
  }

  @Test
  fun promotesCodingAnswerToCodeableConceptForChoiceWithoutCodingVariant() = runTest {
    val questionnaire =
      questionnaire(
        """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/smoking",
        "status": "active",
        "item": [
          {
            "linkId": "observation",
            "type": "group",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Observation"
                  }
                ]
              }
            ],
            "item": [
              {
                "linkId": "status",
                "type": "string",
                "definition": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.status"
              },
              {
                "linkId": "code",
                "type": "string",
                "definition": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.code.text"
              },
              {
                "linkId": "smoking-status",
                "type": "choice",
                "definition": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.value[x]"
              }
            ]
          }
        ]
      }
      """
      )
    val questionnaireResponse =
      questionnaireResponse(
        """
      {
        "resourceType": "QuestionnaireResponse",
        "questionnaire": "https://ohs.dev/fhir/Questionnaire/smoking",
        "status": "completed",
        "item": [
          {
            "linkId": "observation",
            "item": [
              {
                "linkId": "status",
                "answer": [ { "valueString": "final" } ]
              },
              {
                "linkId": "code",
                "answer": [ { "valueString": "Smoking status" } ]
              },
              {
                "linkId": "smoking-status",
                "answer": [
                  {
                    "valueCoding": {
                      "system": "http://snomed.info/sct",
                      "code": "266919005",
                      "display": "Never smoked tobacco"
                    }
                  }
                ]
              }
            ]
          }
        ]
      }
      """
      )

    val result =
      DefinitionExtractionEngine.extractByDefinition(
        questionnaire = questionnaire,
        questionnaireResponse = questionnaireResponse,
      )

    val observation = resourceOf(bundleEntryObjects(result).single())
    assertEquals("Observation", observation.getValue("resourceType").jsonPrimitive.content)
    assertTrue("valueCoding" !in observation, "R4 Observation has no valueCoding")
    val coding =
      observation
        .getValue("valueCodeableConcept")
        .jsonObject
        .getValue("coding")
        .jsonArray
        .single()
        .jsonObject
    assertEquals("http://snomed.info/sct", coding.getValue("system").jsonPrimitive.content)
    assertEquals("266919005", coding.getValue("code").jsonPrimitive.content)
    assertEquals("Never smoked tobacco", coding.getValue("display").jsonPrimitive.content)
  }

  @Test
  fun acceptsVersionedQuestionnaireCanonicalOnResponse() = runTest {
    val result =
      DefinitionExtractionEngine.extractByDefinition(
        questionnaire = familyNameQuestionnaire(version = "1.0"),
        questionnaireResponse =
          familyNameResponse(questionnaireCanonical = "https://ohs.dev/fhir/Questionnaire/q|1.0"),
      )

    assertEquals("Patient", resourceType(bundleEntryObjects(result).single()))
  }

  @Test
  fun acceptsVersionedResponseCanonicalWhenQuestionnaireHasNoVersion() = runTest {
    val result =
      DefinitionExtractionEngine.extractByDefinition(
        questionnaire = familyNameQuestionnaire(version = null),
        questionnaireResponse =
          familyNameResponse(questionnaireCanonical = "https://ohs.dev/fhir/Questionnaire/q|1.0"),
      )

    assertEquals("Patient", resourceType(bundleEntryObjects(result).single()))
  }

  @Test
  fun rejectsResponseForDifferentQuestionnaireVersion() = runTest {
    assertFailsWith<DataExtractionException> {
      DefinitionExtractionEngine.extractByDefinition(
        questionnaire = familyNameQuestionnaire(version = "2.0"),
        questionnaireResponse =
          familyNameResponse(questionnaireCanonical = "https://ohs.dev/fhir/Questionnaire/q|1.0"),
      )
    }
  }

  @Test
  fun doesNotWriteNestedSameCanonicalScopeIntoParentResource() = runTest {
    val questionnaire =
      questionnaire(
        """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/nested-patients",
        "status": "active",
        "item": [
          {
            "linkId": "mother",
            "type": "group",
            "extension": [ $PATIENT_DEFINITION_EXTRACT ],
            "item": [
              {
                "linkId": "mother-family",
                "type": "string",
                "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
              },
              {
                "linkId": "child",
                "type": "group",
                "repeats": true,
                "extension": [ $PATIENT_DEFINITION_EXTRACT ],
                "item": [
                  {
                    "linkId": "child-family",
                    "type": "string",
                    "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
                  }
                ]
              }
            ]
          }
        ]
      }
      """
      )
    val questionnaireResponse =
      questionnaireResponse(
        """
      {
        "resourceType": "QuestionnaireResponse",
        "questionnaire": "https://ohs.dev/fhir/Questionnaire/nested-patients",
        "status": "completed",
        "item": [
          {
            "linkId": "mother",
            "item": [
              { "linkId": "mother-family", "answer": [ { "valueString": "Mother" } ] },
              {
                "linkId": "child",
                "item": [ { "linkId": "child-family", "answer": [ { "valueString": "ChildA" } ] } ]
              },
              {
                "linkId": "child",
                "item": [ { "linkId": "child-family", "answer": [ { "valueString": "ChildB" } ] } ]
              }
            ]
          }
        ]
      }
      """
      )

    val entries =
      bundleEntryObjects(
        DefinitionExtractionEngine.extractByDefinition(
          questionnaire = questionnaire,
          questionnaireResponse = questionnaireResponse,
        )
      )

    assertEquals(
      listOf(listOf("Mother"), listOf("ChildA"), listOf("ChildB")),
      entries.map { entry ->
        resourceOf(entry).getValue("name").jsonArray.map {
          it.jsonObject.getValue("family").jsonPrimitive.content
        }
      },
    )
  }

  @Test
  fun sharesPerAnswerAllocatedIdWithScopesNestedUnderRepeatingQuestion() = runTest {
    val questionnaire =
      questionnaire(
        """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/repeating-question-ids",
        "status": "active",
        "item": [
          {
            "linkId": "condition",
            "type": "string",
            "repeats": true,
            "definition": "http://hl7.org/fhir/StructureDefinition/Condition#Condition.code.text",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-extractAllocateId",
                "valueString": "cId"
              },
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                "extension": [
                  {
                    "url": "definition",
                    "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Condition"
                  },
                  { "url": "fullUrl", "valueString": "%cId" }
                ]
              },
              ${definitionExtractValue("Condition#Condition.subject.reference", "'Patient/p1'")}
            ],
            "item": [
              {
                "linkId": "severity-observation",
                "type": "group",
                "extension": [
                  {
                    "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                    "extension": [
                      {
                        "url": "definition",
                        "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Observation"
                      }
                    ]
                  },
                  ${definitionExtractValue("Observation#Observation.status", "'final'")},
                  ${definitionExtractValue("Observation#Observation.code.text", "'Severity'")},
                  ${definitionExtractValue("Observation#Observation.focus.reference", "%cId")}
                ],
                "item": [
                  {
                    "linkId": "severity",
                    "type": "string",
                    "definition": "http://hl7.org/fhir/StructureDefinition/Observation#Observation.valueString"
                  }
                ]
              }
            ]
          }
        ]
      }
      """
      )
    val questionnaireResponse =
      questionnaireResponse(
        """
      {
        "resourceType": "QuestionnaireResponse",
        "questionnaire": "https://ohs.dev/fhir/Questionnaire/repeating-question-ids",
        "status": "completed",
        "item": [
          {
            "linkId": "condition",
            "answer": [
              {
                "valueString": "Asthma",
                "item": [
                  {
                    "linkId": "severity-observation",
                    "item": [ { "linkId": "severity", "answer": [ { "valueString": "mild" } ] } ]
                  }
                ]
              },
              {
                "valueString": "Diabetes",
                "item": [
                  {
                    "linkId": "severity-observation",
                    "item": [ { "linkId": "severity", "answer": [ { "valueString": "severe" } ] } ]
                  }
                ]
              }
            ]
          }
        ]
      }
      """
      )

    val entries =
      bundleEntryObjects(
        DefinitionExtractionEngine.extractByDefinition(
          questionnaire = questionnaire,
          questionnaireResponse = questionnaireResponse,
        )
      )
    val conditionEntries = entries.filter { resourceType(it) == "Condition" }
    val observationEntries = entries.filter { resourceType(it) == "Observation" }

    assertEquals(
      listOf("Asthma", "Diabetes"),
      conditionEntries.map {
        resourceOf(it).getValue("code").jsonObject.getValue("text").jsonPrimitive.content
      },
    )
    val conditionFullUrls = conditionEntries.map(::fullUrlOf)
    conditionFullUrls.forEach(::assertUrnUuid)
    assertEquals(2, conditionFullUrls.toSet().size, "Each answer needs its own allocated id")

    assertEquals(
      listOf("mild", "severe"),
      observationEntries.map { resourceOf(it).getValue("valueString").jsonPrimitive.content },
    )
    assertEquals(
      conditionFullUrls,
      observationEntries.map {
        resourceOf(it)
          .getValue("focus")
          .jsonArray
          .single()
          .jsonObject
          .getValue("reference")
          .jsonPrimitive
          .content
      },
    )
  }

  @Test
  fun evaluatesItemExpressionsAgainstItemWithResourceBoundToResponse() = runTest {
    val questionnaire =
      questionnaire(
        """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/resource-variable",
        "status": "active",
        "item": [
          {
            "linkId": "patient",
            "type": "group",
            "extension": [
              $PATIENT_DEFINITION_EXTRACT,
              ${definitionExtractValue(
          "Patient#Patient.name.family",
          "item.where(linkId = 'family').answer.value.where(%resource.status = 'completed')",
        )},
              ${definitionExtractValue("Patient#Patient.identifier.value", "%resource.id")}
            ],
            "item": [ { "linkId": "family", "type": "string" } ]
          }
        ]
      }
      """
      )
    val questionnaireResponse =
      questionnaireResponse(
        """
      {
        "resourceType": "QuestionnaireResponse",
        "id": "qr-1",
        "questionnaire": "https://ohs.dev/fhir/Questionnaire/resource-variable",
        "status": "completed",
        "item": [
          {
            "linkId": "patient",
            "item": [ { "linkId": "family", "answer": [ { "valueString": "Doe" } ] } ]
          }
        ]
      }
      """
      )

    val patient =
      resourceOf(
        bundleEntryObjects(
            DefinitionExtractionEngine.extractByDefinition(
              questionnaire = questionnaire,
              questionnaireResponse = questionnaireResponse,
            )
          )
          .single()
      )

    // Relative paths resolve against the item, while `%resource` is the QuestionnaireResponse.
    assertEquals(
      "Doe",
      patient
        .getValue("name")
        .jsonArray
        .single()
        .jsonObject
        .getValue("family")
        .jsonPrimitive
        .content,
    )
    assertEquals(
      "qr-1",
      patient
        .getValue("identifier")
        .jsonArray
        .single()
        .jsonObject
        .getValue("value")
        .jsonPrimitive
        .content,
    )
  }

  @Test
  fun writesFixedValuesOfEveryType() = runTest {
    val questionnaire =
      questionnaire(
        """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/fixed-values",
        "status": "active",
        "extension": [
          {
            "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
            "extension": [
              {
                "url": "definition",
                "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Observation"
              }
            ]
          },
          ${fixedDefinitionExtractValue("Observation#Observation.id", """"valueId": "obs-1"""")},
          ${fixedDefinitionExtractValue("Observation#Observation.status", """"valueCode": "final"""")},
          ${fixedDefinitionExtractValue("Observation#Observation.code", """"valueCodeableConcept": { "text": "Height" }""")},
          ${fixedDefinitionExtractValue("Observation#Observation.issued", """"valueInstant": "2026-01-02T03:04:05Z"""")},
          ${fixedDefinitionExtractValue("Observation#Observation.meta", """"valueMeta": { "tag": [ { "code": "extracted" } ] }""")},
          ${fixedDefinitionExtractValue(
          "Observation#Observation.value[x]",
          """"valueRange": { "low": { "value": 1 }, "high": { "value": 2 } }""",
        )}
        ],
        "item": [ { "linkId": "unused", "type": "string" } ]
      }
      """
      )
    val questionnaireResponse =
      questionnaireResponse(
        """
      {
        "resourceType": "QuestionnaireResponse",
        "questionnaire": "https://ohs.dev/fhir/Questionnaire/fixed-values",
        "status": "completed"
      }
      """
      )

    val observation =
      resourceOf(
        bundleEntryObjects(
            DefinitionExtractionEngine.extractByDefinition(
              questionnaire = questionnaire,
              questionnaireResponse = questionnaireResponse,
            )
          )
          .single()
      )

    assertEquals("obs-1", observation.getValue("id").jsonPrimitive.content)
    assertEquals("2026-01-02T03:04:05Z", observation.getValue("issued").jsonPrimitive.content)
    assertEquals(
      "extracted",
      observation
        .getValue("meta")
        .jsonObject
        .getValue("tag")
        .jsonArray
        .single()
        .jsonObject
        .getValue("code")
        .jsonPrimitive
        .content,
    )
    val range = observation.getValue("valueRange").jsonObject
    assertEquals(
      listOf("1", "2"),
      listOf("low", "high").map {
        range.getValue(it).jsonObject.getValue("value").jsonPrimitive.content
      },
    )
  }

  @Test
  fun mergesItemAnswersIntoFixedComplexValues() = runTest {
    val patient =
      resourceOf(
        extractEntries(
            questionnaireJson =
              """
            {
              "resourceType": "Questionnaire",
              "url": "https://ohs.dev/fhir/Questionnaire/q",
              "status": "active",
              "item": [
                {
                  "linkId": "patient",
                  "type": "group",
                  "extension": [
                    $PATIENT_DEFINITION_EXTRACT,
                    ${fixedDefinitionExtractValue(
            "Patient#Patient.maritalStatus",
            """"valueCodeableConcept": { "coding": [ { "code": "M" } ] }""",
          )},
                    ${fixedDefinitionExtractValue(
            "Patient#Patient.identifier.system",
            """"valueUri": "https://ohs.dev/mrn"""",
          )}
                  ],
                  "item": [
                    {
                      "linkId": "marital-text",
                      "type": "string",
                      "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.maritalStatus.text"
                    },
                    {
                      "linkId": "mrn",
                      "type": "string",
                      "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.identifier.value"
                    }
                  ]
                }
              ]
            }
            """,
            responseJson =
              """
            {
              "resourceType": "QuestionnaireResponse",
              "questionnaire": "https://ohs.dev/fhir/Questionnaire/q",
              "status": "completed",
              "item": [
                {
                  "linkId": "patient",
                  "item": [
                    { "linkId": "marital-text", "answer": [ { "valueString": "Married" } ] },
                    { "linkId": "mrn", "answer": [ { "valueString": "12345" } ] }
                  ]
                }
              ]
            }
            """,
          )
          .single()
      )

    val maritalStatus = patient.getValue("maritalStatus").jsonObject
    assertEquals("Married", maritalStatus.getValue("text").jsonPrimitive.content)
    assertEquals(
      "M",
      maritalStatus
        .getValue("coding")
        .jsonArray
        .single()
        .jsonObject
        .getValue("code")
        .jsonPrimitive
        .content,
    )
    val identifier = patient.getValue("identifier").jsonArray.single().jsonObject
    assertEquals("https://ohs.dev/mrn", identifier.getValue("system").jsonPrimitive.content)
    assertEquals("12345", identifier.getValue("value").jsonPrimitive.content)
  }

  @Test
  fun doesNotDuplicateProfileAlreadySetByDefinitionExtractValue() = runTest {
    val patient =
      resourceOf(
        extractEntries(
            questionnaireJson =
              """
            {
              "resourceType": "Questionnaire",
              "url": "https://ohs.dev/fhir/Questionnaire/q",
              "status": "active",
              "item": [
                {
                  "linkId": "patient",
                  "type": "group",
                  "extension": [
                    {
                      "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                      "extension": [
                        { "url": "definition", "valueCanonical": "$MY_PATIENT_PROFILE" }
                      ]
                    },
                    {
                      "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                      "extension": [
                        { "url": "definition", "valueUri": "$MY_PATIENT_PROFILE#Patient.meta.profile" },
                        { "url": "fixed-value", "valueCanonical": "$MY_PATIENT_PROFILE" }
                      ]
                    }
                  ],
                  "item": [
                    {
                      "linkId": "family",
                      "type": "string",
                      "definition": "$MY_PATIENT_PROFILE#Patient.name.family"
                    }
                  ]
                }
              ]
            }
            """,
            responseJson =
              """
            {
              "resourceType": "QuestionnaireResponse",
              "questionnaire": "https://ohs.dev/fhir/Questionnaire/q",
              "status": "completed",
              "item": [
                {
                  "linkId": "patient",
                  "item": [ { "linkId": "family", "answer": [ { "valueString": "Doe" } ] } ]
                }
              ]
            }
            """,
          )
          .single()
      )

    assertEquals(
      listOf(MY_PATIENT_PROFILE),
      patient.getValue("meta").jsonObject.getValue("profile").jsonArray.map {
        it.jsonPrimitive.content
      },
    )
  }

  @Test
  fun writesChildDefinitionOutsideParentGroupPathFromResourceRoot() = runTest {
    val patient =
      resourceOf(
        extractEntries(
            questionnaireJson =
              """
            {
              "resourceType": "Questionnaire",
              "url": "https://ohs.dev/fhir/Questionnaire/q",
              "status": "active",
              "item": [
                {
                  "linkId": "patient",
                  "type": "group",
                  "extension": [ $PATIENT_DEFINITION_EXTRACT ],
                  "item": [
                    {
                      "linkId": "name",
                      "type": "group",
                      "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name",
                      "item": [
                        {
                          "linkId": "family",
                          "type": "string",
                          "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
                        },
                        {
                          "linkId": "birthDate",
                          "type": "date",
                          "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.birthDate"
                        }
                      ]
                    }
                  ]
                }
              ]
            }
            """,
            responseJson =
              """
            {
              "resourceType": "QuestionnaireResponse",
              "questionnaire": "https://ohs.dev/fhir/Questionnaire/q",
              "status": "completed",
              "item": [
                {
                  "linkId": "patient",
                  "item": [
                    {
                      "linkId": "name",
                      "item": [
                        { "linkId": "family", "answer": [ { "valueString": "Doe" } ] },
                        { "linkId": "birthDate", "answer": [ { "valueDate": "1980-01-02" } ] }
                      ]
                    }
                  ]
                }
              ]
            }
            """,
          )
          .single()
      )

    assertEquals(
      "Doe",
      patient
        .getValue("name")
        .jsonArray
        .single()
        .jsonObject
        .getValue("family")
        .jsonPrimitive
        .content,
    )
    assertEquals("1980-01-02", patient.getValue("birthDate").jsonPrimitive.content)
  }

  @Test
  fun skipsMalformedDefinitionExtractAndDefinitionExtractValue() = runTest {
    val entries =
      extractEntries(
        questionnaireJson =
          """
        {
          "resourceType": "Questionnaire",
          "url": "https://ohs.dev/fhir/Questionnaire/q",
          "status": "active",
          "item": [
            {
              "linkId": "broken",
              "type": "group",
              "extension": [
                {
                  "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
                  "extension": [
                    { "url": "definition", "valueUri": "http://hl7.org/fhir/StructureDefinition/Patient" }
                  ]
                }
              ],
              "item": [
                {
                  "linkId": "broken-family",
                  "type": "string",
                  "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
                }
              ]
            },
            {
              "linkId": "patient",
              "type": "group",
              "extension": [
                $PATIENT_DEFINITION_EXTRACT,
                {
                  "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                  "extension": [ { "url": "fixed-value", "valueCode": "female" } ]
                },
                ${fixedDefinitionExtractValue("Patient#Patient.active", """"valueBoolean": true""")}
              ],
              "item": [
                {
                  "linkId": "family",
                  "type": "string",
                  "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
                }
              ]
            }
          ]
        }
        """,
        responseJson =
          """
        {
          "resourceType": "QuestionnaireResponse",
          "questionnaire": "https://ohs.dev/fhir/Questionnaire/q",
          "status": "completed",
          "item": [
            {
              "linkId": "broken",
              "item": [ { "linkId": "broken-family", "answer": [ { "valueString": "Broken" } ] } ]
            },
            {
              "linkId": "patient",
              "item": [ { "linkId": "family", "answer": [ { "valueString": "Doe" } ] } ]
            }
          ]
        }
        """,
      )

    // The malformed scope is skipped; the valid one is extracted without the malformed directive.
    val patient = resourceOf(entries.single())
    assertEquals(
      "Doe",
      patient
        .getValue("name")
        .jsonArray
        .single()
        .jsonObject
        .getValue("family")
        .jsonPrimitive
        .content,
    )
    assertEquals("true", patient.getValue("active").jsonPrimitive.content)
    assertTrue("gender" !in patient)
  }

  @Test
  fun failsWhenItemDefinitionHasNoElementPath() = runTest {
    val exception =
      assertFailsWith<DataExtractionException> {
        extractEntries(
          questionnaireJson =
            """
          {
            "resourceType": "Questionnaire",
            "url": "https://ohs.dev/fhir/Questionnaire/q",
            "status": "active",
            "item": [
              {
                "linkId": "patient",
                "type": "group",
                "extension": [ $PATIENT_DEFINITION_EXTRACT ],
                "item": [
                  {
                    "linkId": "family",
                    "type": "string",
                    "definition": "http://hl7.org/fhir/StructureDefinition/Patient"
                  }
                ]
              }
            ]
          }
          """,
          responseJson =
            """
          {
            "resourceType": "QuestionnaireResponse",
            "questionnaire": "https://ohs.dev/fhir/Questionnaire/q",
            "status": "completed",
            "item": [
              {
                "linkId": "patient",
                "item": [ { "linkId": "family", "answer": [ { "valueString": "Doe" } ] } ]
              }
            ]
          }
          """,
        )
      }
    assertTrue(exception.message.orEmpty().contains("'#'"), exception.message)
  }

  @Test
  fun itemLevelDefinitionExtractWithoutAnswersProducesNoResource() = runTest {
    val entries =
      extractEntries(
        patientQuestionnaire(items = familyItem()),
        response("""{ "linkId": "patient", "item": [ { "linkId": "family" } ] }"""),
      )

    assertTrue(entries.isEmpty())
  }

  @Test
  fun matchesVersionedAndUnversionedCanonicalsInDefinitionExtractAndItemDefinition() = runTest {
    val patient =
      resourceOf(
        extractEntries(
            patientQuestionnaire(
              definitionCanonical = "$CORE_PATIENT|4.0.1",
              items =
                """
                { "linkId": "family", "type": "string", "definition": "$CORE_PATIENT|4.0.1#Patient.name.family" },
                { "linkId": "birthDate", "type": "date", "definition": "$CORE_PATIENT#Patient.birthDate" }
                """,
            ),
            response(
              """
              {
                "linkId": "patient",
                "item": [
                  { "linkId": "family", "answer": [ { "valueString": "Doe" } ] },
                  { "linkId": "birthDate", "answer": [ { "valueDate": "1980-01-02" } ] }
                ]
              }
              """
            ),
          )
          .single()
      )

    assertEquals("Doe", familyOf(patient))
    assertEquals("1980-01-02", patient.getValue("birthDate").jsonPrimitive.content)
    // The core Patient StructureDefinition is not a profile, so no meta.profile is added.
    assertTrue("meta" !in patient)
  }

  @Test
  fun infersCustomProfileResourceTypeFromDefinitionExtractValueHint() = runTest {
    val patient =
      resourceOf(
        extractEntries(
            patientQuestionnaire(
              definitionCanonical = MY_PATIENT_PROFILE,
              extensions =
                """
                {
                  "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                  "extension": [
                    { "url": "definition", "valueUri": "$MY_PATIENT_PROFILE#Patient.active" },
                    { "url": "fixed-value", "valueBoolean": true }
                  ]
                }
                """,
              items = """{ "linkId": "note", "type": "string" }""",
            ),
            response(
              """{ "linkId": "patient", "item": [ { "linkId": "note", "answer": [ { "valueString": "x" } ] } ] }"""
            ),
          )
          .single()
      )

    assertEquals("Patient", patient.getValue("resourceType").jsonPrimitive.content)
    assertEquals("true", patient.getValue("active").jsonPrimitive.content)
    assertEquals(listOf(MY_PATIENT_PROFILE), profilesOf(patient))
  }

  @Test
  fun resolvesCustomProfileResourceTypeWithResolverWhenNoHintExists() = runTest {
    val result =
      DefinitionExtractionEngine.extractByDefinition(
        questionnaire =
          questionnaire(
            patientQuestionnaire(
              definitionCanonical = MY_PATIENT_PROFILE,
              items = """{ "linkId": "note", "type": "string" }""",
            )
          ),
        questionnaireResponse =
          questionnaireResponse(
            response(
              """{ "linkId": "patient", "item": [ { "linkId": "note", "answer": [ { "valueString": "x" } ] } ] }"""
            )
          ),
        resolveProfileResourceType = { canonical ->
          "Patient".takeIf { canonical == MY_PATIENT_PROFILE }
        },
      )

    val patient = resourceOf(bundleEntryObjects(result).single())
    assertEquals("Patient", patient.getValue("resourceType").jsonPrimitive.content)
    assertEquals(listOf(MY_PATIENT_PROFILE), profilesOf(patient))
  }

  @Test
  fun skipsResourceWithConflictingResourceTypeHints() = runTest {
    val entries =
      extractEntries(
        """
        {
          "resourceType": "Questionnaire",
          "url": "https://ohs.dev/fhir/Questionnaire/q",
          "status": "active",
          "item": [
            {
              "linkId": "conflict",
              "type": "group",
              "extension": [ ${definitionExtract(MY_PATIENT_PROFILE)} ],
              "item": [
                { "linkId": "a", "type": "string", "definition": "$MY_PATIENT_PROFILE#Patient.name.family" },
                { "linkId": "b", "type": "string", "definition": "$MY_PATIENT_PROFILE#Observation.status" }
              ]
            },
            {
              "linkId": "patient",
              "type": "group",
              "extension": [ $PATIENT_DEFINITION_EXTRACT ],
              "item": [ ${familyItem()} ]
            }
          ]
        }
        """,
        response(
          """
          {
            "linkId": "conflict",
            "item": [
              { "linkId": "a", "answer": [ { "valueString": "Conflict" } ] },
              { "linkId": "b", "answer": [ { "valueString": "final" } ] }
            ]
          },
          { "linkId": "patient", "item": [ { "linkId": "family", "answer": [ { "valueString": "Doe" } ] } ] }
          """
        ),
      )

    assertEquals(listOf("Doe"), entries.map { familyOf(resourceOf(it)) })
  }

  @Test
  fun usesPutWithResourceIdWhenIdIsPopulatedAndPostOtherwise() = runTest {
    val entries =
      extractEntries(
        """
        {
          "resourceType": "Questionnaire",
          "url": "https://ohs.dev/fhir/Questionnaire/q",
          "status": "active",
          "item": [
            {
              "linkId": "existing",
              "type": "group",
              "extension": [ $PATIENT_DEFINITION_EXTRACT ],
              "item": [
                { "linkId": "id", "type": "string", "definition": "$CORE_PATIENT#Patient.id" },
                { "linkId": "existing-family", "type": "string", "definition": "$CORE_PATIENT#Patient.name.family" }
              ]
            },
            {
              "linkId": "new",
              "type": "group",
              "extension": [ $PATIENT_DEFINITION_EXTRACT ],
              "item": [
                { "linkId": "new-family", "type": "string", "definition": "$CORE_PATIENT#Patient.name.family" }
              ]
            }
          ]
        }
        """,
        response(
          """
          {
            "linkId": "existing",
            "item": [
              { "linkId": "id", "answer": [ { "valueString": "p1" } ] },
              { "linkId": "existing-family", "answer": [ { "valueString": "Existing" } ] }
            ]
          },
          { "linkId": "new", "item": [ { "linkId": "new-family", "answer": [ { "valueString": "New" } ] } ] }
          """
        ),
      )

    assertEquals(
      listOf("PUT" to "Patient/p1", "POST" to "Patient"),
      entries.map {
        val request = it.getValue("request").jsonObject
        request.getValue("method").jsonPrimitive.content to
          request.getValue("url").jsonPrimitive.content
      },
    )
    assertEquals("p1", resourceOf(entries.first()).getValue("id").jsonPrimitive.content)
  }

  @Test
  fun evaluatesConditionalRequestFields() = runTest {
    val request =
      extractEntries(
          patientQuestionnaire(
            definitionExtractExtras =
              """
              { "url": "ifNoneMatch", "valueString": "'*'" },
              { "url": "ifModifiedSince", "valueString": "'2026-01-02T03:04:05Z'" },
              { "url": "ifMatch", "valueString": "'W/1'" },
              { "url": "ifNoneExist", "valueString": "'family=' + item.where(linkId = 'family').answer.value.first()" }
              """,
            items = familyItem(),
          ),
          response(
            """{ "linkId": "patient", "item": [ { "linkId": "family", "answer": [ { "valueString": "Doe" } ] } ] }"""
          ),
        )
        .single()
        .getValue("request")
        .jsonObject

    assertEquals("*", request.getValue("ifNoneMatch").jsonPrimitive.content)
    assertEquals("2026-01-02T03:04:05Z", request.getValue("ifModifiedSince").jsonPrimitive.content)
    assertEquals("W/1", request.getValue("ifMatch").jsonPrimitive.content)
    assertEquals("family=Doe", request.getValue("ifNoneExist").jsonPrimitive.content)
  }

  @Test
  fun skipsDefinitionExtractValueWhoseExpressionIsEmpty() = runTest {
    val patient =
      resourceOf(
        extractEntries(
            patientQuestionnaire(
              extensions =
                definitionExtractValue(
                  "Patient#Patient.gender",
                  "item.where(linkId = 'missing').answer.value",
                ),
              items = familyItem(),
            ),
            response(
              """{ "linkId": "patient", "item": [ { "linkId": "family", "answer": [ { "valueString": "Doe" } ] } ] }"""
            ),
          )
          .single()
      )

    assertEquals("Doe", familyOf(patient))
    assertTrue("gender" !in patient)
  }

  @Test
  fun skipsDefinitionExtractValueWithNonFhirPathExpression() = runTest {
    val patient =
      resourceOf(
        extractEntries(
            patientQuestionnaire(
              extensions =
                """
                {
                  "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
                  "extension": [
                    { "url": "definition", "valueUri": "$CORE_PATIENT#Patient.gender" },
                    {
                      "url": "expression",
                      "valueExpression": { "language": "text/cql", "expression": "'female'" }
                    }
                  ]
                }
                """,
              items = familyItem(),
            ),
            response(
              """{ "linkId": "patient", "item": [ { "linkId": "family", "answer": [ { "valueString": "Doe" } ] } ] }"""
            ),
          )
          .single()
      )

    assertEquals("Doe", familyOf(patient))
    assertTrue("gender" !in patient)
  }

  @Test
  fun resolvesChoiceTypesFromAnswerExplicitPathAndTypeSlice() = runTest {
    val observations =
      extractEntries(
          """
          {
            "resourceType": "Questionnaire",
            "url": "https://ohs.dev/fhir/Questionnaire/q",
            "status": "active",
            "item": [
              ${observationGroup("inferred", "Observation.value[x]", "string")},
              ${observationGroup("explicit", "Observation.valueQuantity", "quantity")},
              ${observationGroup("slice", "Observation.value[x]:valueQuantity", "quantity")}
            ]
          }
          """,
          response(
            """
            { "linkId": "inferred", "item": [ { "linkId": "inferred-value", "answer": [ { "valueString": "high" } ] } ] },
            {
              "linkId": "explicit",
              "item": [ { "linkId": "explicit-value", "answer": [ { "valueQuantity": { "value": 72, "unit": "kg" } } ] } ]
            },
            {
              "linkId": "slice",
              "item": [ { "linkId": "slice-value", "answer": [ { "valueQuantity": { "value": 180, "unit": "cm" } } ] } ]
            }
            """
          ),
        )
        .map(::resourceOf)

    assertEquals(3, observations.size)
    assertEquals("high", observations[0].getValue("valueString").jsonPrimitive.content)
    assertEquals(
      listOf("72" to "kg", "180" to "cm"),
      observations.drop(1).map {
        val quantity = it.getValue("valueQuantity").jsonObject
        quantity.getValue("value").jsonPrimitive.content to
          quantity.getValue("unit").jsonPrimitive.content
      },
    )
  }

  @Test
  fun convertsCodingToCodeAndStringToReference() = runTest {
    val observation =
      resourceOf(
        extractEntries(
            """
            {
              "resourceType": "Questionnaire",
              "url": "https://ohs.dev/fhir/Questionnaire/q",
              "status": "active",
              "item": [
                {
                  "linkId": "observation",
                  "type": "group",
                  "extension": [
                    ${definitionExtract("$CORE_STRUCTURE_DEFINITION/Observation")},
                    ${definitionExtractValue("Observation#Observation.code.text", "'Status'")}
                  ],
                  "item": [
                    { "linkId": "status", "type": "choice", "definition": "$CORE_STRUCTURE_DEFINITION/Observation#Observation.status" },
                    { "linkId": "subject", "type": "string", "definition": "$CORE_STRUCTURE_DEFINITION/Observation#Observation.subject" }
                  ]
                }
              ]
            }
            """,
            response(
              """
              {
                "linkId": "observation",
                "item": [
                  { "linkId": "status", "answer": [ { "valueCoding": { "system": "http://hl7.org/fhir/observation-status", "code": "final" } } ] },
                  { "linkId": "subject", "answer": [ { "valueString": "Patient/p1" } ] }
                ]
              }
              """
            ),
          )
          .single()
      )

    assertEquals("final", observation.getValue("status").jsonPrimitive.content)
    assertEquals(
      "Patient/p1",
      observation.getValue("subject").jsonObject.getValue("reference").jsonPrimitive.content,
    )
  }

  @Test
  fun writesSlicedElementToTheBaseElement() = runTest {
    val patient =
      resourceOf(
        extractEntries(
            patientQuestionnaire(
              items =
                """{ "linkId": "mrn", "type": "string", "definition": "$CORE_PATIENT#Patient.identifier:mrn.value" }"""
            ),
            response(
              """{ "linkId": "patient", "item": [ { "linkId": "mrn", "answer": [ { "valueString": "12345" } ] } ] }"""
            ),
          )
          .single()
      )

    assertEquals(
      "12345",
      patient
        .getValue("identifier")
        .jsonArray
        .single()
        .jsonObject
        .getValue("value")
        .jsonPrimitive
        .content,
    )
  }

  @Test
  fun skipsResourceWithExtensionSlice() = runTest {
    // Unsupported: the extension url is defined by the profile's slice, which is not read, so the
    // extension has no url and the resource is skipped.
    val entries =
      extractEntries(
        patientQuestionnaire(
          items =
            """{ "linkId": "birth-place", "type": "string", "definition": "$CORE_PATIENT#Patient.extension:birthPlace.valueAddress.city" }"""
        ),
        response(
          """{ "linkId": "patient", "item": [ { "linkId": "birth-place", "answer": [ { "valueString": "Nairobi" } ] } ] }"""
        ),
      )

    assertTrue(entries.isEmpty())
  }

  @Test
  fun evaluatesContextAndQuestionnaireVariables() = runTest {
    val patient =
      resourceOf(
        extractEntries(
            patientQuestionnaire(
              extensions =
                """
                ${definitionExtractValue("Patient#Patient.name.given", "%context.item.where(linkId = 'family').answer.value.first() + '-given'")},
                ${definitionExtractValue("Patient#Patient.identifier.system", "%questionnaire.url")}
                """,
              items = familyItem(),
            ),
            response(
              """{ "linkId": "patient", "item": [ { "linkId": "family", "answer": [ { "valueString": "Doe" } ] } ] }"""
            ),
          )
          .single()
      )

    val name = patient.getValue("name").jsonArray.single().jsonObject
    assertEquals("Doe", name.getValue("family").jsonPrimitive.content)
    assertEquals(
      listOf("Doe-given"),
      name.getValue("given").jsonArray.map { it.jsonPrimitive.content },
    )
    assertEquals(
      "https://ohs.dev/fhir/Questionnaire/q",
      patient
        .getValue("identifier")
        .jsonArray
        .single()
        .jsonObject
        .getValue("system")
        .jsonPrimitive
        .content,
    )
  }

  @Test
  fun writesBackboneGroupNestedInBackboneGroup() = runTest {
    val patient =
      resourceOf(
        extractEntries(
            patientQuestionnaire(
              items =
                """
                {
                  "linkId": "contact",
                  "type": "group",
                  "repeats": true,
                  "definition": "$CORE_PATIENT#Patient.contact",
                  "item": [
                    {
                      "linkId": "contact-name",
                      "type": "group",
                      "definition": "$CORE_PATIENT#Patient.contact.name",
                      "item": [
                        { "linkId": "contact-family", "type": "string", "definition": "$CORE_PATIENT#Patient.contact.name.family" },
                        { "linkId": "contact-given", "type": "string", "definition": "$CORE_PATIENT#Patient.contact.name.given" }
                      ]
                    }
                  ]
                }
                """
            ),
            response(
              """
              {
                "linkId": "patient",
                "item": [
                  {
                    "linkId": "contact",
                    "item": [
                      {
                        "linkId": "contact-name",
                        "item": [
                          { "linkId": "contact-family", "answer": [ { "valueString": "Mother" } ] },
                          { "linkId": "contact-given", "answer": [ { "valueString": "Mary" } ] }
                        ]
                      }
                    ]
                  },
                  {
                    "linkId": "contact",
                    "item": [
                      {
                        "linkId": "contact-name",
                        "item": [ { "linkId": "contact-family", "answer": [ { "valueString": "Father" } ] } ]
                      }
                    ]
                  }
                ]
              }
              """
            ),
          )
          .single()
      )

    val contactNames =
      patient.getValue("contact").jsonArray.map { it.jsonObject.getValue("name").jsonObject }
    assertEquals(
      listOf("Mother", "Father"),
      contactNames.map { it.getValue("family").jsonPrimitive.content },
    )
    assertEquals(
      listOf("Mary"),
      contactNames.first().getValue("given").jsonArray.map { it.jsonPrimitive.content },
    )
    assertTrue("given" !in contactNames.last())
  }

  @Test
  fun rejectsResponseForDifferentQuestionnaireUrl() = runTest {
    assertFailsWith<DataExtractionException> {
      DefinitionExtractionEngine.extractByDefinition(
        questionnaire = familyNameQuestionnaire(version = null),
        questionnaireResponse =
          familyNameResponse(questionnaireCanonical = "https://ohs.dev/fhir/Questionnaire/other"),
      )
    }
  }

  /**
   * A Questionnaire with one `patient` group that starts a `definitionExtract` for
   * [definitionCanonical], with [extensions] added to the group and [items] as its children.
   */
  private fun patientQuestionnaire(
    items: String = familyItem(),
    definitionCanonical: String = CORE_PATIENT,
    definitionExtractExtras: String = "",
    extensions: String = "",
  ): String =
    """
    {
      "resourceType": "Questionnaire",
      "url": "https://ohs.dev/fhir/Questionnaire/q",
      "status": "active",
      "item": [
        {
          "linkId": "patient",
          "type": "group",
          "extension": [
            ${definitionExtract(definitionCanonical, definitionExtractExtras)}
            ${if (extensions.isBlank()) "" else ", $extensions"}
          ],
          "item": [ $items ]
        }
      ]
    }
    """

  private fun familyItem(): String =
    """{ "linkId": "family", "type": "string", "definition": "$CORE_PATIENT#Patient.name.family" }"""

  /** A Questionnaire item group extracting an Observation whose [path] is set from one answer. */
  private fun observationGroup(linkId: String, path: String, type: String): String =
    """
    {
      "linkId": "$linkId",
      "type": "group",
      "extension": [
        ${definitionExtract("$CORE_STRUCTURE_DEFINITION/Observation")},
        ${definitionExtractValue("Observation#Observation.status", "'final'")},
        ${definitionExtractValue("Observation#Observation.code.text", "'$linkId'")}
      ],
      "item": [
        {
          "linkId": "$linkId-value",
          "type": "$type",
          "definition": "$CORE_STRUCTURE_DEFINITION/Observation#$path"
        }
      ]
    }
    """

  private fun definitionExtract(canonical: String, extras: String = ""): String =
    """
    {
      "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
      "extension": [
        { "url": "definition", "valueCanonical": "$canonical" }
        ${if (extras.isBlank()) "" else ", $extras"}
      ]
    }
    """

  /** A QuestionnaireResponse for `https://ohs.dev/fhir/Questionnaire/q` with top-level [items]. */
  private fun response(items: String): String =
    """
    {
      "resourceType": "QuestionnaireResponse",
      "questionnaire": "https://ohs.dev/fhir/Questionnaire/q",
      "status": "completed",
      "item": [ $items ]
    }
    """

  private fun familyOf(resource: JsonObject): String =
    resource.getValue("name").jsonArray.single().jsonObject.getValue("family").jsonPrimitive.content

  private fun profilesOf(resource: JsonObject): List<String> =
    resource.getValue("meta").jsonObject.getValue("profile").jsonArray.map {
      it.jsonPrimitive.content
    }

  private suspend fun extractEntries(
    questionnaireJson: String,
    responseJson: String,
  ): List<JsonObject> =
    bundleEntryObjects(
      DefinitionExtractionEngine.extractByDefinition(
        questionnaire = questionnaire(questionnaireJson),
        questionnaireResponse = questionnaireResponse(responseJson),
      )
    )

  private fun familyNameQuestionnaire(version: String?): Questionnaire =
    questionnaire(
      """
      {
        "resourceType": "Questionnaire",
        "url": "https://ohs.dev/fhir/Questionnaire/q",
        ${version?.let { "\"version\": \"$it\"," }.orEmpty()}
        "status": "active",
        "item": [
          {
            "linkId": "patient",
            "type": "group",
            "extension": [ $PATIENT_DEFINITION_EXTRACT ],
            "item": [
              {
                "linkId": "family",
                "type": "string",
                "definition": "http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family"
              }
            ]
          }
        ]
      }
      """
    )

  private fun familyNameResponse(questionnaireCanonical: String): QuestionnaireResponse =
    questionnaireResponse(
      """
      {
        "resourceType": "QuestionnaireResponse",
        "questionnaire": "$questionnaireCanonical",
        "status": "completed",
        "item": [
          {
            "linkId": "patient",
            "item": [ { "linkId": "family", "answer": [ { "valueString": "Doe" } ] } ]
          }
        ]
      }
      """
    )

  /** A `definitionExtractValue` extension for core [elementPath] set from [expression]. */
  private fun definitionExtractValue(elementPath: String, expression: String): String =
    """
    {
      "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
      "extension": [
        { "url": "definition", "valueUri": "http://hl7.org/fhir/StructureDefinition/$elementPath" },
        {
          "url": "expression",
          "valueExpression": { "language": "text/fhirpath", "expression": "$expression" }
        }
      ]
    }
    """

  /** A `definitionExtractValue` extension for core [elementPath] set to the fixed [valueJson]. */
  private fun fixedDefinitionExtractValue(elementPath: String, valueJson: String): String =
    """
    {
      "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue",
      "extension": [
        { "url": "definition", "valueUri": "http://hl7.org/fhir/StructureDefinition/$elementPath" },
        { "url": "fixed-value", $valueJson }
      ]
    }
    """

  private fun fullUrlOf(entry: JsonObject): String = entry.getValue("fullUrl").jsonPrimitive.content

  private fun subjectReferenceOf(entry: JsonObject): String =
    resourceOf(entry).getValue("subject").jsonObject.getValue("reference").jsonPrimitive.content

  private fun assertUrnUuid(value: String) {
    assertTrue(
      Regex("^urn:uuid:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        .matches(value),
      "Expected a urn:uuid fullUrl but was '$value'",
    )
  }

  private fun questionnaire(jsonString: String): Questionnaire =
    json.decodeFromString<Questionnaire>(jsonString.trimIndent())

  private fun questionnaireResponse(jsonString: String): QuestionnaireResponse =
    json.decodeFromString<QuestionnaireResponse>(jsonString.trimIndent())

  private fun bundleEntryObjects(result: Bundle): List<JsonObject> =
    json
      .parseToJsonElement(json.encodeToString(result))
      .jsonObject["entry"]
      ?.jsonArray
      .orEmpty()
      .map { entry -> entry.jsonObject }

  private fun resourceType(entry: JsonObject): String =
    resourceOf(entry).getValue("resourceType").jsonPrimitive.content

  private fun resourceOf(entry: JsonObject): JsonObject = entry.getValue("resource").jsonObject

  private companion object {
    const val CORE_STRUCTURE_DEFINITION = "http://hl7.org/fhir/StructureDefinition"
    const val CORE_PATIENT = "$CORE_STRUCTURE_DEFINITION/Patient"
    const val MY_PATIENT_PROFILE = "https://ohs.dev/fhir/StructureDefinition/MyPatient"

    const val PATIENT_DEFINITION_EXTRACT =
      """
      {
        "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract",
        "extension": [
          { "url": "definition", "valueCanonical": "http://hl7.org/fhir/StructureDefinition/Patient" }
        ]
      }
      """
  }
}
