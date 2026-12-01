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
package dev.ohs.fhir.datacapture

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.testing.TestLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import dev.ohs.fhir.datacapture.extensions.FhirR4String
import dev.ohs.fhir.datacapture.views.components.DATE_TEXT_INPUT_FIELD
import dev.ohs.fhir.datacapture.views.components.QUESTIONNAIRE_PAGE_NAVIGATION_BUTTON_TEST_TAG
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.FhirDate
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import dev.ohs.fhir.model.r4.terminologies.PublicationStatus
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin_fhir_data_capture.datacapture.generated.resources.Res
import kotlin_fhir_data_capture.datacapture.generated.resources.submit_questionnaire
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.getString

@OptIn(ExperimentalTestApi::class)
class JVMUIQuestionnaireTest {

  private val fhirJson = Json {
    explicitNulls = false
    encodeDefaults = false
  }

  @Test
  fun submit_shouldReturnDateTypedWithinTextInputDebounce() = runComposeUiTest {
    Locale.setDefault(Locale.US)
    val questionnaire =
      Questionnaire(
        id = "a-questionnaire",
        status = Enumeration(value = PublicationStatus.Active),
        item =
          listOf(
            Questionnaire.Item(
              linkId = FhirR4String(value = "a-link-id"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Date),
            )
          ),
      )
    var questionnaireResponse: QuestionnaireResponse? = null
    val testLifecycleOwner = TestLifecycleOwner(Lifecycle.State.RESUMED)
    setContent {
      val coroutineScope = rememberCoroutineScope()
      val viewModelStoreOwner = remember {
        object : ViewModelStoreOwner {
          override val viewModelStore = ViewModelStore()
        }
      }

      CompositionLocalProvider(
        LocalLifecycleOwner provides testLifecycleOwner,
        LocalViewModelStoreOwner provides viewModelStoreOwner,
      ) {
        Questionnaire(
          questionnaireJson = fhirJson.encodeToString(questionnaire),
          onSubmit = { getQuestionnaireResponse ->
            coroutineScope.launch { questionnaireResponse = getQuestionnaireResponse() }
          },
          onCancel = {},
        )
      }
    }

    onNodeWithTag(DATE_TEXT_INPUT_FIELD).performTextInput("11/19/2020")
    onNode(
        hasTestTag(QUESTIONNAIRE_PAGE_NAVIGATION_BUTTON_TEST_TAG) and
          hasText(getString(Res.string.submit_questionnaire))
      )
      .performClick()
    waitUntil { questionnaireResponse != null }

    val answer = questionnaireResponse!!.item.single().answer.single().value?.asDate()?.value?.value
    assertEquals(LocalDate(2020, 11, 19), (answer as? FhirDate.Date)?.date)
  }
}
