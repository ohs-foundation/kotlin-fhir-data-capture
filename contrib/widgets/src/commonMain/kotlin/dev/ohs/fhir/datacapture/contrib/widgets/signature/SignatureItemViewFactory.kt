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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import dev.ohs.fhir.datacapture.QuestionnaireItemViewFactoryMatcher
import dev.ohs.fhir.datacapture.extensions.itemMedia
import dev.ohs.fhir.datacapture.theme.QuestionnaireTheme
import dev.ohs.fhir.datacapture.views.QuestionnaireViewItem
import dev.ohs.fhir.datacapture.views.components.Header
import dev.ohs.fhir.datacapture.views.components.MediaItem
import dev.ohs.fhir.datacapture.views.factories.QuestionnaireItemViewFactory
import dev.ohs.fhir.model.r4.Questionnaire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

private const val ITEM_CONTROL_URL =
  "http://hl7.org/fhir/StructureDefinition/questionnaire-itemControl"
private const val SIGNATURE_ITEM_CONTROL_SYSTEM = "http://aidbox.io/questionnaire-itemControl"
private const val SIGNATURE_ITEM_CONTROL_CODE = "signature"

/** Renders a pad to draw a handwritten signature on, for a question of type `attachment`. */
internal object SignatureItemViewFactory : QuestionnaireItemViewFactory {

  @Composable
  override fun Content(questionnaireViewItem: QuestionnaireViewItem) {
    Content(questionnaireViewItem, encode = { it.encodeToPng() })
  }

  /** The widget, with the PNG encoding passed in so that tests can control how long it takes. */
  @Composable
  fun Content(
    questionnaireViewItem: QuestionnaireViewItem,
    encode: suspend (ImageBitmap) -> ByteArray,
  ) {
    val currentItem by rememberUpdatedState(questionnaireViewItem)
    val compositionScope = rememberCoroutineScope()
    val pad = remember { SignaturePadState() }
    val answer = remember {
      // With its own job, because the form removes a widget that scrolls away, and a save that has
      // started must still finish. A supervisor, so that one failed save doesn't stop later ones.
      SignatureAnswer(pad, CoroutineScope(compositionScope.coroutineContext + SupervisorJob()))
    }

    // Keyed on the text of the answer: the view model changes the list of answers in place
    LaunchedEffect(questionnaireViewItem.signatureData) { answer.show(currentItem) }

    Column(
      modifier =
        Modifier.fillMaxWidth()
          .padding(
            horizontal = QuestionnaireTheme.dimensions.itemMarginHorizontal,
            vertical = QuestionnaireTheme.dimensions.itemMarginVertical,
          )
    ) {
      Header(
        questionnaireViewItem,
        displayValidationResult = true,
        showRequiredOrOptionalText = true,
      )
      questionnaireViewItem.questionnaireItem.itemMedia?.let { MediaItem(it) }
      SignaturePad(
        state = pad,
        readOnly = questionnaireViewItem.questionnaireItem.readOnly?.value == true,
        onSignatureChange = { image -> answer.save(currentItem, image, encode) },
      )
    }
  }
}

/**
 * Matches `attachment` questions with the `signature` item control code from Aidbox. The code is
 * not part of the HL7 item control value set.
 */
val SignatureItemViewFactoryMatcher =
  QuestionnaireItemViewFactoryMatcher(SignatureItemViewFactory) {
    it.type.value == Questionnaire.QuestionnaireItemType.Attachment && it.hasSignatureItemControl
  }

private val Questionnaire.Item.hasSignatureItemControl: Boolean
  get() =
    extension
      .filter { it.url == ITEM_CONTROL_URL }
      .flatMap { it.value?.asCodeableConcept()?.value?.coding.orEmpty() }
      .any {
        it.system?.value == SIGNATURE_ITEM_CONTROL_SYSTEM &&
          it.code?.value == SIGNATURE_ITEM_CONTROL_CODE
      }
