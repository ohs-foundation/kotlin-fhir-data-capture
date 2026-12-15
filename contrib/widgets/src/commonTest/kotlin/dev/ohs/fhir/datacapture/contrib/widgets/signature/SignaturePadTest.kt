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

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin_fhir_data_capture.contrib.widgets.generated.resources.Res
import kotlin_fhir_data_capture.contrib.widgets.generated.resources.allStringResources
import kotlinx.coroutines.test.TestResult
import org.jetbrains.compose.resources.getString

/** Tests what the pad reports. It reports at once, while the widget saves in the background. */
@OptIn(ExperimentalTestApi::class)
class SignaturePadTest {

  private val state = SignaturePadState()

  /** Every change that the pad has reported, oldest first. Null is a cleared pad. */
  private val changes = mutableListOf<ImageBitmap?>()

  @Test
  fun stroke_shouldReportOnceWhenFingerLifts() = runPadTest {
    startLine()
    changes.shouldBeEmpty()

    finishLine()

    changes.size shouldBe 1
    changes.single().shouldNotBeNull()
  }

  @Test
  fun clearWhileDrawing_shouldNotReportBlankImage() = runPadTest {
    startLine()

    // A click would need a second finger, so use the button's accessibility action
    onNodeWithText("Clear").performSemanticsAction(SemanticsActions.OnClick)
    finishLine()

    changes shouldBe listOf(null)
  }

  @Test
  fun lockWhileDrawing_shouldReportStroke() = runPadTest {
    startLine()

    onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()

    changes.single().shouldNotBeNull()
  }

  @Test
  fun lockedPad_shouldNotReportStroke() = runPadTest {
    state.isLocked = true
    waitForIdle()

    startLine()
    finishLine()

    changes.shouldBeEmpty()
    state.isEmpty shouldBe true
  }

  private fun runPadTest(block: suspend ComposeUiTest.() -> Unit): TestResult = runComposeUiTest {
    Res.allStringResources.values.forEach { getString(it) }
    setContent { SignaturePad(state, readOnly = false, onSignatureChange = { changes += it }) }
    block()
  }

  private fun ComposeUiTest.startLine() {
    onNodeWithContentDescription("Signature pad").performTouchInput {
      down(Offset(50.dp.toPx(), 60.dp.toPx()))
      repeat(5) { moveBy(Offset(10.dp.toPx(), 0f)) }
    }
    waitForIdle()
  }

  private fun ComposeUiTest.finishLine() {
    onNodeWithContentDescription("Signature pad").performTouchInput {
      moveBy(Offset(10.dp.toPx(), 0f))
      up()
    }
    waitForIdle()
  }
}
