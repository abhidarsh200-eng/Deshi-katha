package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.Xml
import androidx.core.graphics.PathParser
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

/**
 * Pure-Kotlin lightweight SVG-to-Bitmap rasterizer using Android's built-in
 * `XmlPullParser` + `PathParser`. Supports `<svg>`, `<g>`, `<path>`, `<rect>`,
 * `<circle>`, `<ellipse>`, `<line>`, `<polygon>`, `<polyline>`, viewBox scaling,
 * basic `transform` (`translate`, `scale`, `rotate`), hex/rgb/named colors, and fill/stroke styles.
 */
object CustomSvgRasterizer {

    private data class DrawStyle(
        val fillColor: Int? = Color.BLACK,
        val strokeColor: Int? = null,
        val strokeWidth: Float = 1f,
        val fillOpacity: Float = 1f,
        val strokeOpacity: Float = 1f,
        val opacity: Float = 1f
    )

    fun rasterizeSvgToBitmap(svgText: String, targetSizePx: Int = 512): Bitmap? {
        val cleanSvg = svgText.trim()
        if (cleanSvg.isEmpty() || !cleanSvg.contains("<svg", ignoreCase = true)) return null

        return runCatching {
            val parser = Xml.newPullParser().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                setInput(StringReader(cleanSvg))
            }

            var viewMinX = 0f
            var viewMinY = 0f
            var viewW = 256f
            var viewH = 256f
            var rootParsed = false

            val outSize = targetSizePx.coerceIn(128, 768)
            var bitmap = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
            var canvas = Canvas(bitmap)

            val styleStack = ArrayDeque<DrawStyle>().apply { addLast(DrawStyle()) }
            val matrixStack = ArrayDeque<Int>()
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name.lowercase()
                        if (tag == "svg" && !rootParsed) {
                            rootParsed = true
                            val vb = parser.getAttributeValue(null, "viewBox")
                            val rawW = parseNumber(parser.getAttributeValue(null, "width")) ?: 256f
                            val rawH = parseNumber(parser.getAttributeValue(null, "height")) ?: 256f
                            if (!vb.isNullOrBlank()) {
                                val parts = vb.trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
                                if (parts.size == 4 && parts[2] > 0f && parts[3] > 0f) {
                                    viewMinX = parts[0]
                                    viewMinY = parts[1]
                                    viewW = parts[2]
                                    viewH = parts[3]
                                }
                            } else if (rawW > 0f && rawH > 0f) {
                                viewW = rawW
                                viewH = rawH
                            }
                            val aspect = (viewW / viewH).coerceIn(0.35f, 2.8f)
                            val bmpW = if (aspect >= 1f) outSize else (outSize * aspect).toInt().coerceAtLeast(64)
                            val bmpH = if (aspect >= 1f) (outSize / aspect).toInt().coerceAtLeast(64) else outSize
                            if (bmpW != bitmap.width || bmpH != bitmap.height) {
                                bitmap.recycle()
                                bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                                canvas = Canvas(bitmap)
                            }
                            canvas.save()
                            canvas.scale(bmpW / viewW, bmpH / viewH)
                            canvas.translate(-viewMinX, -viewMinY)
                        }

                        val inherited = styleStack.last()
                        val merged = mergeStyle(inherited, parser)
                        styleStack.addLast(merged)

                        val saveDepth = canvas.save()
                        matrixStack.addLast(saveDepth)
                        parser.getAttributeValue(null, "transform")?.let { applySvgTransform(canvas, it) }

                        val shapePath: Path? = when (tag) {
                            "path" -> parser.getAttributeValue(null, "d")?.let { d ->
                                runCatching { PathParser.createPathFromPathData(d) }.getOrNull()
                            }
                            "rect" -> {
                                val x = parseNumber(parser.getAttributeValue(null, "x")) ?: 0f
                                val y = parseNumber(parser.getAttributeValue(null, "y")) ?: 0f
                                val w = parseNumber(parser.getAttributeValue(null, "width")) ?: 0f
                                val h = parseNumber(parser.getAttributeValue(null, "height")) ?: 0f
                                val rx = parseNumber(parser.getAttributeValue(null, "rx")) ?: 0f
                                val ry = parseNumber(parser.getAttributeValue(null, "ry")) ?: rx
                                if (w > 0f && h > 0f) {
                                    Path().apply { addRoundRect(RectF(x, y, x + w, y + h), rx, ry, Path.Direction.CW) }
                                } else null
                            }
                            "circle" -> {
                                val cx = parseNumber(parser.getAttributeValue(null, "cx")) ?: 0f
                                val cy = parseNumber(parser.getAttributeValue(null, "cy")) ?: 0f
                                val r = parseNumber(parser.getAttributeValue(null, "r")) ?: 0f
                                if (r > 0f) Path().apply { addCircle(cx, cy, r, Path.Direction.CW) } else null
                            }
                            "ellipse" -> {
                                val cx = parseNumber(parser.getAttributeValue(null, "cx")) ?: 0f
                                val cy = parseNumber(parser.getAttributeValue(null, "cy")) ?: 0f
                                val rx = parseNumber(parser.getAttributeValue(null, "rx")) ?: 0f
                                val ry = parseNumber(parser.getAttributeValue(null, "ry")) ?: 0f
                                if (rx > 0f && ry > 0f) {
                                    Path().apply { addOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), Path.Direction.CW) }
                                } else null
                            }
                            "line" -> {
                                val x1 = parseNumber(parser.getAttributeValue(null, "x1")) ?: 0f
                                val y1 = parseNumber(parser.getAttributeValue(null, "y1")) ?: 0f
                                val x2 = parseNumber(parser.getAttributeValue(null, "x2")) ?: 0f
                                val y2 = parseNumber(parser.getAttributeValue(null, "y2")) ?: 0f
                                Path().apply {
                                    moveTo(x1, y1)
                                    lineTo(x2, y2)
                                }
                            }
                            "polygon", "polyline" -> {
                                val pts = parser.getAttributeValue(null, "points")
                                    ?.trim()
                                    ?.split(Regex("[\\s,]+"))
                                    ?.mapNotNull { it.toFloatOrNull() }
                                    .orEmpty()
                                if (pts.size >= 4) {
                                    Path().apply {
                                        moveTo(pts[0], pts[1])
                                        var i = 2
                                        while (i + 1 < pts.size) {
                                            lineTo(pts[i], pts[i + 1])
                                            i += 2
                                        }
                                        if (tag == "polygon") close()
                                    }
                                } else null
                            }
                            "text" -> {
                                val tx = parseNumber(parser.getAttributeValue(null, "x")) ?: 0f
                                val ty = parseNumber(parser.getAttributeValue(null, "y")) ?: 0f
                                val fontSize = parseNumber(parser.getAttributeValue(null, "font-size")) ?: 18f
                                val anchor = parser.getAttributeValue(null, "text-anchor")?.trim()?.lowercase()
                                val weight = parser.getAttributeValue(null, "font-weight")?.trim()?.lowercase()
                                val textContent = runCatching { parser.nextText() }.getOrNull()?.trim().orEmpty()
                                if (textContent.isNotEmpty()) {
                                    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        val fillCol = merged.fillColor ?: Color.parseColor("#78350F")
                                        val a = ((Color.alpha(fillCol) / 255f) * merged.fillOpacity * merged.opacity * 255f)
                                            .toInt().coerceIn(0, 255)
                                        color = Color.argb(a, Color.red(fillCol), Color.green(fillCol), Color.blue(fillCol))
                                        textSize = fontSize
                                        isFakeBoldText = weight == "bold" || (weight?.toIntOrNull() ?: 400) >= 600
                                        textAlign = when (anchor) {
                                            "middle" -> Paint.Align.CENTER
                                            "end" -> Paint.Align.RIGHT
                                            else -> Paint.Align.LEFT
                                        }
                                    }
                                    canvas.drawText(textContent, tx, ty, textPaint)
                                }
                                // nextText() consumed END_TAG for <text>; pop style/matrix stacks now
                                if (styleStack.size > 1) styleStack.removeLast()
                                if (matrixStack.isNotEmpty()) {
                                    canvas.restoreToCount(matrixStack.removeLast())
                                }
                                null
                            }
                            else -> null
                        }

                        if (shapePath != null) {
                            if (tag != "line" && tag != "polyline" && merged.fillColor != null) {
                                val a = ((Color.alpha(merged.fillColor) / 255f) * merged.fillOpacity * merged.opacity * 255f)
                                    .toInt().coerceIn(0, 255)
                                if (a > 0) {
                                    fillPaint.color = Color.argb(
                                        a,
                                        Color.red(merged.fillColor),
                                        Color.green(merged.fillColor),
                                        Color.blue(merged.fillColor)
                                    )
                                    canvas.drawPath(shapePath, fillPaint)
                                }
                            }
                            if (merged.strokeColor != null && merged.strokeWidth > 0f) {
                                val a = ((Color.alpha(merged.strokeColor) / 255f) * merged.strokeOpacity * merged.opacity * 255f)
                                    .toInt().coerceIn(0, 255)
                                if (a > 0) {
                                    strokePaint.color = Color.argb(
                                        a,
                                        Color.red(merged.strokeColor),
                                        Color.green(merged.strokeColor),
                                        Color.blue(merged.strokeColor)
                                    )
                                    strokePaint.strokeWidth = merged.strokeWidth
                                    canvas.drawPath(shapePath, strokePaint)
                                }
                            }
                        }
                    }

                    XmlPullParser.END_TAG -> {
                        if (styleStack.size > 1) styleStack.removeLast()
                        if (matrixStack.isNotEmpty()) {
                            canvas.restoreToCount(matrixStack.removeLast())
                        }
                    }
                }
                eventType = parser.next()
            }
            bitmap
        }.getOrNull()
    }

    private fun mergeStyle(parent: DrawStyle, parser: XmlPullParser): DrawStyle {
        val attrMap = mutableMapOf<String, String>()
        for (i in 0 until parser.attributeCount) {
            attrMap[parser.getAttributeName(i).lowercase()] = parser.getAttributeValue(i)
        }
        attrMap["style"]?.split(';')?.forEach { decl ->
            val colon = decl.indexOf(':')
            if (colon > 0) {
                val k = decl.substring(0, colon).trim().lowercase()
                val v = decl.substring(colon + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) attrMap[k] = v
            }
        }

        val fillColor = attrMap["fill"]?.let { parseSvgColor(it) } ?: parent.fillColor
        val fillNone = attrMap["fill"]?.trim()?.equals("none", ignoreCase = true) == true
        val strokeRaw = attrMap["stroke"]
        val strokeNone = strokeRaw?.trim()?.equals("none", ignoreCase = true) == true
        val strokeColor = if (strokeNone) null else strokeRaw?.let { parseSvgColor(it) } ?: parent.strokeColor
        val strokeWidth = attrMap["stroke-width"]?.let { parseNumber(it) } ?: parent.strokeWidth
        val opacity = attrMap["opacity"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: parent.opacity
        val fillOp = attrMap["fill-opacity"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: parent.fillOpacity
        val strokeOp = attrMap["stroke-opacity"]?.toFloatOrNull()?.coerceIn(0f, 1f) ?: parent.strokeOpacity

        return parent.copy(
            fillColor = if (fillNone) null else fillColor,
            strokeColor = strokeColor,
            strokeWidth = strokeWidth,
            opacity = opacity,
            fillOpacity = fillOp,
            strokeOpacity = strokeOp
        )
    }

    private fun applySvgTransform(canvas: Canvas, transform: String) {
        val cmdRegex = Regex("(translate|scale|rotate|matrix)\\s*\\(([^)]*)\\)", RegexOption.IGNORE_CASE)
        cmdRegex.findAll(transform).forEach { match ->
            val cmd = match.groupValues[1].lowercase()
            val args = match.groupValues[2].trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
            when (cmd) {
                "translate" -> if (args.isNotEmpty()) {
                    canvas.translate(args[0], args.getOrElse(1) { 0f })
                }
                "scale" -> if (args.isNotEmpty()) {
                    canvas.scale(args[0], args.getOrElse(1) { args[0] })
                }
                "rotate" -> if (args.isNotEmpty()) {
                    if (args.size >= 3) canvas.rotate(args[0], args[1], args[2]) else canvas.rotate(args[0])
                }
                "matrix" -> if (args.size >= 6) {
                    val m = Matrix().apply {
                        setValues(
                            floatArrayOf(
                                args[0], args[2], args[4],
                                args[1], args[3], args[5],
                                0f, 0f, 1f
                            )
                        )
                    }
                    canvas.concat(m)
                }
            }
        }
    }

    private fun parseNumber(raw: String?): Float? {
        val clean = raw?.trim()?.replace(Regex("(px|pt|dp|em)$", RegexOption.IGNORE_CASE), "") ?: return null
        return clean.toFloatOrNull()
    }

    private fun parseSvgColor(raw: String): Int? {
        val s = raw.trim().lowercase()
        if (s == "none" || s == "transparent") return null
        if (s.startsWith("#")) {
            val hex = s.drop(1)
            val expanded = if (hex.length == 3) {
                "#${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}"
            } else s
            return runCatching { Color.parseColor(expanded) }.getOrNull()
        }
        if (s.startsWith("rgb(")) {
            val parts = s.removePrefix("rgb(").removeSuffix(")").split(',').mapNotNull { it.trim().toIntOrNull() }
            if (parts.size == 3) {
                return Color.rgb(parts[0].coerceIn(0, 255), parts[1].coerceIn(0, 255), parts[2].coerceIn(0, 255))
            }
        }
        return when (s) {
            "black" -> Color.BLACK
            "white" -> Color.WHITE
            "red" -> Color.RED
            "green" -> Color.parseColor("#16A34A")
            "blue" -> Color.BLUE
            "yellow" -> Color.YELLOW
            "orange" -> Color.parseColor("#F97316")
            "gold" -> Color.parseColor("#FACC15")
            "pink" -> Color.parseColor("#EC4899")
            "purple" -> Color.parseColor("#9333EA")
            "cyan" -> Color.CYAN
            "gray", "grey" -> Color.GRAY
            "brown" -> Color.parseColor("#92400E")
            else -> runCatching { Color.parseColor(s) }.getOrNull()
        }
    }
}
