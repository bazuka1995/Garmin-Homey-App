package dev.garminhomey.companion.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import dev.garminhomey.companion.BlindLook

/**
 * A window with a blind: fully down, half down, or rolled up. Drawn in black;
 * Icon tints it like any other icon.
 */
private fun blindIcon(name: String, cover: Float): ImageVector {
    val ink = SolidColor(Color.Black)
    return ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        // Head rail across the top.
        path(fill = ink) {
            moveTo(2f, 3f); lineTo(22f, 3f); lineTo(22f, 5f); lineTo(2f, 5f); close()
        }
        // Window frame.
        path(stroke = ink, strokeLineWidth = 1.5f) {
            moveTo(4.75f, 5f); lineTo(4.75f, 20.25f); lineTo(19.25f, 20.25f); lineTo(19.25f, 5f)
        }
        val bottom = 5f + 15f * cover
        // Slats, as far down as the blind reaches.
        var y = 6f
        while (y + 2f <= bottom - 1.5f) {
            val top = y
            path(fill = ink) {
                moveTo(6f, top); lineTo(18f, top); lineTo(18f, top + 2f); lineTo(6f, top + 2f); close()
            }
            y += 3f
        }
        // The window's middle bar, where it shows.
        if (bottom < 19f) {
            path(stroke = ink, strokeLineWidth = 1.25f) {
                moveTo(12f, bottom + 1.5f); lineTo(12f, 20f)
            }
        }
        // Bottom bar of the blind.
        val bar = (bottom - 1.5f).coerceAtLeast(5.5f)
        path(fill = ink) {
            moveTo(5.5f, bar); lineTo(18.5f, bar); lineTo(18.5f, bar + 1.5f); lineTo(5.5f, bar + 1.5f); close()
        }
    }.build()
}

private val BlindClosedIcon = blindIcon("BlindClosed", 1f)
private val BlindHalfIcon = blindIcon("BlindHalf", 0.5f)
private val BlindOpenIcon = blindIcon("BlindOpen", 0f)

fun blindIcon(look: BlindLook): ImageVector = when (look) {
    BlindLook.CLOSED -> BlindClosedIcon
    BlindLook.HALF -> BlindHalfIcon
    BlindLook.OPEN -> BlindOpenIcon
}
