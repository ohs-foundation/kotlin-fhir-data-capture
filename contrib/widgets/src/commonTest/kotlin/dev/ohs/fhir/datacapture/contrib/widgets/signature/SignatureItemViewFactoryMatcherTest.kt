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
package dev.ohs.fhir.datacapture.contrib.widgets.signature

import dev.ohs.fhir.model.r4.Code
import dev.ohs.fhir.model.r4.CodeableConcept
import dev.ohs.fhir.model.r4.Coding
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.String as FhirString
import dev.ohs.fhir.model.r4.Uri
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SignatureItemViewFactoryMatcherTest {

  @Test
  fun matcher_signatureCoding_shouldMatch() {
    assertTrue(matches(signatureItem(coding(SYSTEM, CODE))))
  }

  @Test
  fun matcher_signatureCodingAmongOthers_shouldMatch() {
    assertTrue(
      matches(
        signatureItem(
          coding("http://other.example", "other"),
          coding(SYSTEM, CODE),
          coding("http://another.example", "another"),
        )
      )
    )
  }

  @Test
  fun matcher_noExtension_shouldNotMatch() {
    assertFalse(matches(attachmentItem(extension = emptyList())))
  }

  @Test
  fun matcher_otherSystem_shouldNotMatch() {
    assertFalse(matches(signatureItem(coding("http://other.example", CODE))))
  }

  @Test
  fun matcher_otherCode_shouldNotMatch() {
    assertFalse(matches(signatureItem(coding(SYSTEM, "not-signature"))))
  }

  @Test
  fun matcher_valueIsNotCodeableConcept_shouldNotMatch() {
    val extension =
      Extension(
        url = ITEM_CONTROL_URL,
        value = Extension.Value.String(value = FhirString(value = CODE)),
      )

    assertFalse(matches(attachmentItem(extension = listOf(extension))))
  }

  @Test
  fun matcher_otherItemType_shouldNotMatch() {
    val item =
      signatureItem(coding(SYSTEM, CODE))
        .copy(type = Enumeration(value = Questionnaire.QuestionnaireItemType.String))

    assertFalse(matches(item))
  }

  private fun matches(item: Questionnaire.Item) = SignatureItemViewFactoryMatcher.matches(item)

  private fun coding(system: String, code: String) =
    Coding(system = Uri(value = system), code = Code(value = code))

  private fun signatureItem(vararg codings: Coding) =
    attachmentItem(
      extension =
        listOf(
          Extension(
            url = ITEM_CONTROL_URL,
            value =
              Extension.Value.CodeableConcept(value = CodeableConcept(coding = codings.toList())),
          )
        )
    )

  private fun attachmentItem(extension: List<Extension>) =
    Questionnaire.Item(
      linkId = FhirString(value = LINK_ID),
      type = Enumeration(value = Questionnaire.QuestionnaireItemType.Attachment),
      text = FhirString(value = QUESTION_TEXT),
      extension = extension,
    )

  private companion object {
    const val LINK_ID = "signature-item"
    const val QUESTION_TEXT = "Signature of the patient"
    const val ITEM_CONTROL_URL = "http://hl7.org/fhir/StructureDefinition/questionnaire-itemControl"
    const val SYSTEM = "http://aidbox.io/questionnaire-itemControl"
    const val CODE = "signature"
  }
}
