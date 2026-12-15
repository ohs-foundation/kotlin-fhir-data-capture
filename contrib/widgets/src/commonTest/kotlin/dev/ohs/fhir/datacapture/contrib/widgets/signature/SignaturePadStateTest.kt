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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import io.kotest.matchers.shouldBe
import kotlin.test.Test
import org.jetbrains.compose.resources.decodeToImageBitmap

/** These run as UI tests because the browser targets load Skia for those only. */
@OptIn(ExperimentalTestApi::class)
class SignaturePadStateTest {

  @Test
  fun toImageBitmap_shouldExportOneAndAHalfPixelsPerDp() = runComposeUiTest {
    val image = signedPad().toImageBitmap(PHONE_PAD)

    image.width shouldBe 540
    image.height shouldBe 270
  }

  @Test
  fun encodeToPng_shouldKeepSizeInkAndWhitePaper() = runComposeUiTest {
    val png = signedPad().toImageBitmap(PHONE_PAD).encodeToPng()

    png.take(PNG_HEADER.size) shouldBe PNG_HEADER
    val image = png.decodeToImageBitmap()
    image.width shouldBe 540
    image.height shouldBe 270
    image.colorAt(180f, 90f) shouldBe Color.Black
    image.colorAt(180f, 20f) shouldBe Color.White
    image.colorAt(359f, 179f) shouldBe Color.White
  }

  @Test
  fun tapWithoutMoving_shouldLeaveDot() = runComposeUiTest {
    val pad = SignaturePadState().apply { startStroke(Offset(100f, 50f), PHONE_PAD) }

    val image = pad.toImageBitmap(PHONE_PAD)

    image.colorAt(100f, 50f) shouldBe Color.Black
    image.colorAt(110f, 50f) shouldBe Color.White
  }

  @Test
  fun load_thenExport_shouldNotShrinkSignature() = runComposeUiTest {
    val saved = signedPad().toImageBitmap(PHONE_PAD)

    val image = SignaturePadState().apply { load(saved) }.toImageBitmap(PHONE_PAD)

    image.width shouldBe 540
    image.height shouldBe 270
    image.colorAt(60f, 90f) shouldBe Color.Black
    image.colorAt(300f, 90f) shouldBe Color.Black
    image.colorAt(340f, 90f) shouldBe Color.White
  }

  @Test
  fun load_onWiderPad_shouldKeepProportions() = runComposeUiTest {
    val saved = signedPad().toImageBitmap(PHONE_PAD)

    val image = SignaturePadState().apply { load(saved) }.toImageBitmap(900.dp)

    image.width shouldBe 1350
    image.colorAt(60f, 90f) shouldBe Color.Black
    image.colorAt(300f, 90f) shouldBe Color.Black
    image.colorAt(340f, 90f) shouldBe Color.White
    image.colorAt(899f, 90f) shouldBe Color.White
  }

  @Test
  fun load_onNarrowerPad_shouldFitWholeSignature() = runComposeUiTest {
    val saved = signedPad().toImageBitmap(PHONE_PAD)

    val image = SignaturePadState().apply { load(saved) }.toImageBitmap(180.dp)

    // Half the size, in the middle of the pad: the line from 50 to 310 dp becomes 25 to 155 dp
    image.colorAt(30f, 90f) shouldNotBeLighterThan Color.Gray
    image.colorAt(150f, 90f) shouldNotBeLighterThan Color.Gray
    image.colorAt(170f, 90f) shouldBe Color.White
  }

  @Test
  fun padNarrowedAfterSigning_shouldFitWholeSignature() = runComposeUiTest {
    val image = signedWidePad().toImageBitmap(400.dp)

    // Half the size: the line from 50 to 700 dp becomes 25 to 350 dp
    image.colorAt(30f, 90f) shouldNotBeLighterThan Color.Gray
    image.colorAt(340f, 90f) shouldNotBeLighterThan Color.Gray
    image.colorAt(370f, 90f) shouldBe Color.White
  }

  @Test
  fun padNarrowedAndWidenedAgain_shouldKeepSignatureSize() = runComposeUiTest {
    val pad = signedWidePad()
    pad.toImageBitmap(400.dp)

    pad.toImageBitmap(WIDE_PAD).colorAt(690f, 90f) shouldBe Color.Black
  }

  @Test
  fun strokeOnNarrowedPad_shouldDrawUnderFinger() = runComposeUiTest {
    val narrowPad = 400.dp
    val pad = signedWidePad()

    pad.startStroke(Offset(100f, 30f), narrowPad)
    pad.continueStroke(Offset(200f, 30f), narrowPad)

    val image = pad.toImageBitmap(narrowPad)
    image.colorAt(150f, 30f) shouldNotBeLighterThan Color.Gray
    image.colorAt(250f, 30f) shouldBe Color.White
  }

  @Test
  fun strokeOnNarrowedSavedSignature_thenWidened_shouldStayInPlace() = runComposeUiTest {
    val pad = SignaturePadState().apply { load(signedWidePad().toImageBitmap(WIDE_PAD)) }
    val narrowPad = 400.dp

    // Continues the saved line, which ends at 350 dp on the narrow pad
    pad.startStroke(Offset(350f, 90f), narrowPad)
    pad.continueStroke(Offset(380f, 90f), narrowPad)

    val image = pad.toImageBitmap(WIDE_PAD)
    listOf(60f, 690f, 750f).forEach { image.colorAt(it, 90f) shouldNotBeLighterThan Color.Gray }
    image.colorAt(780f, 90f) shouldBe Color.White
  }

  /** A pad with a horizontal line from 50 to 700 dp, 90 dp from the top. */
  private fun signedWidePad() =
    SignaturePadState().apply {
      startStroke(Offset(50f, 90f), WIDE_PAD)
      continueStroke(Offset(700f, 90f), WIDE_PAD)
    }

  /** A pad with a horizontal line from 50 to 310 dp, 90 dp from the top. */
  private fun signedPad() =
    SignaturePadState().apply {
      startStroke(Offset(50f, 90f), PHONE_PAD)
      (60..310 step 10).forEach { continueStroke(Offset(it.toFloat(), 90f), PHONE_PAD) }
    }

  private companion object {
    val PHONE_PAD = 360.dp
    val WIDE_PAD = 800.dp
    val PNG_HEADER = listOf<Byte>(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
  }
}

/** The colour at a position on the pad in dp. */
internal fun ImageBitmap.colorAt(x: Float, y: Float): Color =
  toPixelMap()[(x * 1.5f).toInt(), (y * 1.5f).toInt()]

private infix fun Color.shouldNotBeLighterThan(other: Color) {
  (red <= other.red) shouldBe true
}
