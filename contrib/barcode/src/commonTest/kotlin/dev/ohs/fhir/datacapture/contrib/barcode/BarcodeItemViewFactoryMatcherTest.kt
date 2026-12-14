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
package dev.ohs.fhir.datacapture.contrib.barcode

import dev.ohs.fhir.model.r4.Code
import dev.ohs.fhir.model.r4.CodeableConcept
import dev.ohs.fhir.model.r4.Coding
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.String as FhirString
import dev.ohs.fhir.model.r4.Uri
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import kotlin.test.Test

class BarcodeItemViewFactoryMatcherTest {

  @Test
  fun androidFhirBarcodeItemControl_shouldMatch() {
    val item =
      questionnaireItem(
        itemControl(
          url =
            "https://github.com/google/android-fhir/StructureDefinition/questionnaire-itemControl",
          system = "https://github.com/google/android-fhir/questionnaire-item-control",
          code = "barcode",
        )
      )

    BarcodeItemViewFactoryMatcher.matches(item).shouldBeTrue()
  }

  @Test
  fun otherItemControl_shouldNotMatch() {
    val item =
      questionnaireItem(
        itemControl(
          url = "http://hl7.org/fhir/StructureDefinition/questionnaire-itemControl",
          system = "http://hl7.org/fhir/questionnaire-item-control",
          code = "autocomplete",
        )
      )

    BarcodeItemViewFactoryMatcher.matches(item).shouldBeFalse()
  }

  @Test
  fun noItemControl_shouldNotMatch() {
    BarcodeItemViewFactoryMatcher.matches(questionnaireItem()).shouldBeFalse()
  }

  private fun questionnaireItem(vararg extensions: Extension) =
    Questionnaire.Item(
      linkId = FhirString(value = "barcode-item"),
      type = Enumeration(value = Questionnaire.QuestionnaireItemType.String),
      extension = extensions.toList(),
    )

  private fun itemControl(url: String, system: String, code: String) =
    Extension(
      url = url,
      value =
        Extension.Value.CodeableConcept(
          value =
            CodeableConcept(
              coding = listOf(Coding(system = Uri(value = system), code = Code(value = code)))
            )
        ),
    )
}
