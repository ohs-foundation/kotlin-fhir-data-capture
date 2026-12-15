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

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

internal val PAD_HEIGHT = 180.dp

/** Pixels per dp in the saved image, so that it has the same size on every screen. */
private const val EXPORT_DENSITY = 1.5f

private val INK_WIDTH = 2.dp

/**
 * What is drawn on a signature pad that is [PAD_HEIGHT] high.
 *
 * Positions are in dp. The pad always has white paper and black ink, also in a dark theme, so that
 * it looks the same as the saved image.
 */
@Stable
internal class SignaturePadState {
  private val strokes = mutableStateListOf<SnapshotStateList<Offset>>()

  /** A signature that was saved earlier. New strokes are drawn on top of it. */
  private var savedImage: ImageBitmap? by mutableStateOf(null)

  /**
   * The width in dp of the widest pad that the signature was drawn on. A narrower pad, for example
   * after the screen rotates, shows the whole signature at a smaller scale.
   */
  private var drawnWidth by mutableStateOf(0f)

  /** Whether the user has to tap Edit before drawing. */
  var isLocked by mutableStateOf(false)

  val isEmpty: Boolean
    get() = strokes.isEmpty() && savedImage == null

  fun startStroke(position: Offset, padWidth: Dp) {
    drawnWidth = max(drawnWidth, padWidth.value)
    strokes += mutableStateListOf(position.unscaled(padWidth.value))
  }

  fun continueStroke(position: Offset, padWidth: Dp) {
    strokes.lastOrNull()?.add(position.unscaled(padWidth.value))
  }

  fun clear() {
    strokes.clear()
    savedImage = null
    drawnWidth = 0f
  }

  fun load(image: ImageBitmap) {
    strokes.clear()
    savedImage = image
    drawnWidth = PAD_HEIGHT.value * image.width / image.height
  }

  fun DrawScope.drawSignature() {
    drawRect(Color.White)
    val scale = scaleOn(size.width / density)
    withTransform({
      translate(top = size.height * (1 - scale) / 2)
      scale(scale, scale, pivot = Offset.Zero)
    }) {
      savedImage?.let { drawImageAtPadHeight(it) }
      strokes.forEach { drawStroke(it) }
    }
  }

  fun toImageBitmap(padWidth: Dp): ImageBitmap {
    val density = Density(EXPORT_DENSITY)
    val image =
      with(density) {
        ImageBitmap(width = padWidth.roundToPx().coerceAtLeast(1), height = PAD_HEIGHT.roundToPx())
      }
    CanvasDrawScope().draw(
      density = density,
      layoutDirection = LayoutDirection.Ltr,
      canvas = Canvas(image),
      size = Size(image.width.toFloat(), image.height.toFloat()),
    ) {
      drawSignature()
    }
    return image
  }

  private fun scaleOn(padWidth: Float): Float =
    if (drawnWidth > padWidth) padWidth / drawnWidth else 1f

  /** The position on a pad that is [padWidth] wide, before [drawSignature] scales it. */
  private fun Offset.unscaled(padWidth: Float): Offset {
    val scale = scaleOn(padWidth)
    return Offset(x / scale, (y - PAD_HEIGHT.value * (1 - scale) / 2) / scale)
  }
}

private fun DrawScope.drawImageAtPadHeight(image: ImageBitmap) {
  drawImage(
    image = image,
    dstSize =
      IntSize(
        width = (size.height * image.width / image.height).roundToInt(),
        height = size.height.roundToInt(),
      ),
    filterQuality = FilterQuality.Medium,
  )
}

private fun DrawScope.drawStroke(positions: List<Offset>) {
  val points = positions.map { it * density }
  // A tap has no line to draw, only this dot
  drawCircle(Color.Black, radius = INK_WIDTH.toPx() / 2, center = points.first())

  val path = Path().apply { moveTo(points.first().x, points.first().y) }
  points.zipWithNext { from, to ->
    // Curves between the middles of the segments make the line smooth
    val middle = (from + to) / 2f
    path.quadraticTo(from.x, from.y, middle.x, middle.y)
  }
  path.lineTo(points.last().x, points.last().y)
  drawPath(
    path,
    Color.Black,
    style = Stroke(width = INK_WIDTH.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
  )
}
