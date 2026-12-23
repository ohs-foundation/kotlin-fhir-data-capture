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

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin_fhir_data_capture.contrib.widgets.generated.resources.Res
import kotlin_fhir_data_capture.contrib.widgets.generated.resources.clear
import kotlin_fhir_data_capture.contrib.widgets.generated.resources.done
import kotlin_fhir_data_capture.contrib.widgets.generated.resources.edit
import kotlin_fhir_data_capture.contrib.widgets.generated.resources.signature_pad
import org.jetbrains.compose.resources.stringResource

private val PAD_SHAPE = RoundedCornerShape(4.dp)
private val BORDER_COLOR = Color(0xFF9E9E9E)
private val LOCKED_BORDER_COLOR = Color(0xFF2E7D32)

/**
 * A pad to draw a signature on, with buttons to clear it, and to lock and unlock it.
 *
 * [onSignatureChange] gets the whole signature each time the finger lifts, or null when the user
 * clears the pad.
 */
@Composable
internal fun SignaturePad(
  state: SignaturePadState,
  readOnly: Boolean,
  onSignatureChange: (ImageBitmap?) -> Unit,
  modifier: Modifier = Modifier,
) {
  val description = stringResource(Res.string.signature_pad)
  val currentOnSignatureChange by rememberUpdatedState(onSignatureChange)

  Column(
    modifier = modifier,
    verticalArrangement = Arrangement.spacedBy(8.dp),
    horizontalAlignment = Alignment.End,
  ) {
    Box(
      Modifier.fillMaxWidth()
        .height(PAD_HEIGHT)
        .clip(PAD_SHAPE)
        .drawBehind { with(state) { drawSignature() } }
        .border(1.dp, if (state.isLocked) LOCKED_BORDER_COLOR else BORDER_COLOR, PAD_SHAPE)
        .semantics { contentDescription = description }
        .then(
          if (readOnly || state.isLocked) {
            Modifier
          } else {
            Modifier.withoutBackGesture().drawStrokes(state) { padWidth ->
              currentOnSignatureChange(state.toImageBitmap(padWidth))
            }
          }
        )
    )

    if (!readOnly) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.isLocked) {
          OutlinedButton(onClick = { state.isLocked = false }) {
            Text(stringResource(Res.string.edit))
          }
        } else {
          OutlinedButton(
            onClick = {
              state.clear()
              onSignatureChange(null)
            },
            enabled = !state.isEmpty,
          ) {
            Text(stringResource(Res.string.clear))
          }
          Button(onClick = { state.isLocked = true }, enabled = !state.isEmpty) {
            Text(stringResource(Res.string.done))
          }
        }
      }
    }
  }
}

/** Adds a stroke to [state] for each touch, and consumes the touch so that the form stays still. */
private fun Modifier.drawStrokes(
  state: SignaturePadState,
  onStrokeFinished: (padWidth: Dp) -> Unit,
): Modifier =
  pointerInput(state) {
    awaitEachGesture {
      val down = awaitFirstDown()
      down.consume()
      val padWidth = size.width.toDp()
      state.startStroke(down.position / density, padWidth)
      try {
        do {
          val event = awaitPointerEvent()
          val change = event.changes.firstOrNull { it.id == down.id }
          val isDrawing = change != null && change.pressed
          if (isDrawing) {
            // Positions between two frames, so that a fast signature stays smooth
            change.historical.forEach { state.continueStroke(it.position / density, padWidth) }
            state.continueStroke(change.position / density, padWidth)
          }
          event.changes.forEach { it.consume() }
        } while (isDrawing)
      } finally {
        // Also when the pad is locked or removed during a stroke. It's empty if the user tapped
        // Clear meanwhile.
        if (!state.isEmpty) onStrokeFinished(padWidth)
      }
    }
  }
