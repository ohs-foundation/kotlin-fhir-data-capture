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
import kotlin.test.assertTrue

/** Which `definitionExtract` scopes create resources, and which items each scope walks. */
class DefinitionExtractionScopeTest {
  @Test
  fun extractsEachRepeatedGroupInstanceAsSeparateListElement() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                group(
                  "name",
                  definition = core("Patient.name"),
                  repeats = true,
                  items =
                    "${question("given", definition = core("Patient.name.given"))}, ${familyQuestion()}",
                )
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              responseGroup(
                "name",
                answered("given", string("Jane")),
                answered("family", string("Doe")),
              ),
              responseGroup(
                "name",
                answered("given", string("Janie")),
                answered("family", string("Smith")),
              ),
            )
          ),
        )
        .singleResource<Patient>()

    // Each repetition's answers land on its own HumanName rather than being merged.
    assertEquals(
      listOf(listOf("Jane") to "Doe", listOf("Janie") to "Smith"),
      patient.name.map { name -> name.given.map { it.value } to name.family?.value },
    )
  }

  @Test
  fun doesNotWriteNestedSameCanonicalScopeIntoParentResource() {
    val bundle =
      extract(
        questionnaireJson(
          group(
            "mother",
            extensions = definitionExtract(CORE_PATIENT),
            items =
              """
              ${familyQuestion("mother-family")},
              ${group(
              "child",
              repeats = true,
              extensions = definitionExtract(CORE_PATIENT),
              items = familyQuestion("child-family"),
            )}
              """,
          )
        ),
        responseJson(
          responseGroup(
            "mother",
            answered("mother-family", string("Mother")),
            responseGroup("child", answered("child-family", string("ChildA"))),
            responseGroup("child", answered("child-family", string("ChildB"))),
          )
        ),
      )

    assertEquals(
      listOf(listOf("Mother"), listOf("ChildA"), listOf("ChildB")),
      bundle.resources<Patient>().map { it.name.families },
    )
  }

  @Test
  fun itemLevelDefinitionExtractWithoutAnswersProducesNoResource() {
    val bundle =
      extract(
        questionnaireJson(patientGroup()),
        responseJson(responseGroup("patient", """{ "linkId": "family" }""")),
      )

    assertTrue(bundle.entry.isEmpty())
  }

  @Test
  fun writesChildDefinitionOutsideParentGroupPathFromResourceRoot() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                group(
                  "name",
                  definition = core("Patient.name"),
                  items =
                    "${familyQuestion()}, ${question("birthDate", "date", core("Patient.birthDate"))}",
                )
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              responseGroup(
                "name",
                answered("family", string("Doe")),
                answered("birthDate", "\"valueDate\": \"1980-01-02\""),
              ),
            )
          ),
        )
        .singleResource<Patient>()

    assertEquals(listOf("Doe"), patient.name.families)
    assertEquals("1980-01-02", patient.birthDate?.value.toString())
  }

  @Test
  fun writesBackboneGroupNestedInBackboneGroup() {
    val contactName =
      group(
        "contact-name",
        definition = core("Patient.contact.name"),
        items =
          """
          ${question("contact-family", definition = core("Patient.contact.name.family"))},
          ${question("contact-given", definition = core("Patient.contact.name.given"))}
          """,
      )
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                group("contact", contactName, definition = core("Patient.contact"), repeats = true)
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              responseGroup(
                "contact",
                responseGroup(
                  "contact-name",
                  answered("contact-family", string("Mother")),
                  answered("contact-given", string("Mary")),
                ),
              ),
              responseGroup(
                "contact",
                responseGroup("contact-name", answered("contact-family", string("Father"))),
              ),
            )
          ),
        )
        .singleResource<Patient>()

    assertEquals(
      listOf("Mother" to listOf("Mary"), "Father" to emptyList()),
      patient.contact.map { contact ->
        contact.name?.family?.value to contact.name?.given.orEmpty().map { it.value }
      },
    )
  }

  @Test
  fun skipsMalformedDefinitionExtractAndDefinitionExtractValue() {
    val sdc = "http://hl7.org/fhir/uv/sdc/StructureDefinition"
    // `definition` must be a valueCanonical, and a definitionExtractValue needs a definition.
    val malformedDefinitionExtract =
      """
      {
        "url": "$sdc/sdc-questionnaire-definitionExtract",
        "extension": [ { "url": "definition", "valueUri": "$CORE_PATIENT" } ]
      }
      """
    val malformedDefinitionExtractValue =
      """
      {
        "url": "$sdc/sdc-questionnaire-definitionExtractValue",
        "extension": [ { "url": "fixed-value", "valueCode": "female" } ]
      }
      """
    val bundle =
      extract(
        questionnaireJson(
          """
          ${group("broken", familyQuestion("broken-family"), extensions = malformedDefinitionExtract)},
          ${patientGroup(
            extensions =
            """
              $malformedDefinitionExtractValue,
              ${fixedDefinitionExtractValue(core("Patient.active"), "\"valueBoolean\": true")}
              """
          )}
          """
        ),
        responseJson(
          """
          ${responseGroup("broken", answered("broken-family", string("Broken")))},
          ${responseGroup("patient", answered("family", string("Doe")))}
          """
        ),
      )

    // The malformed scope is skipped; the valid one is extracted without the malformed directive.
    val patient = bundle.singleResource<Patient>()
    assertEquals(listOf("Doe"), patient.name.families)
    assertEquals(true, patient.active?.value)
    assertNull(patient.gender)
  }
}
