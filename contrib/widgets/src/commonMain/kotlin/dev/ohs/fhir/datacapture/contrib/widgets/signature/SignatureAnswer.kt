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

import androidx.compose.ui.graphics.ImageBitmap
import dev.ohs.fhir.datacapture.views.QuestionnaireViewItem
import dev.ohs.fhir.model.r4.Attachment
import dev.ohs.fhir.model.r4.Base64Binary
import dev.ohs.fhir.model.r4.Code
import dev.ohs.fhir.model.r4.DateTime
import dev.ohs.fhir.model.r4.FhirDateTime
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import dev.ohs.fhir.model.r4.String as FhirString
import kotlin.io.encoding.Base64
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.decodeToImageBitmap

/** The PNG in the answer to this question as base64 text, or null without one. */
internal val QuestionnaireViewItem.signatureData: String?
  get() =
    answers.firstOrNull()?.value?.asAttachment()?.value?.data?.value?.takeIf { it.isNotEmpty() }

/**
 * Keeps a signature [pad] and the answer to its question the same.
 *
 * Saves run in [saveScope], and reach the answer after the PNG is encoded.
 */
internal class SignatureAnswer(
  private val pad: SignaturePadState,
  private val saveScope: CoroutineScope,
) {
  /** The answer that the pad last saved or loaded, to tell its own saves from other changes. */
  private var shownData: String? = null

  private var saveJob: Job? = null

  /** Saves [image] as the answer to [item], or clears the answer if it is null. */
  fun save(
    item: QuestionnaireViewItem,
    image: ImageBitmap?,
    encode: suspend (ImageBitmap) -> ByteArray,
  ) {
    // A newer stroke or Clear replaces a save that hasn't finished
    saveJob?.cancel()
    saveJob =
      saveScope.launch {
        if (image == null) {
          shownData = null
          item.clearAnswer()
        } else {
          val data = withContext(Dispatchers.Default) { Base64.encode(encode(image)) }
          shownData = data
          item.setAnswer(signatureAnswer(data))
        }
      }
  }

  /** Shows the answer to [item] on the pad, unless it's what the pad already shows. */
  suspend fun show(item: QuestionnaireViewItem) {
    val data = item.signatureData
    if (data == shownData) return
    shownData = data
    // Locked while the image loads, so that a stroke can't get lost
    pad.isLocked = data != null
    val image = data?.let { withContext(Dispatchers.Default) { decodeImage(it) } }
    if (image != null) {
      pad.load(image)
    } else {
      pad.clear()
      pad.isLocked = false
    }
  }
}

private fun signatureAnswer(data: String): QuestionnaireResponse.Item.Answer {
  val now = Clock.System.now()
  val timeZone = TimeZone.currentSystemDefault()
  return QuestionnaireResponse.Item.Answer(
    value =
      QuestionnaireResponse.Item.Answer.Value.Attachment(
        value =
          Attachment(
            contentType = Code(value = "image/png"),
            data = Base64Binary(value = data),
            // The review page shows an attachment by its title
            title = FhirString(value = "Signature"),
            creation =
              DateTime(
                value =
                  FhirDateTime.DateTime(
                    dateTime = now.toLocalDateTime(timeZone),
                    utcOffset = timeZone.offsetAt(now),
                  )
              ),
          )
      )
  )
}

/** Returns null if [data] isn't an image. FHIR allows line breaks in base64, which Mime skips. */
private fun decodeImage(data: String): ImageBitmap? =
  try {
    Base64.Mime.decode(data).decodeToImageBitmap()
  } catch (_: Exception) {
    null
  }
