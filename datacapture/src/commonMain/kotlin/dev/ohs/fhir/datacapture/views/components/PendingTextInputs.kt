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
package dev.ohs.fhir.datacapture.views.components

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The text inputs on screen that hold typed text back for `textInputDebounce` before handling it.
 */
internal class PendingTextInputs {
  private val inputs = mutableSetOf<suspend () -> Unit>()

  /** Adds an input by the function that makes it handle the text it is holding back. */
  fun add(handlePendingText: suspend () -> Unit) {
    inputs.add(handlePendingText)
  }

  fun remove(handlePendingText: suspend () -> Unit) {
    inputs.remove(handlePendingText)
  }

  /** Makes every input handle the text it is holding back, and returns when they have. */
  suspend fun handlePendingText() {
    inputs.toList().forEach { it() }
  }
}

/** The [PendingTextInputs] of the questionnaire being shown, or null outside one. */
internal val LocalPendingTextInputs = staticCompositionLocalOf<PendingTextInputs?> { null }
