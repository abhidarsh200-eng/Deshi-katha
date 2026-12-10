package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * Safe, Infinite Self-Building 2.5D/3D Vector Blueprint Engine (Zero eval(), 100% Canvas-safe).
 *
 * Parses strictly-validated declarative JSON blueprints in a normalized 200x200 coordinate space
 * containing layered shapes (`roundRect`, `circle`, `ellipse`, `polygon`, `line`, `arc`) with
 * solid or 2-stop `linearGradient` / `radialGradient` fills, strokes, shadowBlur depth, rotation,
 * and opacity — rendering cleanly on both Live Preview and 1080p MP4 Export canvases.
 */
object VectorBlueprintEngine {

    const val VIEWBOX_SIZE = 200f
    private const val MIN_COORD = -60f
    private const val MAX_COORD = 260f
    private const val MAX_SHAPES = 48
    private const val MAX_POLY_POINTS = 24

    sealed interface BlueprintFill {
        data class Solid(val color: Int) : BlueprintFill
        data class LinearGrad(
            val startColor: Int,
            val endColor: Int,
            val x1: Float,
            val y1: Float,
            val x2: Float,
            val y2: Float
        ) : BlueprintFill

        data class RadialGrad(
            val innerColor: Int,
            val outerColor: Int,
            val cx: Float,
            val cy: Float,
            val r: Float
        ) : BlueprintFill
    }

    sealed interface BlueprintShape {
        val fill: BlueprintFill?
        val stroke: Int?
        val lineWidth: Float
        val shadowBlur: Float
        val rotation: Float
        val opacity: Float
        fun pivotX(): Float
        fun pivotY(): Float

        data class RoundRect(
            val x: Float,
            val y: Float,
            val w: Float,
            val h: Float,
            val r: Float,
            override val fill: BlueprintFill?,
            override val stroke: Int?,
            override val lineWidth: Float,
            override val shadowBlur: Float,
            override val rotation: Float,
            override val opacity: Float
        ) : BlueprintShape {
            override fun pivotX(): Float = x + w * 0.5f
            override fun pivotY(): Float = y + h * 0.5f
        }

        data class Circle(
            val cx: Float,
            val cy: Float,
            val r: Float,
            override val fill: BlueprintFill?,
            override val stroke: Int?,
            override val lineWidth: Float,
            override val shadowBlur: Float,
            override val rotation: Float,
            override val opacity: Float
        ) : BlueprintShape {
            override fun pivotX(): Float = cx
            override fun pivotY(): Float = cy
        }

        data class Ellipse(
            val cx: Float,
            val cy: Float,
            val rx: Float,
            val ry: Float,
            override val fill: BlueprintFill?,
            override val stroke: Int?,
            override val lineWidth: Float,
            override val shadowBlur: Float,
            override val rotation: Float,
            override val opacity: Float
        ) : BlueprintShape {
            override fun pivotX(): Float = cx
            override fun pivotY(): Float = cy
        }

        data class Polygon(
            val points: List<Pair<Float, Float>>,
            override val fill: BlueprintFill?,
            override val stroke: Int?,
            override val lineWidth: Float,
            override val shadowBlur: Float,
            override val rotation: Float,
            override val opacity: Float
        ) : BlueprintShape {
            override fun pivotX(): Float = points.map { it.first }.average().toFloat()
            override fun pivotY(): Float = points.map { it.second }.average().toFloat()
        }

        data class Line(
            val x1: Float,
            val y1: Float,
            val x2: Float,
            val y2: Float,
            override val stroke: Int?,
            override val lineWidth: Float,
            override val shadowBlur: Float,
            override val rotation: Float,
            override val opacity: Float
        ) : BlueprintShape {
            override val fill: BlueprintFill? = null
            override fun pivotX(): Float = (x1 + x2) * 0.5f
            override fun pivotY(): Float = (y1 + y2) * 0.5f
        }

        data class Arc(
            val cx: Float,
            val cy: Float,
            val rx: Float,
            val ry: Float,
            val startAngle: Float,
            val sweepAngle: Float,
            val useCenter: Boolean,
            override val fill: BlueprintFill?,
            override val stroke: Int?,
            override val lineWidth: Float,
            override val shadowBlur: Float,
            override val rotation: Float,
            override val opacity: Float
        ) : BlueprintShape {
            override fun pivotX(): Float = cx
            override fun pivotY(): Float = cy
        }
    }

    data class VectorBlueprint(
        val width: Float = VIEWBOX_SIZE,
        val height: Float = VIEWBOX_SIZE,
        val shapes: List<BlueprintShape>,
        val rawJson: String
    )

    private class BlueprintRenderScratch {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val rectBuffer = RectF()
        val pathBuffer = Path()
    }

    private val threadScratch = object : ThreadLocal<BlueprintRenderScratch>() {
        override fun initialValue(): BlueprintRenderScratch = BlueprintRenderScratch()
    }

    private val fillPaint: Paint get() = threadScratch.get()!!.fillPaint
    private val strokePaint: Paint get() = threadScratch.get()!!.strokePaint
    private val shadowPaint: Paint get() = threadScratch.get()!!.shadowPaint
    private val rectBuffer: RectF get() = threadScratch.get()!!.rectBuffer
    private val pathBuffer: Path get() = threadScratch.get()!!.pathBuffer

    /**
     * Strictly parses and validates a declarative 2.5D/3D vector blueprint JSON.
     * Rejects empty/malformed/out-of-bounds payloads safely without `eval()`.
     */
    fun parseAndValidateBlueprint(rawInput: String): VectorBlueprint? {
        val cleaned = extractJsonObject(rawInput)
        if (cleaned.isBlank() || cleaned.length > 80_000) return null

        return runCatching {
            val root = JSONObject(cleaned)
            val shapesArr = root.optJSONArray("shapes") ?: return null
            if (shapesArr.length() == 0) return null

            var vbW = VIEWBOX_SIZE
            var vbH = VIEWBOX_SIZE
            val boxArr = root.optJSONArray("viewBox") ?: root.optJSONArray("coordinate_box")
            boxArr?.let { vb ->
                if (vb.length() >= 4) {
                    val w = vb.optDouble(2, 200.0).toFloat()
                    val h = vb.optDouble(3, 200.0).toFloat()
                    if (w.isFinite() && h.isFinite() && w in 32f..1024f && h in 32f..1024f) {
                        vbW = w
                        vbH = h
                    }
                }
            }

            val parsedShapes = mutableListOf<BlueprintShape>()
            val count = shapesArr.length().coerceAtMost(MAX_SHAPES)
            for (i in 0 until count) {
                val obj = shapesArr.optJSONObject(i) ?: continue
                parseShape(obj, vbW, vbH)?.let { parsedShapes.add(it) }
            }
            if (parsedShapes.isEmpty()) return null

            val canonicalObj = JSONObject().apply {
                put("version", 1)
                put("viewBox", JSONArray().apply { put(0); put(0); put(vbW.toDouble()); put(vbH.toDouble()) })
                put("shapes", shapesArr)
            }
            VectorBlueprint(
                width = vbW,
                height = vbH,
                shapes = parsedShapes,
                rawJson = canonicalObj.toString()
            )
        }.getOrNull()
    }

    private fun parseShape(obj: JSONObject, vbW: Float, vbH: Float): BlueprintShape? {
        val rawType = obj.optString("type", "").trim().lowercase()
        if (rawType.isBlank()) return null

        val strokeColor = if (obj.has("stroke") && !obj.isNull("stroke")) {
            parseHexColor(obj.optString("stroke"))
        } else null
        val lineWidth = finiteOr(obj.optDouble("lineWidth", obj.optDouble("strokeWidth", 0.0)), 0f)
            .coerceIn(0f, 18f)
        val shadowBlur = finiteOr(obj.optDouble("shadowBlur", 0.0), 0f).coerceIn(0f, 28f)
        val rotation = finiteOr(obj.optDouble("rotation", 0.0), 0f).coerceIn(-360f, 360f)
        val opacity = finiteOr(obj.optDouble("opacity", 1.0), 1f).coerceIn(0.02f, 1f)

        val defaultBounds = RectF(0f, 0f, vbW, vbH)
        val fill = parseFill(obj.opt("fill"), defaultBounds)

        return when (rawType) {
            "roundrect", "round_rect", "rect" -> {
                val x = clampCoord(obj.optDouble("x", 0.0)) ?: return null
                val y = clampCoord(obj.optDouble("y", 0.0)) ?: return null
                val w = clampPositive(obj.optDouble("w", obj.optDouble("width", Double.NaN))) ?: return null
                val h = clampPositive(obj.optDouble("h", obj.optDouble("height", Double.NaN))) ?: return null
                val r = finiteOr(obj.optDouble("r", obj.optDouble("rx", obj.optDouble("ry", 0.0))), 0f).coerceIn(0f, 120f)
                val shapedFill = parseFill(obj.opt("fill"), RectF(x, y, x + w, y + h)) ?: fill
                BlueprintShape.RoundRect(x, y, w, h, r, shapedFill, strokeColor, lineWidth, shadowBlur, rotation, opacity)
            }
            "circle" -> {
                val cx = clampCoord(obj.optDouble("cx", obj.optDouble("x", Double.NaN))) ?: return null
                val cy = clampCoord(obj.optDouble("cy", obj.optDouble("y", Double.NaN))) ?: return null
                val r = clampPositive(obj.optDouble("r", obj.optDouble("radius", Double.NaN))) ?: return null
                val shapedFill = parseFill(obj.opt("fill"), RectF(cx - r, cy - r, cx + r, cy + r)) ?: fill
                BlueprintShape.Circle(cx, cy, r, shapedFill, strokeColor, lineWidth, shadowBlur, rotation, opacity)
            }
            "ellipse", "oval" -> {
                val cx = clampCoord(obj.optDouble("cx", obj.optDouble("x", Double.NaN))) ?: return null
                val cy = clampCoord(obj.optDouble("cy", obj.optDouble("y", Double.NaN))) ?: return null
                val rx = clampPositive(obj.optDouble("rx", obj.optDouble("r", Double.NaN))) ?: return null
                val ry = clampPositive(obj.optDouble("ry", rx.toDouble())) ?: return null
                val shapedFill = parseFill(obj.opt("fill"), RectF(cx - rx, cy - ry, cx + rx, cy + ry)) ?: fill
                BlueprintShape.Ellipse(cx, cy, rx, ry, shapedFill, strokeColor, lineWidth, shadowBlur, rotation, opacity)
            }
            "polygon" -> {
                val ptsArr = obj.optJSONArray("points") ?: return null
                val pts = mutableListOf<Pair<Float, Float>>()
                val limit = ptsArr.length().coerceAtMost(MAX_POLY_POINTS)
                for (i in 0 until limit) {
                    when (val item = ptsArr.opt(i)) {
                        is JSONArray -> if (item.length() >= 2) {
                            val px = clampCoord(item.optDouble(0, Double.NaN))
                            val py = clampCoord(item.optDouble(1, Double.NaN))
                            if (px != null && py != null) pts.add(px to py)
                        }
                        is JSONObject -> {
                            val px = clampCoord(item.optDouble("x", Double.NaN))
                            val py = clampCoord(item.optDouble("y", Double.NaN))
                            if (px != null && py != null) pts.add(px to py)
                        }
                    }
                }
                if (pts.size < 3) return null
                val minX = pts.minOf { it.first }
                val minY = pts.minOf { it.second }
                val maxX = pts.maxOf { it.first }
                val maxY = pts.maxOf { it.second }
                val shapedFill = parseFill(obj.opt("fill"), RectF(minX, minY, maxX, maxY)) ?: fill
                BlueprintShape.Polygon(pts, shapedFill, strokeColor, lineWidth, shadowBlur, rotation, opacity)
            }
            "line" -> {
                val x1 = clampCoord(obj.optDouble("x1", Double.NaN)) ?: return null
                val y1 = clampCoord(obj.optDouble("y1", Double.NaN)) ?: return null
                val x2 = clampCoord(obj.optDouble("x2", Double.NaN)) ?: return null
                val y2 = clampCoord(obj.optDouble("y2", Double.NaN)) ?: return null
                val effStroke = strokeColor ?: (fill as? BlueprintFill.Solid)?.color ?: Color.parseColor("#1E1B2E")
                val effWidth = if (lineWidth > 0f) lineWidth else 4f
                BlueprintShape.Line(x1, y1, x2, y2, effStroke, effWidth, shadowBlur, rotation, opacity)
            }
            "arc" -> {
                val cx = clampCoord(obj.optDouble("cx", obj.optDouble("x", Double.NaN))) ?: return null
                val cy = clampCoord(obj.optDouble("cy", obj.optDouble("y", Double.NaN))) ?: return null
                val rx = clampPositive(obj.optDouble("rx", obj.optDouble("r", Double.NaN))) ?: return null
                val ry = clampPositive(obj.optDouble("ry", obj.optDouble("r", rx.toDouble()))) ?: return null
                val startAngle = finiteOr(obj.optDouble("startAngle", 0.0), 0f).coerceIn(-360f, 360f)
                val sweepAngle = finiteOr(
                    if (obj.has("sweepAngle")) obj.optDouble("sweepAngle", 180.0)
                    else obj.optDouble("endAngle", startAngle + 180.0) - startAngle,
                    180f
                ).coerceIn(-360f, 360f)
                val useCenter = obj.optBoolean("useCenter", obj.optBoolean("closed", fill != null))
                val shapedFill = parseFill(obj.opt("fill"), RectF(cx - rx, cy - ry, cx + rx, cy + ry)) ?: fill
                BlueprintShape.Arc(cx, cy, rx, ry, startAngle, sweepAngle, useCenter, shapedFill, strokeColor, lineWidth, shadowBlur, rotation, opacity)
            }
            else -> null
        }
    }

    private fun parseFill(rawFill: Any?, bounds: RectF): BlueprintFill? {
        if (rawFill == null || rawFill == JSONObject.NULL) return null
        if (rawFill is String) {
            val s = rawFill.trim()
            if (s.equals("none", true) || s.equals("transparent", true) || s.isBlank()) return null
            return parseHexColor(s)?.let { BlueprintFill.Solid(it) }
        }
        if (rawFill is JSONObject) {
            val type = rawFill.optString("type", "linearGradient").trim().lowercase()
            val colorsArr = rawFill.optJSONArray("colors") ?: rawFill.optJSONArray("stops")
            val c1 = parseHexColor(
                colorsArr?.optString(0)?.takeIf { it.isNotBlank() }
                    ?: rawFill.optString("startColor", rawFill.optString("color1", rawFill.optString("from", "#F59E0B")))
            ) ?: Color.parseColor("#F59E0B")
            val c2 = parseHexColor(
                colorsArr?.optString(1)?.takeIf { it.isNotBlank() }
                    ?: rawFill.optString("endColor", rawFill.optString("color2", rawFill.optString("to", "#B45309")))
            ) ?: c1
            return if (type.contains("radial")) {
                val cx = finiteOr(rawFill.optDouble("cx", bounds.centerX().toDouble()), bounds.centerX()).coerceIn(MIN_COORD, MAX_COORD)
                val cy = finiteOr(rawFill.optDouble("cy", bounds.centerY().toDouble()), bounds.centerY()).coerceIn(MIN_COORD, MAX_COORD)
                val defaultR = (maxOf(bounds.width(), bounds.height()) * 0.55f).coerceAtLeast(10f)
                val r = finiteOr(rawFill.optDouble("r", defaultR.toDouble()), defaultR).coerceIn(2f, 280f)
                BlueprintFill.RadialGrad(c1, c2, cx, cy, r)
            } else {
                val dir = rawFill.optString("dir", "").trim().lowercase()
                val (defX1, defY1, defX2, defY2) = when {
                    dir == "h" || dir == "horizontal" -> listOf(bounds.left, bounds.centerY(), bounds.right, bounds.centerY())
                    dir == "v" || dir == "vertical" -> listOf(bounds.centerX(), bounds.top, bounds.centerX(), bounds.bottom)
                    else -> listOf(bounds.left, bounds.top, bounds.right, bounds.bottom)
                }
                val x1 = finiteOr(rawFill.optDouble("x1", defX1.toDouble()), defX1).coerceIn(MIN_COORD, MAX_COORD)
                val y1 = finiteOr(rawFill.optDouble("y1", defY1.toDouble()), defY1).coerceIn(MIN_COORD, MAX_COORD)
                val x2 = finiteOr(rawFill.optDouble("x2", defX2.toDouble()), defX2).coerceIn(MIN_COORD, MAX_COORD)
                val y2 = finiteOr(rawFill.optDouble("y2", defY2.toDouble()), defY2).coerceIn(MIN_COORD, MAX_COORD)
                BlueprintFill.LinearGrad(c1, c2, x1, y1, x2, y2)
            }
        }
        return null
    }

    /**
     * Renders a validated [VectorBlueprint] seamlessly onto any Android [Canvas] inside [destRect].
     * Works identically on Live Preview Stage, 1080p MP4 Export, hand props, cutaways, and thumbnails.
     */
    fun drawBlueprint(
        canvas: Canvas,
        blueprint: VectorBlueprint,
        destRect: RectF,
        alpha: Float = 1f
    ) {
        val clampedAlpha = alpha.coerceIn(0f, 1f)
        if (clampedAlpha <= 0.01f || destRect.width() <= 0.5f || destRect.height() <= 0.5f) return

        val sx = destRect.width() / blueprint.width.coerceAtLeast(1f)
        val sy = destRect.height() / blueprint.height.coerceAtLeast(1f)

        canvas.save()
        canvas.translate(destRect.left, destRect.top)
        canvas.scale(sx, sy)

        for (shape in blueprint.shapes) {
            val shapeAlpha = (clampedAlpha * shape.opacity).coerceIn(0f, 1f)
            if (shapeAlpha <= 0.01f) continue

            canvas.save()
            if (shape.rotation != 0f) {
                canvas.rotate(shape.rotation, shape.pivotX(), shape.pivotY())
            }

            // Soft hardware/software-safe drop shadow pass for 2.5D depth
            if (shape.shadowBlur > 0.5f) {
                val offset = (shape.shadowBlur * 0.28f).coerceIn(1f, 8f)
                canvas.save()
                canvas.translate(offset * 0.75f, offset)
                shadowPaint.shader = null
                val shadowA = (shapeAlpha * 52f).toInt().coerceIn(8, 72)
                if (shape is BlueprintShape.Line) {
                    shadowPaint.style = Paint.Style.STROKE
                    shadowPaint.strokeWidth = shape.lineWidth + shape.shadowBlur * 0.18f
                } else {
                    shadowPaint.style = Paint.Style.FILL
                }
                shadowPaint.color = Color.argb(shadowA, 8, 10, 22)
                drawShapeGeometry(canvas, shape, shadowPaint)
                canvas.restore()
            }

            // Fill pass
            val fill = shape.fill
            if (fill != null && shape !is BlueprintShape.Line) {
                applyFillPaint(fill, shapeAlpha)
                drawShapeGeometry(canvas, shape, fillPaint)
                fillPaint.shader = null
            }

            // Stroke pass
            val strokeCol = shape.stroke
            if (strokeCol != null && shape.lineWidth > 0f) {
                strokePaint.shader = null
                strokePaint.strokeWidth = shape.lineWidth
                strokePaint.color = modulateAlpha(strokeCol, shapeAlpha)
                drawShapeGeometry(canvas, shape, strokePaint)
            }

            canvas.restore()
        }

        canvas.restore()
    }

    private fun applyFillPaint(fill: BlueprintFill, alphaFrac: Float) {
        when (fill) {
            is BlueprintFill.Solid -> {
                fillPaint.shader = null
                fillPaint.color = modulateAlpha(fill.color, alphaFrac)
            }
            is BlueprintFill.LinearGrad -> {
                val c1 = modulateAlpha(fill.startColor, alphaFrac)
                val c2 = modulateAlpha(fill.endColor, alphaFrac)
                val dx = abs(fill.x2 - fill.x1)
                val dy = abs(fill.y2 - fill.y1)
                if (dx < 0.5f && dy < 0.5f) {
                    fillPaint.shader = null
                    fillPaint.color = c1
                } else {
                    fillPaint.color = Color.WHITE
                    fillPaint.shader = LinearGradient(
                        fill.x1, fill.y1, fill.x2, fill.y2,
                        c1, c2,
                        Shader.TileMode.CLAMP
                    )
                }
            }
            is BlueprintFill.RadialGrad -> {
                val c1 = modulateAlpha(fill.innerColor, alphaFrac)
                val c2 = modulateAlpha(fill.outerColor, alphaFrac)
                fillPaint.color = Color.WHITE
                fillPaint.shader = RadialGradient(
                    fill.cx, fill.cy, fill.r.coerceAtLeast(1f),
                    c1, c2,
                    Shader.TileMode.CLAMP
                )
            }
        }
    }

    private fun drawShapeGeometry(canvas: Canvas, shape: BlueprintShape, paint: Paint) {
        when (shape) {
            is BlueprintShape.RoundRect -> {
                rectBuffer.set(shape.x, shape.y, shape.x + shape.w, shape.y + shape.h)
                canvas.drawRoundRect(rectBuffer, shape.r, shape.r, paint)
            }
            is BlueprintShape.Circle -> {
                canvas.drawCircle(shape.cx, shape.cy, shape.r, paint)
            }
            is BlueprintShape.Ellipse -> {
                rectBuffer.set(shape.cx - shape.rx, shape.cy - shape.ry, shape.cx + shape.rx, shape.cy + shape.ry)
                canvas.drawOval(rectBuffer, paint)
            }
            is BlueprintShape.Polygon -> {
                pathBuffer.reset()
                shape.points.forEachIndexed { idx, (px, py) ->
                    if (idx == 0) pathBuffer.moveTo(px, py) else pathBuffer.lineTo(px, py)
                }
                pathBuffer.close()
                canvas.drawPath(pathBuffer, paint)
            }
            is BlueprintShape.Line -> {
                canvas.drawLine(shape.x1, shape.y1, shape.x2, shape.y2, paint)
            }
            is BlueprintShape.Arc -> {
                rectBuffer.set(shape.cx - shape.rx, shape.cy - shape.ry, shape.cx + shape.rx, shape.cy + shape.ry)
                canvas.drawArc(rectBuffer, shape.startAngle, shape.sweepAngle, shape.useCenter, paint)
            }
        }
    }

    fun rasterizeBlueprintToBitmap(blueprint: VectorBlueprint, targetSizePx: Int = 256): Bitmap? {
        return runCatching {
            val aspect = (blueprint.width / blueprint.height.coerceAtLeast(1f)).coerceIn(0.4f, 2.4f)
            val w = if (aspect >= 1f) targetSizePx else (targetSizePx * aspect).toInt().coerceAtLeast(64)
            val h = if (aspect >= 1f) (targetSizePx / aspect).toInt().coerceAtLeast(64) else targetSizePx
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawBlueprint(canvas, blueprint, RectF(0f, 0f, w.toFloat(), h.toFloat()), 1f)
            bmp
        }.getOrNull()
    }

    /**
     * Generates a rich layered 2.5D/3D procedural VectorBlueprint JSON when offline or when no API key is set.
     */
    fun generateProceduralFallbackBlueprint(spec: AutoAssetDesigner.MissingAssetSpec): VectorBlueprint {
        val id = spec.id.lowercase()
        val hash = abs(id.hashCode())
        val (hi, lo) = listOf(
            "#FBBF24" to "#B45309",
            "#2DD4BF" to "#0F766E",
            "#F87171" to "#991B1B",
            "#60A5FA" to "#1D4ED8",
            "#A3E635" to "#3F6212",
            "#C084FC" to "#6B21A8"
        )[hash % 6]

        val rawJson = when {
            spec.categoryTag == "bg" -> buildBackgroundBlueprintJson(hi, lo)
            containsAny(id, "chair", "sofa", "bench", "stool", "seat") -> buildFurnitureBlueprintJson("#EF4444", "#7F1D1D")
            containsAny(id, "desk", "table", "counter", "almirah", "shelf") -> buildDeskBlueprintJson("#C28246", "#6D3E19")
            containsAny(id, "biometric", "scanner", "kiosk", "machine", "meter", "tv", "laptop", "camera", "sensor") ->
                buildTechScannerBlueprintJson("#475569", "#1E293B", "#22C55E")
            containsAny(id, "kettle", "pot", "matka", "bucket", "flask", "thermos", "jug") ->
                buildKettleOrVesselBlueprintJson("#E2E8F0", "#64748B", "#F59E0B")
            containsAny(id, "samosa", "jalebi", "ladoo", "food", "plate", "thali", "fruit", "mango", "dhaniya", "mirchi") ->
                buildFoodPlateBlueprintJson("#FBBF24", "#B45309")
            containsAny(id, "notice", "file", "card", "letter", "certificate", "form", "book", "newspaper") ->
                buildDocumentBlueprintJson("#FFFDF7", "#CBD5E1", hi)
            containsAny(id, "chappal", "shoe", "sandal", "slipper") ->
                buildSlipperBlueprintJson("#38BDF8", "#0369A1")
            containsAny(id, "car", "jeep", "truck", "bus", "train", "auto", "scooter", "bike", "cart", "thela") ->
                buildVehicleBlueprintJson(hi, lo)
            else -> buildBadgeEmblemBlueprintJson(hi, lo)
        }
        return parseAndValidateBlueprint(rawJson)
            ?: parseAndValidateBlueprint(buildBadgeEmblemBlueprintJson(hi, lo))!!
    }

    private fun buildBackgroundBlueprintJson(hi: String, lo: String): String = """
    {
      "version": 1,
      "viewBox": [0, 0, 200, 200],
      "shapes": [
        { "type": "roundRect", "x": 0, "y": 0, "w": 200, "h": 135, "r": 0, "fill": { "type": "linearGradient", "colors": ["#60A5FA", "#FDE68A"], "x1": 100, "y1": 0, "x2": 100, "y2": 135 } },
        { "type": "circle", "cx": 162, "cy": 42, "r": 22, "fill": { "type": "radialGradient", "colors": ["#FFFBEB", "#FACC15"], "cx": 162, "cy": 42, "r": 22 } },
        { "type": "roundRect", "x": 0, "y": 132, "w": 200, "h": 68, "r": 0, "fill": { "type": "linearGradient", "colors": ["#D9A46D", "#9A6234"], "x1": 100, "y1": 132, "x2": 100, "y2": 200 } },
        { "type": "roundRect", "x": 46, "y": 66, "w": 108, "h": 74, "r": 8, "fill": { "type": "linearGradient", "colors": ["#FEF3C7", "#E5C17B"], "x1": 46, "y1": 66, "x2": 154, "y2": 140 }, "stroke": "#1E1B2E", "lineWidth": 3, "shadowBlur": 8 },
        { "type": "polygon", "points": [[36,68],[100,32],[164,68]], "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 100, "y1": 32, "x2": 100, "y2": 68 }, "stroke": "#1E1B2E", "lineWidth": 3 },
        { "type": "roundRect", "x": 84, "y": 96, "w": 32, "h": 44, "r": 4, "fill": { "type": "linearGradient", "colors": ["#92400E", "#451A03"], "x1": 84, "y1": 96, "x2": 116, "y2": 140 }, "stroke": "#1E1B2E", "lineWidth": 2.5 }
      ]
    }
    """.trimIndent()

    private fun buildFurnitureBlueprintJson(hi: String, lo: String): String = """
    {
      "version": 1,
      "viewBox": [0, 0, 200, 200],
      "shapes": [
        { "type": "roundRect", "x": 58, "y": 30, "w": 84, "h": 74, "r": 14, "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 58, "y1": 30, "x2": 142, "y2": 104 }, "stroke": "#1E1B2E", "lineWidth": 4, "shadowBlur": 8 },
        { "type": "roundRect", "x": 66, "y": 38, "w": 68, "h": 54, "r": 10, "fill": { "type": "linearGradient", "colors": ["#FCD34D", "#D97706"], "x1": 66, "y1": 38, "x2": 134, "y2": 92 }, "opacity": 0.45 },
        { "type": "roundRect", "x": 46, "y": 104, "w": 108, "h": 24, "r": 8, "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 46, "y1": 104, "x2": 154, "y2": 128 }, "stroke": "#1E1B2E", "lineWidth": 4, "shadowBlur": 6 },
        { "type": "roundRect", "x": 54, "y": 126, "w": 14, "h": 52, "r": 4, "fill": "#78350F", "stroke": "#1E1B2E", "lineWidth": 3 },
        { "type": "roundRect", "x": 132, "y": 126, "w": 14, "h": 52, "r": 4, "fill": "#78350F", "stroke": "#1E1B2E", "lineWidth": 3 },
        { "type": "roundRect", "x": 38, "y": 82, "w": 16, "h": 34, "r": 6, "fill": "#B45309", "stroke": "#1E1B2E", "lineWidth": 3 },
        { "type": "roundRect", "x": 146, "y": 82, "w": 16, "h": 34, "r": 6, "fill": "#B45309", "stroke": "#1E1B2E", "lineWidth": 3 }
      ]
    }
    """.trimIndent()

    private fun buildDeskBlueprintJson(hi: String, lo: String): String = """
    {
      "version": 1,
      "viewBox": [0, 0, 200, 200],
      "shapes": [
        { "type": "roundRect", "x": 22, "y": 76, "w": 156, "h": 22, "r": 6, "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 22, "y1": 76, "x2": 178, "y2": 98 }, "stroke": "#1E1B2E", "lineWidth": 4, "shadowBlur": 8 },
        { "type": "roundRect", "x": 34, "y": 98, "w": 132, "h": 72, "r": 4, "fill": { "type": "linearGradient", "colors": ["#92400E", "#451A03"], "x1": 34, "y1": 98, "x2": 166, "y2": 170 }, "stroke": "#1E1B2E", "lineWidth": 4 },
        { "type": "roundRect", "x": 58, "y": 78, "w": 84, "h": 36, "r": 5, "fill": { "type": "linearGradient", "colors": ["#22C55E", "#15803D"], "x1": 58, "y1": 78, "x2": 142, "y2": 114 }, "stroke": "#14532D", "lineWidth": 3 },
        { "type": "roundRect", "x": 122, "y": 54, "w": 24, "h": 22, "r": 5, "fill": "#1E293B", "stroke": "#0F172A", "lineWidth": 2.5 },
        { "type": "line", "x1": 134, "y1": 54, "x2": 144, "y2": 32, "stroke": "#FACC15", "lineWidth": 4 }
      ]
    }
    """.trimIndent()

    private fun buildTechScannerBlueprintJson(hi: String, lo: String, ledHex: String): String = """
    {
      "version": 1,
      "viewBox": [0, 0, 200, 200],
      "shapes": [
        { "type": "roundRect", "x": 88, "y": 118, "w": 24, "h": 54, "r": 4, "fill": { "type": "linearGradient", "colors": ["#64748B", "#334155"], "x1": 88, "y1": 118, "x2": 112, "y2": 172 }, "stroke": "#0F172A", "lineWidth": 3 },
        { "type": "roundRect", "x": 58, "y": 164, "w": 84, "h": 18, "r": 6, "fill": "#1E293B", "stroke": "#0F172A", "lineWidth": 3 },
        { "type": "roundRect", "x": 46, "y": 38, "w": 108, "h": 88, "r": 14, "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 46, "y1": 38, "x2": 154, "y2": 126 }, "stroke": "#0F172A", "lineWidth": 4, "shadowBlur": 10 },
        { "type": "roundRect", "x": 62, "y": 52, "w": 76, "h": 42, "r": 8, "fill": { "type": "radialGradient", "colors": ["#7DD3FC", "#0284C7"], "cx": 100, "cy": 73, "r": 40 }, "stroke": "#0369A1", "lineWidth": 3 },
        { "type": "circle", "cx": 136, "cy": 108, "r": 9, "fill": { "type": "radialGradient", "colors": ["#FFFFFF", "$ledHex"], "cx": 136, "cy": 108, "r": 9 }, "shadowBlur": 6 }
      ]
    }
    """.trimIndent()

    private fun buildKettleOrVesselBlueprintJson(hi: String, lo: String, lidHex: String): String = """
    {
      "version": 1,
      "viewBox": [0, 0, 200, 200],
      "shapes": [
        { "type": "ellipse", "cx": 100, "cy": 162, "rx": 64, "ry": 14, "fill": { "type": "linearGradient", "colors": ["#D97706", "#78350F"], "x1": 36, "y1": 162, "x2": 164, "y2": 162 }, "stroke": "#1E1B2E", "lineWidth": 3 },
        { "type": "arc", "cx": 146, "cy": 110, "rx": 26, "ry": 30, "startAngle": -85, "sweepAngle": 175, "useCenter": false, "stroke": "#334155", "lineWidth": 7 },
        { "type": "polygon", "points": [[56,112],[32,80],[44,74],[66,98]], "fill": "$lo", "stroke": "#1E1B2E", "lineWidth": 3 },
        { "type": "ellipse", "cx": 102, "cy": 118, "rx": 46, "ry": 40, "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 62, "y1": 80, "x2": 148, "y2": 154 }, "stroke": "#1E1B2E", "lineWidth": 4, "shadowBlur": 8 },
        { "type": "ellipse", "cx": 102, "cy": 78, "rx": 28, "ry": 9, "fill": "$lidHex", "stroke": "#1E1B2E", "lineWidth": 3 },
        { "type": "circle", "cx": 102, "cy": 67, "r": 7, "fill": "#1E293B" }
      ]
    }
    """.trimIndent()

    private fun buildFoodPlateBlueprintJson(hi: String, lo: String): String = """
    {
      "version": 1,
      "viewBox": [0, 0, 200, 200],
      "shapes": [
        { "type": "ellipse", "cx": 100, "cy": 146, "rx": 72, "ry": 24, "fill": { "type": "linearGradient", "colors": ["#F1F5F9", "#94A3B8"], "x1": 28, "y1": 130, "x2": 172, "y2": 164 }, "stroke": "#334155", "lineWidth": 4, "shadowBlur": 8 },
        { "type": "polygon", "points": [[46,138],[84,74],[118,138]], "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 60, "y1": 74, "x2": 118, "y2": 138 }, "stroke": "#78350F", "lineWidth": 4 },
        { "type": "polygon", "points": [[98,142],[132,84],[164,142]], "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 110, "y1": 84, "x2": 164, "y2": 142 }, "stroke": "#78350F", "lineWidth": 4 },
        { "type": "circle", "cx": 74, "cy": 146, "r": 13, "fill": { "type": "radialGradient", "colors": ["#4ADE80", "#15803D"], "cx": 74, "cy": 146, "r": 13 }, "stroke": "#14532D", "lineWidth": 3 }
      ]
    }
    """.trimIndent()

    private fun buildDocumentBlueprintJson(hi: String, lo: String, accentHex: String): String = """
    {
      "version": 1,
      "viewBox": [0, 0, 200, 200],
      "shapes": [
        { "type": "roundRect", "x": 38, "y": 24, "w": 124, "h": 152, "r": 10, "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 38, "y1": 24, "x2": 162, "y2": 176 }, "stroke": "#1E293B", "lineWidth": 4, "shadowBlur": 8 },
        { "type": "roundRect", "x": 38, "y": 24, "w": 124, "h": 30, "r": 8, "fill": "$accentHex", "stroke": "#1E293B", "lineWidth": 3 },
        { "type": "line", "x1": 54, "y1": 76, "x2": 146, "y2": 76, "stroke": "#334155", "lineWidth": 5 },
        { "type": "line", "x1": 54, "y1": 96, "x2": 140, "y2": 96, "stroke": "#64748B", "lineWidth": 4 },
        { "type": "line", "x1": 54, "y1": 116, "x2": 132, "y2": 116, "stroke": "#64748B", "lineWidth": 4 },
        { "type": "circle", "cx": 132, "cy": 144, "r": 18, "fill": { "type": "radialGradient", "colors": ["#F87171", "#B91C1C"], "cx": 132, "cy": 144, "r": 18 }, "stroke": "#7F1D1D", "lineWidth": 3 }
      ]
    }
    """.trimIndent()

    private fun buildSlipperBlueprintJson(hi: String, lo: String): String = """
    {
      "version": 1,
      "viewBox": [0, 0, 200, 200],
      "shapes": [
        { "type": "ellipse", "cx": 100, "cy": 106, "rx": 42, "ry": 74, "rotation": -18, "fill": { "type": "linearGradient", "colors": ["#FFFFFF", "#CBD5E1"], "x1": 58, "y1": 32, "x2": 142, "y2": 180 }, "stroke": "#1E293B", "lineWidth": 5, "shadowBlur": 8 },
        { "type": "ellipse", "cx": 98, "cy": 104, "rx": 30, "ry": 56, "rotation": -18, "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 68, "y1": 48, "x2": 128, "y2": 160 } },
        { "type": "polygon", "points": [[74,98],[98,62],[126,96],[112,102],[98,80],[86,102]], "fill": "$lo", "stroke": "#0F172A", "lineWidth": 3 }
      ]
    }
    """.trimIndent()

    private fun buildVehicleBlueprintJson(hi: String, lo: String): String = """
    {
      "version": 1,
      "viewBox": [0, 0, 200, 200],
      "shapes": [
        { "type": "roundRect", "x": 22, "y": 78, "w": 156, "h": 64, "r": 14, "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 22, "y1": 78, "x2": 178, "y2": 142 }, "stroke": "#1E1B2E", "lineWidth": 4, "shadowBlur": 8 },
        { "type": "roundRect", "x": 42, "y": 46, "w": 104, "h": 42, "r": 10, "fill": "#FEF3C7", "stroke": "#1E1B2E", "lineWidth": 4 },
        { "type": "roundRect", "x": 54, "y": 54, "w": 36, "h": 24, "r": 4, "fill": "#7DD3FC", "stroke": "#1E1B2E", "lineWidth": 3 },
        { "type": "roundRect", "x": 98, "y": 54, "w": 36, "h": 24, "r": 4, "fill": "#7DD3FC", "stroke": "#1E1B2E", "lineWidth": 3 },
        { "type": "circle", "cx": 60, "cy": 146, "r": 22, "fill": "#1E293B", "stroke": "#0F172A", "lineWidth": 4 },
        { "type": "circle", "cx": 60, "cy": 146, "r": 9, "fill": "#E2E8F0" },
        { "type": "circle", "cx": 140, "cy": 146, "r": 22, "fill": "#1E293B", "stroke": "#0F172A", "lineWidth": 4 },
        { "type": "circle", "cx": 140, "cy": 146, "r": 9, "fill": "#E2E8F0" }
      ]
    }
    """.trimIndent()

    private fun buildBadgeEmblemBlueprintJson(hi: String, lo: String): String = """
    {
      "version": 1,
      "viewBox": [0, 0, 200, 200],
      "shapes": [
        { "type": "polygon", "points": [[100,20],[170,62],[170,138],[100,180],[30,138],[30,62]], "fill": { "type": "linearGradient", "colors": ["$hi", "$lo"], "x1": 30, "y1": 20, "x2": 170, "y2": 180 }, "stroke": "#1E1B2E", "lineWidth": 5, "shadowBlur": 10 },
        { "type": "circle", "cx": 100, "cy": 100, "r": 46, "fill": { "type": "radialGradient", "colors": ["#FFFBEB", "#FDE68A"], "cx": 92, "cy": 88, "r": 48 }, "stroke": "#1E1B2E", "lineWidth": 4 },
        { "type": "polygon", "points": [[100,66],[110,88],[134,91],[116,108],[121,132],[100,120],[79,132],[84,108],[66,91],[90,88]], "fill": { "type": "linearGradient", "colors": ["#FACC15", "#D97706"], "x1": 100, "y1": 66, "x2": 100, "y2": 132 }, "stroke": "#78350F", "lineWidth": 3 }
      ]
    }
    """.trimIndent()

    private fun containsAny(haystack: String, vararg tokens: String): Boolean = tokens.any { haystack.contains(it) }

    private fun extractJsonObject(raw: String): String {
        val stripped = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = stripped.indexOf('{')
        val end = stripped.lastIndexOf('}')
        return if (start >= 0 && end > start) stripped.substring(start, end + 1) else stripped
    }

    private fun clampCoord(v: Double): Float? {
        if (v.isNaN() || v.isInfinite()) return null
        return v.toFloat().coerceIn(MIN_COORD, MAX_COORD)
    }

    private fun clampPositive(v: Double): Float? {
        if (v.isNaN() || v.isInfinite()) return null
        val f = v.toFloat()
        if (f <= 0f) return null
        return f.coerceIn(0.5f, 260f)
    }

    private fun finiteOr(v: Double, fallback: Float): Float {
        return if (v.isNaN() || v.isInfinite()) fallback else v.toFloat()
    }

    private fun parseHexColor(raw: String?): Int? {
        val s = raw?.trim().orEmpty()
        if (s.isBlank() || s.equals("none", true) || s.equals("transparent", true)) return null
        if (s.startsWith("#")) {
            val hex = s.drop(1)
            val expanded = if (hex.length == 3) {
                "#${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}"
            } else s
            return runCatching { Color.parseColor(expanded) }.getOrNull()
        }
        return when (s.lowercase()) {
            "white" -> Color.WHITE
            "black" -> Color.BLACK
            "red" -> Color.parseColor("#EF4444")
            "green" -> Color.parseColor("#22C55E")
            "blue" -> Color.parseColor("#3B82F6")
            "yellow" -> Color.parseColor("#FACC15")
            "orange" -> Color.parseColor("#F97316")
            "gold" -> Color.parseColor("#FBBF24")
            "brown" -> Color.parseColor("#92400E")
            "gray", "grey" -> Color.parseColor("#64748B")
            else -> runCatching { Color.parseColor(s) }.getOrNull()
        }
    }

    private fun modulateAlpha(color: Int, alphaFrac: Float): Int {
        val a = ((Color.alpha(color) / 255f) * alphaFrac.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
    }
}
