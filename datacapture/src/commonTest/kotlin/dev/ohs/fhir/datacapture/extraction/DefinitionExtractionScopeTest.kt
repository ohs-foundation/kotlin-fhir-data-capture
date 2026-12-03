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
  fun createsListElementPerItemAndValueOutsideGroupMappedToThatElement() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              extensions =
                fixedDefinitionExtractValue(
                  core("Patient.identifier.system"),
                  "\"valueUri\": \"https://ohs.dev/mrn\"",
                ),
              items =
                """
                ${question("mrn", definition = core("Patient.identifier.value"))},
                ${question("nid", definition = core("Patient.identifier.value"))}
                """,
            )
          ),
          responseJson(
            responseGroup("patient", answered("mrn", string("123")), answered("nid", string("456")))
          ),
        )
        .singleResource<Patient>()

    // SDC mapping table: each item or value under the resource creates its own Identifier; only a
    // group mapped to `Patient.identifier` collects values into one.
    assertEquals(
      listOf("https://ohs.dev/mrn" to null, null to "123", null to "456"),
      patient.identifier.map { it.system?.value to it.value?.value },
    )
  }

  @Test
  fun repeatsListElementForEachAnswerToSingleValueElementBelowIt() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                question(
                  "mrn",
                  definition = core("Patient.identifier.value"),
                  repeats = true,
                  extensions =
                    fixedDefinitionExtractValue(
                      core("Patient.identifier.system"),
                      "\"valueUri\": \"https://ohs.dev/mrn\"",
                    ),
                )
            )
          ),
          responseJson(responseGroup("patient", answered("mrn", string("123"), string("456")))),
        )
        .singleResource<Patient>()

    // SDC: for a repeating item, the last list element on the path repeats, here the Identifier.
    assertEquals(
      listOf("https://ohs.dev/mrn" to "123", "https://ohs.dev/mrn" to "456"),
      patient.identifier.map { it.system?.value to it.value?.value },
    )
  }

  @Test
  fun omitsElementOfGroupWhoseAnswersBelongToAnotherResource() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                """
                ${familyQuestion()},
                ${group(
              "contact",
              definition = core("Patient.contact"),
              items = question("contact-name", definition = core("RelatedPerson.name.text")),
            )}
                """
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              answered("family", string("Doe")),
              responseGroup("contact", answered("contact-name", string("Jane"))),
            )
          ),
        )
        .singleResource<Patient>()

    // FHIR elements must have content, so the group's empty Patient.contact is left out.
    assertTrue(patient.contact.isEmpty())
  }

  @Test
  fun skipsAnswerWithoutValue() {
    val dataAbsent =
      """
      "_valueString": {
        "extension": [
          { "url": "http://hl7.org/fhir/StructureDefinition/data-absent-reason", "valueCode": "asked-declined" }
        ]
      }
      """
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                """
                ${familyQuestion()},
                ${question("given", definition = core("Patient.identifier.value"), repeats = true)}
                """
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              answered("family", string("Doe")),
              answered("given", dataAbsent),
            )
          ),
        )
        .singleResource<Patient>()

    // An answer with only an extension has no value to write, and must not drop the Patient.
    assertEquals(listOf("Doe"), patient.name.families)
    assertTrue(patient.identifier.isEmpty())
  }

  @Test
  fun writesChildOfQuestionIntoTheQuestionsListElement() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                question(
                  "mrn",
                  definition = core("Patient.identifier.value"),
                  items = question("mrn-type", definition = core("Patient.identifier.type.text")),
                )
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              answeredWithItems("mrn", string("123"), answered("mrn-type", string("MRN"))),
            )
          ),
        )
        .singleResource<Patient>()

    // SDC mapping table: the child's type goes into the Identifier that holds the parent's value.
    assertEquals(
      listOf("123" to "MRN"),
      patient.identifier.map { it.value?.value to it.type?.text?.value },
    )
  }

  @Test
  fun createsListElementPerItemInEachRepetitionOfGroupWithoutDefinition() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                group(
                  "names",
                  repeats = true,
                  items =
                    "${familyQuestion()}, ${question("given", definition = core("Patient.name.given"))}",
                )
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              responseGroup(
                "names",
                answered("family", string("Smith")),
                answered("given", string("John")),
              ),
              responseGroup(
                "names",
                answered("family", string("Doe")),
                answered("given", string("Jane")),
              ),
            )
          ),
        )
        .singleResource<Patient>()

    // Without a group mapped to `Patient.name`, no answers share a HumanName, and none is lost.
    assertEquals(
      listOf(
        "Smith" to emptyList(),
        null to listOf("John"),
        "Doe" to emptyList(),
        null to listOf("Jane"),
      ),
      patient.name.map { name -> name.family?.value to name.given.map { it.value } },
    )
  }

  @Test
  fun extractsEachInstanceOfRepeatedGroupNestedUnderAnswer() {
    val patient =
      extract(
          questionnaireJson(
            patientGroup(
              items =
                question(
                  "hasAliases",
                  type = "boolean",
                  items =
                    group(
                      "alias",
                      definition = core("Patient.name"),
                      repeats = true,
                      items = question("text", definition = core("Patient.name.text")),
                    ),
                )
            )
          ),
          responseJson(
            responseGroup(
              "patient",
              answeredWithItems(
                "hasAliases",
                "\"valueBoolean\": true",
                responseGroup("alias", answered("text", string("Ann"))),
                responseGroup("alias", answered("text", string("Bea"))),
              ),
            )
          ),
        )
        .singleResource<Patient>()

    assertEquals(listOf("Ann", "Bea"), patient.name.map { it.text?.value })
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
  fun rootDefinitionExtractWithoutAnswersStillProducesResource() {
    val patient =
      extract(
          questionnaireJson(
            familyQuestion(),
            extensions =
              "${definitionExtract(CORE_PATIENT)}, ${fixedDefinitionExtractValue(core("Patient.active"), "\"valueBoolean\": true")}",
          ),
          responseJson("""{ "linkId": "family" }"""),
        )
        .singleResource<Patient>()

    // SDC: a root resource is always extracted, and root values always apply.
    assertEquals(true, patient.active?.value)
    assertTrue(patient.name.isEmpty())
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
