// SPDX-FileCopyrightText: MailCraft contributors
// SPDX-License-Identifier: MIT OR Apache-2.0

package work.mailcraft.personal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The same eight-tooth outline is used on every screen. Scale it to the icon at draw time.
private val gearOutline = buildList {
    val tooth = listOf(-0.26 to 8.0, -0.17 to 10.2, 0.17 to 10.2, 0.26 to 8.0)
    repeat(8) { index ->
        for ((step, radius) in tooth) {
            val angle = (index + step) * Math.PI / 4
            add(
                Offset(
                    (12 + radius * kotlin.math.cos(angle)).toFloat(),
                    (12 + radius * kotlin.math.sin(angle)).toFloat(),
                )
            )
        }
    }
}

internal enum class LineGlyph {
    Inbox,
    Key,
    Search,
    Folder,
    Bell,
    Settings,
    SignOut,
    Lock,
    SystemTheme,
    Sun,
    Moon,
    Refresh,
    Update,
    Back,
    Copy,
    Clock,
    Shield,
    ChevronRight,
    Close,
}

@Composable
internal fun AccessibleIconAction(
    glyph: LineGlyph,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = contentDescription,
                    onClick = onClick,
                )
                .clearAndSetSemantics {
                    this.contentDescription = contentDescription
                    this.role = Role.Button
                },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph = glyph, tint = tint, size = 20.dp)
    }
}

@Composable
internal fun GlyphIcon(glyph: LineGlyph, tint: Color, size: Dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val s =
            Stroke(
                width = (w * 0.085f).coerceAtLeast(1.6.dp.toPx()),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
        fun pt(x: Float, y: Float) = Offset(w * (x / 24f), h * (y / 24f))

        when (glyph) {
            LineGlyph.Inbox -> {
                val tray =
                    Path().apply {
                        moveTo(w * 2f / 24f, h * 12f / 24f)
                        lineTo(w * 8f / 24f, h * 12f / 24f)
                        lineTo(w * 10f / 24f, h * 15f / 24f)
                        lineTo(w * 14f / 24f, h * 15f / 24f)
                        lineTo(w * 16f / 24f, h * 12f / 24f)
                        lineTo(w * 22f / 24f, h * 12f / 24f)
                    }
                val box =
                    Path().apply {
                        moveTo(w * 5.5f / 24f, h * 5f / 24f)
                        lineTo(w * 18.5f / 24f, h * 5f / 24f)
                        lineTo(w * 22f / 24f, h * 12f / 24f)
                        lineTo(w * 22f / 24f, h * 19f / 24f)
                        lineTo(w * 2f / 24f, h * 19f / 24f)
                        lineTo(w * 2f / 24f, h * 12f / 24f)
                        close()
                    }
                drawPath(box, tint, style = s)
                drawPath(tray, tint, style = s)
            }
            LineGlyph.Key -> {
                drawCircle(tint, radius = w * 4.2f / 24f, center = pt(7.5f, 15.5f), style = s)
                drawLine(
                    tint,
                    pt(10.8f, 12.2f),
                    pt(20.5f, 2.5f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    tint,
                    pt(16.5f, 6.5f),
                    pt(19.5f, 9.5f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    tint,
                    pt(19f, 4f),
                    pt(21.5f, 6.5f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
            }
            LineGlyph.Search -> {
                drawCircle(tint, radius = w * 6.8f / 24f, center = pt(10.8f, 10.8f), style = s)
                drawLine(
                    tint,
                    pt(15.8f, 15.8f),
                    pt(20.5f, 20.5f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
            }
            LineGlyph.Folder -> {
                val p =
                    Path().apply {
                        moveTo(w * 3f / 24f, h * 6f / 24f)
                        lineTo(w * 9.5f / 24f, h * 6f / 24f)
                        lineTo(w * 11.5f / 24f, h * 8.5f / 24f)
                        lineTo(w * 21f / 24f, h * 8.5f / 24f)
                        lineTo(w * 21f / 24f, h * 19f / 24f)
                        lineTo(w * 3f / 24f, h * 19f / 24f)
                        close()
                    }
                drawPath(p, tint, style = s)
            }
            LineGlyph.Settings -> {
                val gear = Path()
                gearOutline.forEachIndexed { i, offset ->
                    val point = pt(offset.x, offset.y)
                    if (i == 0) gear.moveTo(point.x, point.y) else gear.lineTo(point.x, point.y)
                }
                gear.close()
                drawPath(gear, tint, style = s)
                drawCircle(tint, w * 3.3f / 24f, center, style = s)
            }
            LineGlyph.SignOut -> {
                val frame =
                    Path().apply {
                        moveTo(w * .5f, h * .125f)
                        lineTo(w * .125f, h * .125f)
                        lineTo(w * .125f, h * .875f)
                        lineTo(w * .5f, h * .875f)
                    }
                drawPath(frame, tint, style = s)
                drawLine(tint, pt(9f, 12f), pt(21f, 12f), s.width, StrokeCap.Round)
                drawLine(tint, pt(17f, 8f), pt(21f, 12f), s.width, StrokeCap.Round)
                drawLine(tint, pt(17f, 16f), pt(21f, 12f), s.width, StrokeCap.Round)
            }
            LineGlyph.Bell -> {
                val bell =
                    Path().apply {
                        moveTo(w * .14f, h * .76f)
                        cubicTo(w * .32f, h * .60f, w * .09f, h * .13f, w * .5f, h * .13f)
                        cubicTo(w * .91f, h * .13f, w * .68f, h * .60f, w * .86f, h * .76f)
                        close()
                    }
                drawPath(bell, tint, style = s)
                drawLine(
                    tint,
                    pt(11f, 21f),
                    pt(13f, 21f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
            }
            LineGlyph.Lock -> {
                drawRoundRect(
                    color = tint,
                    topLeft = pt(4.5f, 11f),
                    size = Size(w * 15f / 24f, h * 10f / 24f),
                    cornerRadius = CornerRadius(w * 2.2f / 24f),
                    style = s,
                )
                val shackle =
                    Path().apply {
                        moveTo(w * 8f / 24f, h * 11f / 24f)
                        lineTo(w * 8f / 24f, h * 7.5f / 24f)
                        cubicTo(
                            w * 8f / 24f,
                            h * 4f / 24f,
                            w * 16f / 24f,
                            h * 4f / 24f,
                            w * 16f / 24f,
                            h * 7.5f / 24f,
                        )
                        lineTo(w * 16f / 24f, h * 11f / 24f)
                    }
                drawPath(shackle, tint, style = s)
            }
            LineGlyph.SystemTheme -> {
                drawCircle(tint, radius = w * .39f, style = s)
                drawArc(
                    tint,
                    startAngle = 90f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = pt(3f, 3f),
                    size = Size(w * .75f, h * .75f),
                )
            }
            LineGlyph.Sun -> {
                drawCircle(tint, radius = w * 4f / 24f, center = pt(12f, 12f), style = s)
                val rays =
                    listOf(
                        pt(12f, 2.5f) to pt(12f, 5f),
                        pt(12f, 19f) to pt(12f, 21.5f),
                        pt(2.5f, 12f) to pt(5f, 12f),
                        pt(19f, 12f) to pt(21.5f, 12f),
                        pt(5.2f, 5.2f) to pt(7f, 7f),
                        pt(17f, 17f) to pt(18.8f, 18.8f),
                        pt(18.8f, 5.2f) to pt(17f, 7f),
                        pt(7f, 17f) to pt(5.2f, 18.8f),
                    )
                rays.forEach { (a, b) ->
                    drawLine(tint, a, b, strokeWidth = s.width, cap = StrokeCap.Round)
                }
            }
            LineGlyph.Moon -> {
                val p =
                    Path().apply {
                        moveTo(w * 19.8f / 24f, h * 14.2f / 24f)
                        cubicTo(
                            w * 18.2f / 24f,
                            h * 18.5f / 24f,
                            w * 13.5f / 24f,
                            h * 21f / 24f,
                            w * 9f / 24f,
                            h * 19.6f / 24f,
                        )
                        cubicTo(
                            w * 4.5f / 24f,
                            h * 18.2f / 24f,
                            w * 2.5f / 24f,
                            h * 13.2f / 24f,
                            w * 4.3f / 24f,
                            h * 8.8f / 24f,
                        )
                        cubicTo(
                            w * 5.6f / 24f,
                            h * 5.5f / 24f,
                            w * 8.8f / 24f,
                            h * 3.6f / 24f,
                            w * 12.2f / 24f,
                            h * 3.8f / 24f,
                        )
                        cubicTo(
                            w * 10.2f / 24f,
                            h * 7.2f / 24f,
                            w * 10.8f / 24f,
                            h * 11.8f / 24f,
                            w * 14.2f / 24f,
                            h * 13.8f / 24f,
                        )
                        cubicTo(
                            w * 16f / 24f,
                            h * 14.8f / 24f,
                            w * 18f / 24f,
                            h * 14.9f / 24f,
                            w * 19.8f / 24f,
                            h * 14.2f / 24f,
                        )
                        close()
                    }
                drawPath(p, tint, style = s)
            }
            LineGlyph.Update -> {
                drawLine(
                    tint,
                    pt(12f, 3f),
                    pt(12f, 15f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
                drawPath(
                    Path().apply {
                        moveTo(w * 7f / 24f, h * 10f / 24f)
                        lineTo(w / 2f, h * 15f / 24f)
                        lineTo(w * 17f / 24f, h * 10f / 24f)
                    },
                    tint,
                    style = s,
                )
                drawLine(
                    tint,
                    pt(5f, 20f),
                    pt(19f, 20f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
            }
            LineGlyph.Refresh -> {
                drawArc(
                    color = tint,
                    startAngle = -140f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = pt(4f, 4f),
                    size = Size(w * 16f / 24f, h * 16f / 24f),
                    style = s,
                )
                val head =
                    Path().apply {
                        moveTo(w * 16.5f / 24f, h * 3.5f / 24f)
                        lineTo(w * 20f / 24f, h * 7.5f / 24f)
                        lineTo(w * 15f / 24f, h * 8f / 24f)
                    }
                drawPath(head, tint, style = s)
            }
            LineGlyph.Back -> {
                drawLine(
                    tint,
                    pt(19f, 12f),
                    pt(5.5f, 12f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
                val arrow =
                    Path().apply {
                        moveTo(w * 11.5f / 24f, h * 6f / 24f)
                        lineTo(w * 5.5f / 24f, h * 12f / 24f)
                        lineTo(w * 11.5f / 24f, h * 18f / 24f)
                    }
                drawPath(arrow, tint, style = s)
            }
            LineGlyph.Copy -> {
                drawRoundRect(
                    color = tint,
                    topLeft = pt(9f, 9f),
                    size = Size(w * 12f / 24f, h * 12f / 24f),
                    cornerRadius = CornerRadius(w * 2f / 24f),
                    style = s,
                )
                val back =
                    Path().apply {
                        moveTo(w * 6f / 24f, h * 15f / 24f)
                        lineTo(w * 4.5f / 24f, h * 15f / 24f)
                        lineTo(w * 4.5f / 24f, h * 4.5f / 24f)
                        lineTo(w * 15f / 24f, h * 4.5f / 24f)
                        lineTo(w * 15f / 24f, h * 6f / 24f)
                    }
                drawPath(back, tint, style = s)
            }
            LineGlyph.Clock -> {
                drawCircle(tint, radius = w * 8.5f / 24f, center = pt(12f, 12f), style = s)
                drawLine(
                    tint,
                    pt(12f, 7.5f),
                    pt(12f, 12f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    tint,
                    pt(12f, 12f),
                    pt(15.5f, 14f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
            }
            LineGlyph.Shield -> {
                val p =
                    Path().apply {
                        moveTo(w * 12f / 24f, h * 3f / 24f)
                        lineTo(w * 19.5f / 24f, h * 6f / 24f)
                        lineTo(w * 19.5f / 24f, h * 12.2f / 24f)
                        cubicTo(
                            w * 19.5f / 24f,
                            h * 16.8f / 24f,
                            w * 16f / 24f,
                            h * 19.8f / 24f,
                            w * 12f / 24f,
                            h * 21.2f / 24f,
                        )
                        cubicTo(
                            w * 8f / 24f,
                            h * 19.8f / 24f,
                            w * 4.5f / 24f,
                            h * 16.8f / 24f,
                            w * 4.5f / 24f,
                            h * 12.2f / 24f,
                        )
                        lineTo(w * 4.5f / 24f, h * 6f / 24f)
                        close()
                    }
                drawPath(p, tint, style = s)
            }
            LineGlyph.ChevronRight -> {
                val p =
                    Path().apply {
                        moveTo(w * 9.5f / 24f, h * 6.5f / 24f)
                        lineTo(w * 15f / 24f, h * 12f / 24f)
                        lineTo(w * 9.5f / 24f, h * 17.5f / 24f)
                    }
                drawPath(p, tint, style = s)
            }
            LineGlyph.Close -> {
                drawLine(
                    tint,
                    pt(6.5f, 6.5f),
                    pt(17.5f, 17.5f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    tint,
                    pt(17.5f, 6.5f),
                    pt(6.5f, 17.5f),
                    strokeWidth = s.width,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}
