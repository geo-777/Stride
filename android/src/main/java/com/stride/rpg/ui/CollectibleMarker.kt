package com.stride.rpg.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.stride.rpg.model.NearbySpawn
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class CollectibleRarity(val label: String, val color: Int) {
    COMMON("Common", 0xFF236B47.toInt()),
    UNCOMMON("Uncommon", 0xFF007875.toInt()),
    RARE("Rare", 0xFF1754A6.toInt()),
    EPIC("Epic", 0xFF7B3A9F.toInt()),
    LEGENDARY("Legendary", 0xFF946400.toInt());

    companion object {
        fun from(value: String): CollectibleRarity =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: COMMON
    }
}

/** Cache by this presentation only; distances and live readiness don't change the marker bitmap. */
internal data class CollectibleMarker(val rarity: CollectibleRarity, val locked: Boolean) {
    fun bitmap(density: Float): Bitmap {
        val size = (40 * density).roundToInt()
        val result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.scale(size / 40f, size / 40f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val body = when (rarity) {
            CollectibleRarity.COMMON -> Path().apply { addRoundRect(RectF(6f, 4f, 34f, 32f), 7f, 7f, Path.Direction.CW) }
            CollectibleRarity.UNCOMMON -> polygon(6, 15f)
            CollectibleRarity.RARE -> polygon(4, 16f)
            CollectibleRarity.EPIC -> polygon(5, 16f)
            CollectibleRarity.LEGENDARY -> polygon(5, 17f, innerRadius = 11.5f)
        }
        // The tail ends at the map coordinate; the glyph above it can be tapped.
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawPath(Path().apply {
            moveTo(14f, 26f); lineTo(26f, 26f); lineTo(20f, 39f); close()
        }, paint)
        canvas.drawPath(body, paint.apply { style = Paint.Style.STROKE; strokeWidth = 4f; strokeJoin = Paint.Join.ROUND })
        canvas.drawPath(body, paint.apply { style = Paint.Style.FILL; color = rarity.color })
        val checkpoint = canvas.save()
        canvas.clipPath(body)
        paint.color = 0x35FFFFFF
        canvas.drawOval(9f, 5f, 31f, 17f, paint)
        paint.color = 0x55FFFFFF
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawPath(body, paint)
        canvas.restoreToCount(checkpoint)
        paint.style = Paint.Style.FILL
        paint.color = 0xFFFFFFFF.toInt()
        if (locked) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.8f
            canvas.drawRoundRect(16.5f, 11f, 23.5f, 20f, 3.5f, 3.5f, paint)
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(14f, 16f, 26f, 24f, 2f, 2f, paint)
        } else {
            canvas.drawPath(polygon(4, 6.5f, innerRadius = 2.6f), paint)
        }
        return result
    }

    private fun polygon(points: Int, outerRadius: Float, innerRadius: Float? = null): Path {
        val vertexCount = if (innerRadius == null) points else points * 2
        return Path().apply {
            repeat(vertexCount) { index ->
                val angle = index * 2 * PI / vertexCount - PI / 2
                val radius = if (index % 2 == 0) outerRadius else innerRadius ?: outerRadius
                val x = 20f + (cos(angle) * radius).toFloat()
                val y = 18f + (sin(angle) * radius).toFloat()
                if (index == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
    }
}

internal fun NearbySpawn.marker(): CollectibleMarker = CollectibleMarker(
    rarity = CollectibleRarity.from(rarity),
    locked = locked || preview || unavailableReason in setOf("distance_required", "level_required"),
)
