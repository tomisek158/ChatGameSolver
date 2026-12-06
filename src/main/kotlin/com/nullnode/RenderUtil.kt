package com.nullnode

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.util.Mth

fun applyAlpha(color: Int, alpha: Int): Int =
    (Mth.clamp(alpha, 0, 255) shl 24) or (color and 0xFFFFFF)

fun fillRoundedRect(ctx: GuiGraphicsExtractor, x: Int, y: Int, width: Int, height: Int, color: Int) {
    if (height < 6 || width < 6) {
        ctx.fill(x, y, x + width, y + height, color)
        return
    }
    ctx.fill(x + 3, y, x + width - 3, y + 1, color)
    ctx.fill(x + 1, y + 1, x + width - 1, y + height - 1, color)
    ctx.fill(x + 3, y + height - 1, x + width - 3, y + height, color)
}

fun drawRoundedBorder(ctx: GuiGraphicsExtractor, x: Int, y: Int, width: Int, height: Int, color: Int) {
    if (height < 6 || width < 6) {
        ctx.fill(x, y, x + width, y + 1, color)
        ctx.fill(x, y + height - 1, x + width, y + height, color)
        ctx.fill(x, y + 1, x + 1, y + height - 1, color)
        ctx.fill(x + width - 1, y + 1, x + width, y + height - 1, color)
        return
    }
    ctx.fill(x + 3, y, x + width - 3, y + 1, color)
    ctx.fill(x + 3, y + height - 1, x + width - 3, y + height, color)
    ctx.fill(x, y + 3, x + 1, y + height - 3, color)
    ctx.fill(x + width - 1, y + 3, x + width, y + height - 3, color)
    ctx.fill(x + 1, y + 1, x + 3, y + 2, color)
    ctx.fill(x + 1, y + 2, x + 2, y + 3, color)
    ctx.fill(x + width - 3, y + 1, x + width - 1, y + 2, color)
    ctx.fill(x + width - 2, y + 2, x + width - 1, y + 3, color)
    ctx.fill(x + 1, y + height - 2, x + 3, y + height - 1, color)
    ctx.fill(x + 1, y + height - 3, x + 2, y + height - 2, color)
    ctx.fill(x + width - 3, y + height - 2, x + width - 1, y + height - 1, color)
    ctx.fill(x + width - 2, y + height - 3, x + width - 1, y + height - 2, color)
}
