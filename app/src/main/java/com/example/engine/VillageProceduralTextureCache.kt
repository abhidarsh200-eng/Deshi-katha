package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import java.util.Random
import kotlin.math.pow

/**
 * Material tags for lightweight procedural `256x256` textures generated once at startup and cached
 * across all frames (both Live Preview and 24fps CFR 1080p MP4 Export — zero downloads, zero per-frame allocs).
 */
enum class SurfaceMaterial {
    NONE,
    PLASTER_WALL,
    SOIL_GROUND,
    COURTYARD_PAVING,
    TERRACOTTA_ROOF,
    RED_BRICK,
    WOOD_DOOR
}

/**
 * Generates and caches tileable `256x256` procedural Android `BitmapShader` textures once per process,
 * plus Narkowicz ACES Filmic Tone Mapping (`exposure = 1.08f`) for cinema-grade film color balance.
 */
object VillageProceduralTextureCache {

    private const val TEX_SIZE = 256

    private val shaders: Map<SurfaceMaterial, BitmapShader> by lazy {
        mapOf(
            SurfaceMaterial.PLASTER_WALL to createShader(generateWeatheredPlasterBitmap()),
            SurfaceMaterial.SOIL_GROUND to createShader(generateDustySoilBitmap()),
            SurfaceMaterial.COURTYARD_PAVING to createShader(generateCourtyardPavingBitmap()),
            SurfaceMaterial.TERRACOTTA_ROOF to createShader(generateTerracottaRoofBitmap()),
            SurfaceMaterial.RED_BRICK to createShader(generateRedBrickBitmap()),
            SurfaceMaterial.WOOD_DOOR to createShader(generateCarvedWoodBitmap())
        )
    }

    fun getShader(material: SurfaceMaterial): BitmapShader? {
        if (material == SurfaceMaterial.NONE) return null
        return shaders[material]
    }

    private fun createShader(bmp: Bitmap): BitmapShader {
        return BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    /**
     * Narkowicz ACES Filmic Tone Mapping (`THREE.ACESFilmicToneMapping` equivalent):
     * Maps HDR linear radiance into balanced, rich cinema sRGB colors with natural highlight roll-off
     * instead of flat/clipped toy-like shading. Pure JVM math (safe in unit tests).
     */
    fun applyAcesFilmicToneMapping(
        linearR: Float,
        linearG: Float,
        linearB: Float,
        exposure: Float = 1.08f
    ): Triple<Int, Int, Int> {
        fun acesChannel(c: Float): Int {
            val x = (c * exposure).coerceAtLeast(0f)
            val mapped = ((x * (2.51f * x + 0.03f)) / (x * (2.43f * x + 0.59f) + 0.14f)).coerceIn(0f, 1f)
            // Linear -> sRGB gamma encoding
            val srgb = mapped.toDouble().pow(1.0 / 2.2).toFloat().coerceIn(0f, 1f)
            return (srgb * 255f + 0.5f).toInt().coerceIn(0, 255)
        }
        return Triple(acesChannel(linearR), acesChannel(linearG), acesChannel(linearB))
    }

    /**
     * Converts an sRGB `[0..255]` channel to linear `[0..1]` space before lighting & ACES tone mapping.
     */
    fun srgbByteToLinear(channel: Int): Float {
        val norm = (channel.coerceIn(0, 255) / 255f)
        return norm.toDouble().pow(2.2).toFloat()
    }

    /**
     * 1. Weathered Cream Plaster Walls: subtle stucco grain, warm lime wash variations,
     * hairline age streaks, and faint exposed red-brick patches near the base.
     */
    private fun generateWeatheredPlasterBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(TEX_SIZE, TEX_SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(101L)
        c.drawColor(Color.rgb(236, 224, 200))

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Soft mottled stucco patches
        for (i in 0 until 220) {
            val x = rng.nextFloat() * TEX_SIZE
            val y = rng.nextFloat() * TEX_SIZE
            val r = 6f + rng.nextFloat() * 24f
            val warm = rng.nextBoolean()
            p.color = if (warm) {
                Color.argb(18 + rng.nextInt(24), 192, 168, 130)
            } else {
                Color.argb(16 + rng.nextInt(22), 255, 248, 232)
            }
            c.drawCircle(x, y, r, p)
        }

        // Subtle vertical monsoon weathering streaks
        p.strokeWidth = 2.2f
        for (i in 0 until 32) {
            val x = rng.nextFloat() * TEX_SIZE
            val y0 = rng.nextFloat() * TEX_SIZE * 0.45f
            val len = 36f + rng.nextFloat() * 90f
            p.color = Color.argb(14 + rng.nextInt(16), 148, 122, 88)
            c.drawLine(x, y0, x + (rng.nextFloat() - 0.5f) * 5f, y0 + len, p)
        }

        // Faint exposed red-brick patches peeking through plaster near bottom band
        val brickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val patchCenters = arrayOf(38f to 218f, 132f to 228f, 214f to 214f)
        for ((px, py) in patchCenters) {
            for (row in 0..2) {
                for (col in 0..2) {
                    val bx = px + (col - 1) * 18f + (row % 2) * 8f
                    val by = py + (row - 1) * 10f
                    brickPaint.color = Color.argb(68 + rng.nextInt(40), 168 + rng.nextInt(24), 72 + rng.nextInt(18), 52 + rng.nextInt(14))
                    c.drawRect(bx, by, bx + 15f, by + 7.5f, brickPaint)
                }
            }
        }

        // Fine sand/lime speckle grain
        for (i in 0 until 650) {
            p.color = if (i % 2 == 0) Color.argb(26, 118, 98, 70) else Color.argb(24, 255, 252, 244)
            c.drawPoint(rng.nextFloat() * TEX_SIZE, rng.nextFloat() * TEX_SIZE, p)
        }
        return bmp
    }

    /**
     * 2. Textured Dusty Ochre Village Soil: warm earthy base, subtle dry ruts, organic pebbles,
     * and fine sand speckles for village lanes and grounds.
     */
    private fun generateDustySoilBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(TEX_SIZE, TEX_SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(202L)
        c.drawColor(Color.rgb(198, 158, 108))

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 260) {
            val x = rng.nextFloat() * TEX_SIZE
            val y = rng.nextFloat() * TEX_SIZE
            val rx = 8f + rng.nextFloat() * 26f
            val ry = 4f + rng.nextFloat() * 12f
            p.color = when (i % 3) {
                0 -> Color.argb(28, 152, 112, 68)
                1 -> Color.argb(24, 228, 194, 142)
                else -> Color.argb(20, 128, 96, 62)
            }
            c.drawOval(x - rx, y - ry, x + rx, y + ry, p)
        }
        // Fine grit & tiny ochre pebbles
        for (i in 0 until 720) {
            val x = rng.nextFloat() * TEX_SIZE
            val y = rng.nextFloat() * TEX_SIZE
            val r = 0.8f + rng.nextFloat() * 2.1f
            p.color = if (i % 4 == 0) Color.argb(54, 102, 74, 46) else Color.argb(42, 238, 212, 168)
            c.drawCircle(x, y, r, p)
        }
        return bmp
    }

    /**
     * 3. Stone & Brick Courtyard Paving: rustic interlocking village courtyard tiles/bricks
     * with dusty sand mortar joints for the Panchayat Bhawan courtyard & lane.
     */
    private fun generateCourtyardPavingBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(TEX_SIZE, TEX_SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(303L)
        // Dusty sand mortar background
        c.drawColor(Color.rgb(174, 146, 112))

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            color = Color.argb(95, 118, 92, 64)
        }

        val rows = 8
        val cols = 4
        val tileH = TEX_SIZE / rows.toFloat()
        val tileW = TEX_SIZE / cols.toFloat()

        for (r in 0 until rows) {
            val offsetX = if (r % 2 == 1) tileW * 0.5f else 0f
            for (col in -1..cols) {
                val x0 = col * tileW + offsetX + 2f
                val y0 = r * tileH + 2f
                val x1 = x0 + tileW - 4f
                val y1 = y0 + tileH - 4f
                val shade = rng.nextInt(26) - 13
                val isWarmBrick = (r + col) % 5 == 0
                fill.color = if (isWarmBrick) {
                    Color.rgb((186 + shade).coerceIn(0, 255), (124 + shade).coerceIn(0, 255), (92 + shade).coerceIn(0, 255))
                } else {
                    Color.rgb((208 + shade).coerceIn(0, 255), (186 + shade).coerceIn(0, 255), (154 + shade).coerceIn(0, 255))
                }
                c.drawRoundRect(x0, y0, x1, y1, 3f, 3f, fill)
                c.drawRoundRect(x0, y0, x1, y1, 3f, 3f, stroke)
            }
        }
        // Subtle dusty earth wash over joints
        for (i in 0 until 240) {
            fill.color = Color.argb(24, 152, 120, 82)
            c.drawCircle(rng.nextFloat() * TEX_SIZE, rng.nextFloat() * TEX_SIZE, 2f + rng.nextFloat() * 6f, fill)
        }
        return bmp
    }

    /**
     * 4. Warm Terracotta Tiled Roof (`Khaprail` Clay Tiles): overlapping scalloped clay tiles
     * with deep ridge shadows and sun-baked terracotta variation.
     */
    private fun generateTerracottaRoofBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(TEX_SIZE, TEX_SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(404L)
        c.drawColor(Color.rgb(162, 68, 38))

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.4f
            color = Color.argb(128, 78, 28, 14)
        }
        val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.argb(72, 246, 174, 118)
        }

        val rows = 8
        val cols = 8
        val rowH = TEX_SIZE / rows.toFloat()
        val colW = TEX_SIZE / cols.toFloat()

        for (r in 0 until rows) {
            val y0 = r * rowH
            val y1 = y0 + rowH
            val shift = if (r % 2 == 1) colW * 0.5f else 0f
            for (col in -1..cols) {
                val x0 = col * colW + shift
                val x1 = x0 + colW
                val v = rng.nextInt(30) - 15
                fill.color = Color.rgb(
                    (192 + v).coerceIn(120, 232),
                    (86 + v / 2).coerceIn(46, 126),
                    (48 + v / 3).coerceIn(24, 82)
                )
                val path = Path().apply {
                    moveTo(x0, y0)
                    lineTo(x1, y0)
                    lineTo(x1, y1 - 5f)
                    quadTo((x0 + x1) * 0.5f, y1 + 5f, x0, y1 - 5f)
                    close()
                }
                c.drawPath(path, fill)
                c.drawLine(x0 + 3f, y0 + 2f, x0 + 3f, y1 - 6f, highlight)
                c.drawPath(path, shadow)
            }
        }
        return bmp
    }

    /**
     * 5. Red-Brick Chabutra & Village Wall Texture: authentic Indian red kiln brick courses
     * with pale lime mortar lines and subtle kiln-fired tonal shifts.
     */
    private fun generateRedBrickBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(TEX_SIZE, TEX_SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(505L)
        // Pale lime mortar background
        c.drawColor(Color.rgb(212, 198, 176))

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val rows = 10
        val cols = 5
        val rowH = TEX_SIZE / rows.toFloat()
        val colW = TEX_SIZE / cols.toFloat()

        for (r in 0 until rows) {
            val offsetX = if (r % 2 == 1) colW * 0.5f else 0f
            for (col in -1..cols) {
                val x0 = col * colW + offsetX + 2.2f
                val y0 = r * rowH + 2.2f
                val x1 = x0 + colW - 4.4f
                val y1 = y0 + rowH - 4.4f
                val v = rng.nextInt(34) - 17
                fill.color = Color.rgb(
                    (178 + v).coerceIn(115, 215),
                    (78 + v / 2).coerceIn(45, 112),
                    (54 + v / 3).coerceIn(32, 82)
                )
                c.drawRoundRect(x0, y0, x1, y1, 2f, 2f, fill)
                // Slight weathered top brick edge highlight
                fill.color = Color.argb(38, 245, 190, 145)
                c.drawRect(x0 + 1f, y0 + 1f, x1 - 1f, y0 + 3.2f, fill)
            }
        }
        return bmp
    }

    /**
     * 6. Carved Wooden Double-Door Grain: warm seasoned teak planks with fine wood grain lines.
     */
    private fun generateCarvedWoodBitmap(): Bitmap {
        val bmp = Bitmap.createBitmap(TEX_SIZE, TEX_SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rng = Random(606L)
        c.drawColor(Color.rgb(112, 64, 34))

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in 0 until 95) {
            val x = rng.nextFloat() * TEX_SIZE
            p.strokeWidth = 1f + rng.nextFloat() * 2.5f
            p.color = if (i % 2 == 0) Color.argb(38, 62, 32, 14) else Color.argb(28, 162, 102, 58)
            c.drawLine(x, 0f, x + (rng.nextFloat() - 0.5f) * 6f, TEX_SIZE.toFloat(), p)
        }
        // Plank seams
        p.strokeWidth = 2.4f
        p.color = Color.argb(120, 44, 20, 8)
        for (seamX in floatArrayOf(64f, 128f, 192f)) {
            c.drawLine(seamX, 0f, seamX, TEX_SIZE.toFloat(), p)
        }
        return bmp
    }
}
