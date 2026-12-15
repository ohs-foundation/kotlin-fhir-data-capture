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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.ohs.fhir.datacapture.theme.QuestionnaireTheme
import dev.ohs.fhir.datacapture.validation.Invalid
import dev.ohs.fhir.datacapture.validation.NotValidated
import dev.ohs.fhir.datacapture.validation.ValidationResult
import dev.ohs.fhir.datacapture.views.QuestionnaireViewItem
import dev.ohs.fhir.model.r4.Attachment
import dev.ohs.fhir.model.r4.Base64Binary
import dev.ohs.fhir.model.r4.Boolean as FhirBoolean
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import dev.ohs.fhir.model.r4.String as FhirString
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin_fhir_data_capture.contrib.widgets.generated.resources.Res
import kotlin_fhir_data_capture.contrib.widgets.generated.resources.allStringResources
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import org.jetbrains.compose.resources.getString

@OptIn(ExperimentalTestApi::class)
class SignatureItemViewFactoryTest {

  /** Every answer that the widget has reported, oldest first. Null is a cleared answer. */
  private val reported = mutableListOf<Attachment?>()

  /** One list that changes in place, like in the view model. [answersVersion] counts changes. */
  private val answers = mutableListOf<QuestionnaireResponse.Item.Answer>()

  private var answersVersion by mutableStateOf(0)

  private var answer: Attachment?
    get() = answers.singleOrNull()?.value?.asAttachment()?.value
    set(value) {
      answers.clear()
      if (value != null) {
        answers +=
          QuestionnaireResponse.Item.Answer(
            value = QuestionnaireResponse.Item.Answer.Value.Attachment(value = value)
          )
      }
      answersVersion++
    }

  @Test
  fun noAnswer_shouldShowQuestionAndDisabledButtons() = runSignatureTest {
    setContent { SignatureItem() }

    onNodeWithText(QUESTION).assertIsDisplayed()
    onNodeWithContentDescription(PAD).assertIsDisplayed()
    onNodeWithText(CLEAR).assertIsNotEnabled()
    onNodeWithText(DONE).assertIsNotEnabled()
    onNodeWithText(EDIT).assertDoesNotExist()
  }

  @Test
  fun stroke_shouldSaveAnswerOnce() = runSignatureTest {
    setContent { SignatureItem() }

    drawLine(y = 60f)

    waitFor { reported.isNotEmpty() }
    waitForIdle()
    reported.size shouldBe 1
    val attachment = reported.single().shouldNotBeNull()
    attachment.contentType?.value shouldBe "image/png"
    attachment.title?.value shouldBe "Signature"
    attachment.creation.shouldNotBeNull()
    attachment.hasInkAt(y = 60f) shouldBe true
    attachment.hasInkAt(y = 120f) shouldBe false
  }

  @Test
  fun stroke_shouldEnableButtonsAndStayEditable() = runSignatureTest {
    setContent { SignatureItem() }

    drawLine(y = 60f)

    waitFor { reported.isNotEmpty() }
    waitForIdle()
    onNodeWithText(CLEAR).assertIsEnabled()
    onNodeWithText(DONE).assertIsEnabled()
  }

  @Test
  fun secondStroke_shouldSaveBothStrokes() = runSignatureTest {
    setContent { SignatureItem() }
    drawLine(y = 60f)
    waitFor { reported.size == 1 }

    drawLine(y = 120f)

    waitFor { reported.size == 2 }
    reported.last().shouldNotBeNull().hasInkAt(y = 60f) shouldBe true
    reported.last().shouldNotBeNull().hasInkAt(y = 120f) shouldBe true
  }

  @Test
  fun newStroke_shouldCancelUnfinishedSave() = runSignatureTest {
    var saves = 0
    var isFirstSaveCancelled = false
    setContent {
      SignatureItem(
        encode = {
          if (++saves == 1) awaitCancelled { isFirstSaveCancelled = true }
          it.encodeToPng()
        }
      )
    }
    drawLine(y = 60f)
    waitFor { saves == 1 }

    drawLine(y = 120f)

    waitFor { isFirstSaveCancelled }
    waitFor { reported.isNotEmpty() }
    reported.single().shouldNotBeNull().hasInkAt(y = 120f) shouldBe true
  }

  @Test
  fun failedSave_shouldNotStopLaterSaves(): TestResult {
    var failures = 0
    return runSignatureTest(CoroutineExceptionHandler { _, _ -> failures++ }) {
      var saves = 0
      setContent {
        SignatureItem(
          encode = {
            check(++saves > 1) { "The first save fails" }
            it.encodeToPng()
          }
        )
      }
      drawLine(y = 60f)
      waitFor { failures == 1 }

      drawLine(y = 120f)

      waitFor { reported.isNotEmpty() }
      reported.single().shouldNotBeNull().hasInkAt(y = 60f) shouldBe true
    }
  }

  @Test
  fun done_shouldLockPadUntilEdit() = runSignatureTest {
    setContent { SignatureItem() }
    drawLine(y = 60f)
    waitFor { reported.size == 1 }

    onNodeWithText(DONE).performClick()
    waitForText(EDIT)
    onNodeWithText(CLEAR).assertDoesNotExist()
    drawLine(y = 120f)
    waitForIdle()
    padShowsInkAt(y = 120f) shouldBe false
    reported.size shouldBe 1

    onNodeWithText(EDIT).performClick()
    waitForText(DONE)
    drawLine(y = 120f)
    waitFor { reported.size == 2 }
  }

  @Test
  fun clear_shouldRemoveAnswerAndEmptyPad() = runSignatureTest {
    setContent { SignatureItem() }
    drawLine(y = 60f)
    waitFor { reported.size == 1 }

    onNodeWithText(CLEAR).performClick()

    waitFor { reported.size == 2 }
    reported.last().shouldBeNull()
    onNodeWithText(CLEAR).assertIsNotEnabled()
    padShowsInkAt(y = 60f) shouldBe false
  }

  @Test
  fun clearWhileSaving_shouldLeaveNoAnswer() = runSignatureTest {
    var saves = 0
    var isSaveCancelled = false
    setContent {
      SignatureItem(
        encode = {
          saves++
          awaitCancelled { isSaveCancelled = true }
        }
      )
    }
    drawLine(y = 60f)
    waitFor { saves == 1 }

    onNodeWithText(CLEAR).performClick()

    waitFor { isSaveCancelled }
    waitFor { reported.isNotEmpty() }
    reported shouldBe listOf(null)
    answer.shouldBeNull()
  }

  @Test
  fun padLeavesScreenWhileSaving_shouldStillSave() = runSignatureTest {
    val save = CompletableDeferred<Unit>()
    var saves = 0
    var isOnScreen by mutableStateOf(true)
    setContent {
      if (isOnScreen) {
        SignatureItem(
          encode = {
            saves++
            save.await()
            it.encodeToPng()
          }
        )
      }
    }
    drawLine(y = 60f)
    waitFor { saves == 1 }

    isOnScreen = false
    waitForIdle()
    onNodeWithContentDescription(PAD).assertDoesNotExist()
    save.complete(Unit)

    waitFor { reported.isNotEmpty() }
    reported.single().shouldNotBeNull().hasInkAt(y = 60f) shouldBe true
  }

  @Test
  fun verticalStrokeInList_shouldDrawWithoutScrolling() = runSignatureTest {
    val listState = LazyListState()
    setContent {
      LazyColumn(state = listState, modifier = Modifier.height(300.dp)) {
        item { SignatureItem() }
        item { Spacer(Modifier.height(1000.dp)) }
      }
    }

    onNodeWithContentDescription(PAD).performTouchInput {
      down(Offset(100.dp.toPx(), 150.dp.toPx()))
      repeat(13) { moveBy(Offset(0f, -10.dp.toPx())) }
      up()
    }

    waitFor { reported.isNotEmpty() }
    listState.firstVisibleItemIndex shouldBe 0
    listState.firstVisibleItemScrollOffset shouldBe 0
  }

  @Test
  fun savedAnswer_shouldShowLockedSignature() = runSignatureTest {
    answer = savedSignature()
    setContent { SignatureItem() }

    waitForText(EDIT)
    waitFor { padShowsInkAt(y = 90f) }
    reported.shouldBeEmpty()
  }

  @Test
  fun savedAnswer_editAndDraw_shouldKeepSavedSignature() = runSignatureTest {
    answer = savedSignature()
    setContent { SignatureItem() }
    waitForText(EDIT)
    waitFor { padShowsInkAt(y = 90f) }

    onNodeWithText(EDIT).performClick()
    waitForText(DONE)
    drawLine(y = 30f)

    waitFor { reported.isNotEmpty() }
    reported.last().shouldNotBeNull().hasInkAt(y = 30f) shouldBe true
    reported.last().shouldNotBeNull().hasInkAt(y = 90f) shouldBe true
  }

  @Test
  fun answerRemovedOutsideWidget_shouldEmptyPad() = runSignatureTest {
    answer = savedSignature()
    setContent { SignatureItem() }
    waitForText(EDIT)

    answer = null

    waitForText(DONE)
    onNodeWithText(DONE).assertIsNotEnabled()
    padShowsInkAt(y = 90f) shouldBe false
  }

  @Test
  fun damagedAnswer_shouldShowEmptyPadThatCanBeSigned() = runSignatureTest {
    answer = Attachment(data = Base64Binary(value = "bm90IGFuIGltYWdl"))
    setContent { SignatureItem() }
    waitForText(DONE)

    drawLine(y = 60f)

    waitFor { reported.isNotEmpty() }
    reported.single().shouldNotBeNull().hasInkAt(y = 60f) shouldBe true
  }

  @Test
  fun savedAnswerWithLineBreaks_shouldShowSignature() = runSignatureTest {
    val data = savedSignature().data!!.value!!
    answer = Attachment(data = Base64Binary(value = data.chunked(76).joinToString("\n")))
    setContent { SignatureItem() }

    waitForText(EDIT)
    waitFor { padShowsInkAt(y = 90f) }
  }

  @Test
  fun readOnly_shouldShowSignatureWithoutButtonsOrDrawing() = runSignatureTest {
    answer = savedSignature()
    setContent { SignatureItem(readOnly = true) }
    waitFor { padShowsInkAt(y = 90f) }

    drawLine(y = 30f)
    waitForIdle()

    reported.shouldBeEmpty()
    padShowsInkAt(y = 30f) shouldBe false
    listOf(CLEAR, DONE, EDIT).forEach { onNodeWithText(it).assertDoesNotExist() }
  }

  @Test
  fun readOnlyWithoutAnswer_shouldNotDraw() = runSignatureTest {
    setContent { SignatureItem(readOnly = true) }

    drawLine(y = 30f)
    waitForIdle()

    reported.shouldBeEmpty()
    padShowsInkAt(y = 30f) shouldBe false
  }

  @Test
  fun invalid_shouldShowErrorMessage() = runSignatureTest {
    setContent { SignatureItem(validationResult = Invalid(listOf("Missing answer"))) }

    onNodeWithText("Missing answer", substring = true).assertIsDisplayed()
  }

  @Test
  fun twoSignatures_shouldNotShareDrawing() = runSignatureTest {
    setContent {
      Column {
        SignatureItem()
        SignatureItem()
      }
    }

    onAllNodesWithContentDescription(PAD)[0].performTouchInput {
      down(Offset(50.dp.toPx(), 60.dp.toPx()))
      moveBy(Offset(100.dp.toPx(), 0f))
      // Still drawing, so neither pad has been saved yet
    }
    waitForIdle()

    onAllNodesWithContentDescription(PAD)[0].captureToImage().hasInk() shouldBe true
    onAllNodesWithContentDescription(PAD)[1].captureToImage().hasInk() shouldBe false
  }

  /** Loads the widget's strings first, because the browser targets fetch them asynchronously. */
  private fun runSignatureTest(
    effectContext: CoroutineContext = EmptyCoroutineContext,
    block: suspend ComposeUiTest.() -> Unit,
  ): TestResult =
    runComposeUiTest(effectContext) {
      Res.allStringResources.values.forEach { getString(it) }
      block()
    }

  /**
   * Waits until [condition] is true. Unlike [ComposeUiTest.waitUntil] this suspends: a browser has
   * one thread, and blocking it would also block the save or load that the test waits for.
   */
  private suspend fun ComposeUiTest.waitFor(condition: () -> Boolean) {
    repeat(100) {
      waitForIdle()
      if (condition()) return
      withContext(Dispatchers.Default) { delay(20) }
    }
    error("Condition still not satisfied after 2 seconds")
  }

  private suspend fun ComposeUiTest.waitForText(text: String) = waitFor {
    onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
  }

  /** The widget. Like the view model, it feeds the answers that it reports back into it. */
  @Composable
  private fun SignatureItem(
    readOnly: Boolean = false,
    validationResult: ValidationResult = NotValidated,
    encode: suspend (ImageBitmap) -> ByteArray = { it.encodeToPng() },
  ) {
    QuestionnaireTheme {
      SignatureItemViewFactory.Content(
        questionnaireViewItem =
          QuestionnaireViewItem(
            Questionnaire.Item(
              linkId = FhirString(value = "signature"),
              type = Enumeration(value = Questionnaire.QuestionnaireItemType.Attachment),
              text = FhirString(value = QUESTION),
              readOnly = FhirBoolean(value = readOnly),
            ),
            QuestionnaireResponse.Item(
              linkId = FhirString(value = "signature"),
              // Reading the version redraws the widget after a change
              answer = answers.also { answersVersion },
            ),
            validationResult = validationResult,
            answersChangedCallback = { _, _, newAnswers, _ ->
              answer = newAnswers.singleOrNull()?.value?.asAttachment()?.value
              reported += answer
            },
          ),
        encode = encode,
      )
    }
  }

  /** A save that never ends by itself. Calls [onCancelled] when the widget cancels it. */
  private suspend fun awaitCancelled(onCancelled: () -> Unit): Nothing =
    try {
      awaitCancellation()
    } finally {
      onCancelled()
    }

  /** Draws a horizontal line from 50 to 150 dp, [y] dp from the top of the pad. */
  private fun ComposeUiTest.drawLine(y: Float) {
    onNodeWithContentDescription(PAD).performTouchInput {
      down(Offset(50.dp.toPx(), y.dp.toPx()))
      repeat(10) { moveBy(Offset(10.dp.toPx(), 0f)) }
      up()
    }
  }

  private fun ComposeUiTest.padShowsInkAt(y: Float): Boolean {
    val image = onNodeWithContentDescription(PAD).captureToImage()
    val density = image.height / 180f
    return image.toPixelMap()[(100 * density).toInt(), (y * density).toInt()].red < 0.5f
  }

  private fun Attachment.hasInkAt(y: Float): Boolean =
    Base64.decode(data!!.value!!).decodeToImageBitmap().colorAt(100f, y).red < 0.5f

  /** Looks at the middle of the pad only, because the border is dark too. */
  private fun ImageBitmap.hasInk(): Boolean {
    val pixels = toPixelMap()
    return (height / 10 until height * 9 / 10).any {
      pixels[(100 * height / 180f).toInt(), it].red < 0.5f
    }
  }

  /** A signature saved earlier: a line from 50 to 310 dp, 90 dp from the top. */
  private fun savedSignature(): Attachment {
    val pad =
      SignaturePadState().apply {
        startStroke(Offset(50f, 90f), PHONE_PAD)
        continueStroke(Offset(310f, 90f), PHONE_PAD)
      }
    val png = pad.toImageBitmap(PHONE_PAD).encodeToPng()
    return Attachment(data = Base64Binary(value = Base64.encode(png)))
  }

  private companion object {
    val PHONE_PAD = 360.dp
    const val QUESTION = "Signature of the patient"
    const val PAD = "Signature pad"
    const val CLEAR = "Clear"
    const val DONE = "Done"
    const val EDIT = "Edit"
  }
}
