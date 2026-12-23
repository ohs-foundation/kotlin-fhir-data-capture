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

import android.view.View
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import kotlin.math.roundToInt
import kotlin.test.Test

/**
 * Tests where Android's back gesture is off. With the gesture on, a stroke that starts near the
 * side of the pad closes the form.
 */
@OptIn(ExperimentalTestApi::class)
class SignaturePadBackGestureTest {

  private val state = SignaturePadState()
  private lateinit var view: View

  @Test
  fun unlockedPad_shouldTurnOffBackGestureOnPad() = runComposeUiTest {
    showPad()

    val area = view.systemGestureExclusionRects.single()
    area.width() shouldBe view.width
    area.height() shouldBe (PAD_HEIGHT.value * view.resources.displayMetrics.density).roundToInt()
  }

  @Test
  fun lockedPad_shouldKeepBackGesture() = runComposeUiTest {
    state.isLocked = true

    showPad()

    view.systemGestureExclusionRects.shouldBeEmpty()
  }

  @Test
  fun lockingPad_shouldTurnBackGestureOnAgain() = runComposeUiTest {
    showPad()

    state.isLocked = true
    waitForIdle()

    view.systemGestureExclusionRects.shouldBeEmpty()
  }

  @Test
  fun readOnlyPad_shouldKeepBackGesture() = runComposeUiTest {
    showPad(readOnly = true)

    view.systemGestureExclusionRects.shouldBeEmpty()
  }

  private fun ComposeUiTest.showPad(readOnly: Boolean = false) {
    setContent {
      view = LocalView.current
      SignaturePad(state, readOnly = readOnly, onSignatureChange = {})
    }
    waitForIdle()
  }
}
