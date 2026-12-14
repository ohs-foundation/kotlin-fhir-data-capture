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

import dev.ohs.fhir.model.r4.Patient
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The parent/child rows of the SDC definition-based extraction mapping table
 * (https://hl7.org/fhir/uv/sdc/STU4/extraction.html#definition-extract), and the same rules applied
 * across more than one list level.
 */
class DefinitionExtractionMappingTableTest {
  @Test
  fun groupCreatesElementAndChildItemsSetItsProperties() {
    // Patient > Patient.name (group) > Patient.name.text (value item).
    val patient =
      extractPatient(
        items =
          group(
            "name",
            definition = core("Patient.name"),
            items =
              "${question("text", definition = core("Patient.name.text"))}, ${familyQuestion()}",
          ),
        response =
          responseGroup(
            "name",
            answered("text", string("Jane Doe")),
            answered("family", string("Doe")),
          ),
      )

    assertEquals(
      listOf("Jane Doe" to "Doe"),
      patient.name.map { it.text?.value to it.family?.value },
    )
  }

  @Test
  fun valueItemAndExtractValueBelowResourceEachCreateListElement() {
    // Patient > Patient.name.text and Patient > Patient.identifier.value (value item/extractValue).
    val patient =
      extractPatient(
        extensions =
          """
          ${definitionExtractValue(core("Patient.name.text"), "'Fixed'")},
          ${definitionExtractValue(core("Patient.identifier.value"), "'000'")}
          """,
        items =
          """
          ${question("text", definition = core("Patient.name.text"))},
          ${question("mrn", definition = core("Patient.identifier.value"))},
          ${question("nid", definition = core("Patient.identifier.value"))}
          """,
        response =
          """
          ${answered("text", string("Jane Doe"))},
          ${answered("mrn", string("123"))},
          ${answered("nid", string("456"))}
          """,
      )

    assertEquals(listOf("Fixed", "Jane Doe"), patient.name.map { it.text?.value })
    assertEquals(listOf("000", "123", "456"), patient.identifier.map { it.value?.value })
  }

  @Test
  fun extensionGroupCollectsValueAndUrl() {
    // Patient > Patient.extension (group) > Patient.extension.value (value item) and
    // Patient.extension.url (value item/extractValue).
    val patient =
      extractPatient(
        items =
          """
          ${group(
          "by-item",
          definition = core("Patient.extension"),
          items =
          """
              ${question("item-url", definition = core("Patient.extension.url"))},
              ${question("item-value", definition = core("Patient.extension.value"))}
              """,
        )},
          ${group(
          "by-value",
          definition = core("Patient.extension"),
          extensions = definitionExtractValue(core("Patient.extension.url"), "'https://ohs.dev/b'"),
          items = question("value", definition = core("Patient.extension.value")),
        )}
          """,
        response =
          """
          ${responseGroup("by-item", answered("item-url", string("https://ohs.dev/a")), answered("item-value", string("A")))},
          ${responseGroup("by-value", answered("value", string("B")))}
          """,
      )

    assertEquals(
      listOf("https://ohs.dev/a" to "A", "https://ohs.dev/b" to "B"),
      patient.extension.map { it.url to it.`value`?.asString()?.value?.value },
    )
  }

  @Test
  fun valueItemSharesItsListElementWithChildItemAndOwnExtractValue() {
    // Patient.extension.value (value item) > Patient.extension.url, and Patient.identifier.value
    // (value item) > Patient.identifier.type.text (value item/extractValue): the common ancestor.
    val patient =
      extractPatient(
        items =
          """
          ${question(
          "ext-item",
          definition = core("Patient.extension.value"),
          items = question("ext-url", definition = core("Patient.extension.url")),
        )},
          ${question(
          "ext-value",
          definition = core("Patient.extension.value"),
          extensions = definitionExtractValue(core("Patient.extension.url"), "'https://ohs.dev/b'"),
        )},
          ${question(
          "mrn",
          definition = core("Patient.identifier.value"),
          items = question("mrn-type", definition = core("Patient.identifier.type.text")),
        )},
          ${question(
          "nid",
          definition = core("Patient.identifier.value"),
          extensions = definitionExtractValue(core("Patient.identifier.type.text"), "'NID'"),
        )}
          """,
        response =
          """
          ${answeredWithItems("ext-item", string("A"), answered("ext-url", string("https://ohs.dev/a")))},
          ${answered("ext-value", string("B"))},
          ${answeredWithItems("mrn", string("123"), answered("mrn-type", string("MRN")))},
          ${answered("nid", string("456"))}
          """,
      )

    assertEquals(
      listOf("https://ohs.dev/a" to "A", "https://ohs.dev/b" to "B"),
      patient.extension.map { it.url to it.`value`?.asString()?.value?.value },
    )
    assertEquals(
      listOf("123" to "MRN", "456" to "NID"),
      patient.identifier.map { it.value?.value to it.type?.text?.value },
    )
  }

  @Test
  fun extractValuesOfOneItemShareListElement() {
    val patient =
      extractPatient(
        extensions =
          """
          ${definitionExtractValue(core("Patient.identifier.type.text"), "'MRN'")},
          ${fixedDefinitionExtractValue(core("Patient.identifier.system"), "\"valueUri\": \"https://ohs.dev/mrn\"")},
          ${definitionExtractValue(core("Patient.identifier.value"), "item.where(linkId = 'mrn').answer.value")}
          """,
        items = question("mrn"),
        response = answered("mrn", string("123")),
      )

    val identifier = patient.identifier.single()
    assertEquals(
      listOf("MRN", "https://ohs.dev/mrn", "123"),
      listOf(identifier.type?.text?.value, identifier.system?.value, identifier.value?.value),
    )
  }

  @Test
  fun repeatingQuestionRepeatsOnlyTheLastListElementOnItsPath() {
    val patient =
      extractPatient(
        items =
          question("phone", definition = core("Patient.contact.telecom.value"), repeats = true),
        response = answered("phone", string("111"), string("222"), string("333")),
      )

    assertEquals(
      listOf(listOf("111", "222", "333")),
      patient.contact.map { contact -> contact.telecom.map { it.`value`?.value } },
    )
  }

  @Test
  fun childOutsideParentGroupPathUsesNearestAncestorElement() {
    val nameGroup =
      group(
        "contact-name",
        definition = core("Patient.contact.name"),
        items =
          """
          ${question("contact-family", definition = core("Patient.contact.name.family"))},
          ${question("contact-gender", definition = core("Patient.contact.gender"))}
          """,
      )
    val nameResponse =
      responseGroup(
        "contact-name",
        answered("contact-family", string("Roe")),
        answered("contact-gender", string("female")),
      )
    val patient =
      extractPatient(
        items =
          """
          ${group("contact", nameGroup, definition = core("Patient.contact"))},
          $nameGroup
          """,
        response = "${responseGroup("contact", nameResponse)}, $nameResponse",
      )

    // With and without a group mapped to `Patient.contact`, the gender joins the name's contact.
    assertEquals(
      listOf("Roe" to "female", "Roe" to "female"),
      patient.contact.map { it.name?.family?.value to it.gender?.value?.code },
    )
  }

  /** Extracts a Patient from a `patient` group with [extensions] and [items], given [response]. */
  private fun extractPatient(items: String, response: String, extensions: String = ""): Patient =
    extract(
        questionnaireJson(patientGroup(items = items, extensions = extensions)),
        responseJson(responseGroup("patient", response)),
      )
      .singleResource<Patient>()
}
