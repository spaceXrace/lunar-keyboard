package dev.lunar.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

object KeyboardColors {
    val CARD = 0xF51C1D21.toInt()
    val CARD_BORDER = 0x1FFFFFFF

    val KEY_REST = 0xFF2F3138.toInt()
    val KEY_HOVER = 0xFF404552.toInt()
    val KEY_PRESSED = 0xFF525868.toInt()
    val KEY_HOVER_RIM = 0x70A8C7FA.toInt()

    val MOD_REST = 0xFF25272D.toInt()
    val MOD_HOVER = 0xFF363B47.toInt()
    val MOD_PRESSED = 0xFF474D5C.toInt()

    val SHIFT_ONCE_FILL = 0xFF334461.toInt()
    val SHIFT_ONCE_ICON = 0xFFA8C7FA.toInt()

    val ACCENT = 0xFFA8C7FA.toInt()
    val ACCENT_HOVER = 0xFFC2D8FF.toInt()
    val ACCENT_PRESSED = 0xFF8AB4F8.toInt()
    val ACCENT_ON = 0xFF062E6F.toInt()
    val ACTION_BG = 0xFFA8C7FA.toInt()
    val ACTION_FG = 0xFF062E6F.toInt()

    val LABEL = 0xFFE6E6EB.toInt()
    val SUBHINT = 0xFF8E929E.toInt()
    val SPACE_LABEL = 0xFF8E929E.toInt()
    val STRIP_TEXT = 0xFFD0D3DC.toInt()
    val STRIP_ICON = 0xFFC9CCD6.toInt()

    val PASTE_FILL = 0xFF293548.toInt()
    val PASTE_HOVER = 0xFF32425A.toInt()
    val PASTE_PRESSED = 0xFF3B4D6B.toInt()

    val POPUP_FILL = 0xFF2C2F3A.toInt()
    val POPUP_BORDER = 0x33FFFFFF
    val POPUP_ITEM_HOVER = 0xFF3B404D.toInt()

    val SUGGESTION_PRIMARY_REST = 0xFF2B384F.toInt()
    val SUGGESTION_PRIMARY_HOVER = 0xFF3A4B69.toInt()
    val SUGGESTION_PRIMARY_PRESSED = 0xFF485C80.toInt()
    val SUGGESTION_PRIMARY_TEXT = 0xFFD2E3FC.toInt()

    val SUGGESTION_REST = 0xFF26282F.toInt()
    val SUGGESTION_HOVER = 0xFF383C48.toInt()
    val SUGGESTION_PRESSED = 0xFF4A4F5E.toInt()
    val SUGGESTION_TEXT = 0xFFE3E2E6.toInt()
}

fun blendColor(from: Int, to: Int, t: Float): Int {
    if (t <= 0f) return from
    if (t >= 1f) return to
    val inv = 1f - t
    val a = (((from ushr 24) and 0xFF) * inv + ((to ushr 24) and 0xFF) * t + 0.5f).toInt()
    val r = (((from shr 16) and 0xFF) * inv + ((to shr 16) and 0xFF) * t + 0.5f).toInt()
    val g = (((from shr 8) and 0xFF) * inv + ((to shr 8) and 0xFF) * t + 0.5f).toInt()
    val b = ((from and 0xFF) * inv + (to and 0xFF) * t + 0.5f).toInt()
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}

fun scaleAlpha(color: Int, factor: Float): Int {
    val alpha = (((color ushr 24) and 0xFF) * factor + 0.5f).toInt().coerceIn(0, 255)
    return (alpha shl 24) or (color and 0x00FFFFFF)
}

/**
 * Renders crisp Material Symbols-style vector icons from cached Path objects.
 * Paths are authored in a normalized 24x24 box and drawn via canvas transforms
 * so no Path/Matrix allocations happen per frame.
 */
class IconRenderer {
    private val cache = HashMap<KeyIcon, Path>()
    private var micCapsule: Path? = null
    private var micCradle: Path? = null
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.1f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private fun isStrokeIcon(icon: KeyIcon): Boolean =
        icon == KeyIcon.HIDE_KEYBOARD || icon == KeyIcon.DOCK_TOP || icon == KeyIcon.DOCK_BOTTOM

    fun draw(canvas: Canvas, icon: KeyIcon, cx: Float, cy: Float, size: Float, color: Int) {
        if (icon == KeyIcon.NONE) return
        if (icon == KeyIcon.MIC) {
            val capsule = micCapsule ?: Path().apply {
                addRoundRect(RectF(9.5f, 4f, 14.5f, 13f), 2.5f, 2.5f, Path.Direction.CW)
            }.also { micCapsule = it }
            val cradle = micCradle ?: Path().apply {
                moveTo(7f, 11.5f)
                arcTo(RectF(7f, 6.5f, 17f, 16.5f), 180f, -180f, false)
                moveTo(12f, 16.5f)
                lineTo(12f, 20f)
                moveTo(9.5f, 20f)
                lineTo(14.5f, 20f)
            }.also { micCradle = it }
            val scale = size / 24f
            canvas.save()
            canvas.translate(cx, cy)
            canvas.scale(scale, scale)
            canvas.translate(-12f, -12f)
            fillPaint.color = color
            canvas.drawPath(capsule, fillPaint)
            strokePaint.color = color
            canvas.drawPath(cradle, strokePaint)
            canvas.restore()
            return
        }
        val path = cache.getOrPut(icon) { buildPath(icon) }
        val stroke = isStrokeIcon(icon)
        if (stroke) strokePaint.color = color else fillPaint.color = color
        val scale = size / 24f
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        canvas.translate(-12f, -12f)
        canvas.drawPath(path, if (stroke) strokePaint else fillPaint)
        canvas.restore()
    }

    private fun union(a: Path, b: Path): Path = Path().apply {
        op(a, b, Path.Op.UNION)
    }

    private fun bar(cx: Float, cy: Float, length: Float, thickness: Float, angleDeg: Float): Path {
        val p = Path()
        val halfL = length / 2f
        val halfT = thickness / 2f
        p.addRect(cx - halfL, cy - halfT, cx + halfL, cy + halfT, Path.Direction.CW)
        val m = android.graphics.Matrix()
        m.setRotate(angleDeg, cx, cy)
        p.transform(m)
        return p
    }

    private fun buildPath(icon: KeyIcon): Path {
        return when (icon) {
            KeyIcon.SHIFT_OFF -> Path().apply {
                fillType = Path.FillType.EVEN_ODD
                moveTo(12f, 3f)
                lineTo(3f, 12f)
                lineTo(8.5f, 12f)
                lineTo(8.5f, 20.5f)
                lineTo(15.5f, 20.5f)
                lineTo(15.5f, 12f)
                lineTo(21f, 12f)
                close()
                moveTo(12f, 6.3f)
                lineTo(6.7f, 11.2f)
                lineTo(10f, 11.2f)
                lineTo(10f, 18.4f)
                lineTo(14f, 18.4f)
                lineTo(14f, 11.2f)
                lineTo(17.3f, 11.2f)
                close()
            }

            KeyIcon.SHIFT_ON -> Path().apply {
                moveTo(12f, 3f)
                lineTo(3f, 12f)
                lineTo(8.5f, 12f)
                lineTo(8.5f, 20.5f)
                lineTo(15.5f, 20.5f)
                lineTo(15.5f, 12f)
                lineTo(21f, 12f)
                close()
            }

            KeyIcon.CAPS_LOCK -> Path().apply {
                moveTo(12f, 2.4f)
                lineTo(4f, 10.4f)
                lineTo(8.5f, 10.4f)
                lineTo(8.5f, 15.6f)
                lineTo(15.5f, 15.6f)
                lineTo(15.5f, 10.4f)
                lineTo(20f, 10.4f)
                close()
                addRect(5.4f, 17.8f, 18.6f, 20.2f, Path.Direction.CW)
            }

            KeyIcon.BACKSPACE -> {
                val tag = Path().apply {
                    fillType = Path.FillType.EVEN_ODD
                    moveTo(21.6f, 4f)
                    lineTo(7f, 4f)
                    lineTo(1.5f, 12f)
                    lineTo(7f, 20f)
                    lineTo(21.6f, 20f)
                    close()
                    moveTo(20.1f, 6f)
                    lineTo(7.7f, 6f)
                    lineTo(3.6f, 12f)
                    lineTo(7.7f, 18f)
                    lineTo(20.1f, 18f)
                    close()
                }
                val cross = union(
                    bar(13.8f, 12f, 7.4f, 1.7f, 45f),
                    bar(13.8f, 12f, 7.4f, 1.7f, -45f),
                )
                union(tag, cross)
            }

            KeyIcon.SEARCH -> {
                val ring = Path().apply {
                    fillType = Path.FillType.EVEN_ODD
                    addOval(RectF(3.4f, 3.4f, 15.6f, 15.6f), Path.Direction.CW)
                    addOval(RectF(5.8f, 5.8f, 13.2f, 13.2f), Path.Direction.CW)
                }
                val handle = Path().apply {
                    moveTo(14.6f, 16.2f)
                    lineTo(16.2f, 14.6f)
                    lineTo(21.3f, 19.7f)
                    lineTo(19.7f, 21.3f)
                    close()
                }
                union(ring, handle)
            }

            KeyIcon.GO -> Path().apply {
                moveTo(3.5f, 10.2f)
                lineTo(14.2f, 10.2f)
                lineTo(14.2f, 5.6f)
                lineTo(21f, 12f)
                lineTo(14.2f, 18.4f)
                lineTo(14.2f, 13.8f)
                lineTo(3.5f, 13.8f)
                close()
            }

            KeyIcon.DONE -> Path().apply {
                moveTo(9.2f, 17.2f)
                lineTo(4.4f, 12.4f)
                lineTo(2.6f, 14.2f)
                lineTo(9.2f, 20.8f)
                lineTo(21.4f, 8.6f)
                lineTo(19.6f, 6.8f)
                close()
            }

            KeyIcon.NEXT -> Path().apply {
                moveTo(8.4f, 4.5f)
                lineTo(6f, 6.9f)
                lineTo(11.1f, 12f)
                lineTo(6f, 17.1f)
                lineTo(8.4f, 19.5f)
                lineTo(15.9f, 12f)
                close()
            }

            KeyIcon.SEND -> Path().apply {
                moveTo(2.5f, 20.8f)
                lineTo(21.8f, 12f)
                lineTo(2.5f, 3.2f)
                lineTo(2.5f, 9.7f)
                lineTo(15.2f, 12f)
                lineTo(2.5f, 14.3f)
                close()
            }

            KeyIcon.RETURN -> Path().apply {
                moveTo(20.8f, 5f)
                lineTo(18.6f, 5f)
                lineTo(18.6f, 10.7f)
                lineTo(9.2f, 10.7f)
                lineTo(9.2f, 7.2f)
                lineTo(2.8f, 12.8f)
                lineTo(9.2f, 18.4f)
                lineTo(9.2f, 13f)
                lineTo(20.8f, 13f)
                close()
            }

            KeyIcon.CURSOR_LEFT -> Path().apply {
                moveTo(15.41f, 7.41f)
                lineTo(14f, 6f)
                lineTo(8f, 12f)
                lineTo(14f, 18f)
                lineTo(15.41f, 16.59f)
                lineTo(10.83f, 12f)
                close()
            }

            KeyIcon.CURSOR_RIGHT -> Path().apply {
                moveTo(8.59f, 16.59f)
                lineTo(10f, 18f)
                lineTo(16f, 12f)
                lineTo(10f, 6f)
                lineTo(8.59f, 7.41f)
                lineTo(13.17f, 12f)
                close()
            }

            KeyIcon.DOCK_TOP -> Path().apply {
                moveTo(5f, 5.5f)
                lineTo(19f, 5.5f)
                moveTo(12f, 18.5f)
                lineTo(12f, 9.5f)
                moveTo(8f, 13.5f)
                lineTo(12f, 9.5f)
                lineTo(16f, 13.5f)
            }

            KeyIcon.DOCK_BOTTOM -> Path().apply {
                moveTo(5f, 18.5f)
                lineTo(19f, 18.5f)
                moveTo(12f, 5.5f)
                lineTo(12f, 14.5f)
                moveTo(8f, 10.5f)
                lineTo(12f, 14.5f)
                lineTo(16f, 10.5f)
            }

            KeyIcon.HIDE_KEYBOARD -> Path().apply {
                moveTo(6f, 9.5f)
                lineTo(12f, 15.5f)
                lineTo(18f, 9.5f)
            }

            KeyIcon.PASTE -> Path().apply {
                fillType = Path.FillType.EVEN_ODD
                moveTo(8.5f, 3f)
                lineTo(6f, 3f)
                lineTo(4f, 5f)
                lineTo(4f, 20f)
                lineTo(6f, 22f)
                lineTo(18f, 22f)
                lineTo(20f, 20f)
                lineTo(20f, 5f)
                lineTo(18f, 3f)
                lineTo(15.5f, 3f)
                lineTo(15.5f, 1.8f)
                lineTo(8.5f, 1.8f)
                close()
                moveTo(6.5f, 7f)
                lineTo(17.5f, 7f)
                lineTo(17.5f, 19.5f)
                lineTo(6.5f, 19.5f)
                close()
            }

            KeyIcon.MIC -> Path()
            KeyIcon.NONE -> Path()
        }
    }
}
