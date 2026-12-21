/*
 * Copyright (c) 2026 Meshtastic LLC
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package org.meshtastic.core.ui.label

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import org.meshtastic.core.ble.niimbot.LabelBitmap
import kotlin.math.round

/** One pixel per printer dot, whatever the screen's density. */
private val DotDensity = Density(1f)

/** Half the cap height of a bold sans face, in ems: where the middle of a line of capitals sits above its baseline. */
private const val HALF_CAP_HEIGHT_EMS = 0.36f

/** Anything darker than mid gray is ink: the printer can't print gray, and dithering it makes noise. */
private const val INK_BELOW = 128
private const val RED_WEIGHT = 299
private const val GREEN_WEIGHT = 587
private const val BLUE_WEIGHT = 114
private const val WEIGHT_TOTAL = 1000
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val CHANNEL_MASK = 0xFF

// Monochrome paths from the 1254-unit MANTIS artwork. Preserve a one-dot minimum at small printer sizes.
private const val MARK_CENTER = 627f
private const val MARK_TOP = 87f
private const val MARK_HEIGHT = 1028f
private val markFace =
    PathParser().parsePathString(
        "M224 377 L382 412 L627 380 L872 412 L1030 377 Q866 497 788 498 L627 494 L466 498 Q388 498 224 377 Z " +
            "M404 536 Q627 555 850 536 Q792 655 962 765 L628 1114 L292 765 Q462 655 404 536 Z",
    ).toPath()
private val markEye = PathParser().parsePathString("M182 388 L141 397 L82 484 L131 620 L237 726 Q378 636 325 532 Q283 451 182 388 Z").toPath()
private val markAntenna = PathParser().parsePathString("M151 155 Q171 106 225 117 M175 169 Q190 136 222 143 M216 175 L317 291 L393 418").toPath()

/** A label ready to show and to print. */
class RenderedLabel(val preview: ImageBitmap, val bitmap: LabelBitmap)

/**
 * Draws a [LabelLayout] at one pixel per printer dot and thresholds it to one bit. Text is bold in [textFont]; emoji
 * come from [emojiFont], a one-color face, because color emoji threshold to blobs. Band words are bold in [bandFont].
 */
class LabelRasterizer(
    private val textMeasurer: TextMeasurer,
    private val emojiFont: FontFamily,
    private val textFont: FontFamily = FontFamily.Default,
    private val bandFont: FontFamily = textFont,
) : LabelTextMeasurer {

    override fun width(text: String, size: Int, emoji: Boolean): Float =
        measure(text, size, emoji, Color.Black).let { it.getLineRight(0) - it.getLineLeft(0) }

    /** Null when the layout does not fit across the head. */
    fun render(layout: LabelLayout): RenderedLabel? {
        val ink = inkOf(draw(layout))
        val isInk = { x: Int, y: Int -> ink[y * layout.width + x] }
        val bitmap =
            if (layout.acrossHead) {
                LabelBitmap.acrossHead(layout.width, layout.height, layout.headDots, isInk)
            } else {
                LabelBitmap.fromReadingOrientation(layout.width, layout.height, layout.headDots, isInk)
            }
        return bitmap?.let { RenderedLabel(preview(layout.width, layout.height, ink), it) }
    }

    private fun measure(
        text: String,
        size: Int,
        emoji: Boolean,
        color: Color,
        font: FontFamily = if (emoji) emojiFont else textFont,
    ): TextLayoutResult = textMeasurer.measure(
        text = text,
        style =
        TextStyle(
            color = color,
            fontSize = size.sp,
            fontFamily = font,
            fontWeight = if (emoji) FontWeight.Normal else FontWeight.Bold,
        ),
        softWrap = false,
        maxLines = 1,
        density = DotDensity,
    )

    private fun draw(layout: LabelLayout): ImageBitmap {
        val image = ImageBitmap(layout.width, layout.height)
        onto(image) {
            drawRect(Color.White)
            layout.ops.filterIsInstance<LabelOp.Qr>().forEach { drawQr(it) }
            // Whatever a font does, text stays inside the margins of 12 mm stock. A card's band runs edge to edge.
            val end = if (layout.inkToEdge) 0 else LABEL_END_DOTS
            val edge = if (layout.inkToEdge) 0 else LABEL_EDGE_DOTS
            clipRect(
                left = end.toFloat(),
                top = edge.toFloat(),
                right = (layout.width - end).toFloat(),
                bottom = (layout.height - edge).toFloat(),
            ) {
                // A round label's die cut: nothing but the QR prints outside it.
                val within = Path()
                val radius = layout.clipRadius
                if (radius == null) {
                    within.addRect(Rect(Offset.Zero, size))
                } else {
                    within.addOval(Rect(Offset(layout.width / 2f, layout.height / 2f), radius.toFloat()))
                }
                clipPath(within) {
                    for (op in layout.ops) {
                        when (op) {
                            is LabelOp.Qr -> Unit
                            is LabelOp.Band -> drawBand(op)
                            is LabelOp.Text -> drawRuns(op)
                            is LabelOp.Mark -> drawMark(op)
                        }
                    }
                }
            }
        }
        return image
    }

    private fun onto(image: ImageBitmap, block: DrawScope.() -> Unit) {
        CanvasDrawScope()
            .draw(
                density = DotDensity,
                layoutDirection = LayoutDirection.Ltr,
                canvas = Canvas(image),
                size = Size(image.width.toFloat(), image.height.toFloat()),
                block = block,
            )
    }

    private fun DrawScope.drawQr(op: LabelOp.Qr) {
        val dots = op.dotsPerModule.toFloat()
        for (row in 0 until op.modules.size) {
            for (column in 0 until op.modules.size) {
                if (op.modules.isDark(row, column)) {
                    drawRect(Color.Black, Offset(op.x + column * dots, op.y + row * dots), Size(dots, dots))
                }
            }
        }
    }

    /** Runs drawn one after another, each with its vertical middle on the line, as PIL's "lm" anchor does. */
    private fun DrawScope.drawRuns(op: LabelOp.Text) {
        var x = op.x.toFloat()
        for (run in labelRuns(op.text)) {
            val measured = measure(run.text, op.size, run.emoji, Color.Black)
            drawText(measured, topLeft = Offset(x, op.yCenter - measured.size.height / 2f))
            x += measured.getLineRight(0) - measured.getLineLeft(0)
        }
    }

    private fun DrawScope.drawBand(op: LabelOp.Band) {
        drawRect(Color.Black, Offset(op.x.toFloat(), op.y.toFloat()), Size(op.width.toFloat(), op.height.toFloat()))
        val font = if (op.condensed) bandFont else textFont
        val measured = measure(op.text, op.size, emoji = false, color = Color.White, font = font)
        val textWidth = measured.getLineRight(0) - measured.getLineLeft(0)
        val squeeze = minOf(1f, (op.width - 2 * op.side) / maxOf(1f, textWidth))
        val left = op.x + (op.width - textWidth * squeeze) / 2f
        val top = op.y + op.height / 2f - (measured.firstBaseline - HALF_CAP_HEIGHT_EMS * op.size)
        withTransform({
            translate(left, top)
            scale(squeeze, 1f, pivot = Offset.Zero)
        }) {
            drawText(measured, topLeft = Offset.Zero)
        }
    }

    private fun DrawScope.drawMark(op: LabelOp.Mark) {
        val slot = round(MARK_UNITS_WIDE / MARK_UNITS_TALL * op.height)
        val factor = op.height / MARK_HEIGHT
        val color = if (op.white) Color.White else Color.Black
        val stroke = Stroke(width = maxOf(29f, 1f / factor), cap = StrokeCap.Round)
        withTransform({
            translate(op.right - slot / 2f, (op.bottom - op.height).toFloat())
            scale(factor, factor, pivot = Offset.Zero)
            translate(-MARK_CENTER, -MARK_TOP)
        }) {
            drawPath(markFace, color)
            for (direction in listOf(1f, -1f)) {
                withTransform({ scale(direction, 1f, pivot = Offset(MARK_CENTER, 0f)) }) {
                    drawPath(markEye, color)
                    drawPath(markAntenna, color, style = stroke)
                    drawCircle(color, 17f, Offset(216f, 175f))
                }
            }
        }
    }

    private fun inkOf(image: ImageBitmap): BooleanArray {
        val pixels = IntArray(image.width * image.height)
        image.readPixels(pixels)
        return BooleanArray(pixels.size) { index ->
            val pixel = pixels[index]
            val luminance =
                (pixel shr RED_SHIFT and CHANNEL_MASK) * RED_WEIGHT +
                    (pixel shr GREEN_SHIFT and CHANNEL_MASK) * GREEN_WEIGHT +
                    (pixel and CHANNEL_MASK) * BLUE_WEIGHT
            luminance < INK_BELOW * WEIGHT_TOTAL
        }
    }

    /** What the printer gets, dot for dot, rather than the smoothed drawing it was thresholded from. */
    private fun preview(width: Int, height: Int, ink: BooleanArray): ImageBitmap {
        val image = ImageBitmap(width, height)
        onto(image) {
            drawRect(Color.White)
            for (y in 0 until height) {
                var x = 0
                while (x < width) {
                    val start = x
                    while (x < width && ink[y * width + x]) x++
                    if (x > start) {
                        drawRect(Color.Black, Offset(start.toFloat(), y.toFloat()), Size((x - start).toFloat(), 1f))
                    }
                    x++
                }
            }
        }
        return image
    }
}
