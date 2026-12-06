package com.nullnode

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.util.FormattedCharSequence
import net.minecraft.util.Mth
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

class HudWindow(private val mod: ChatGameSolver) {
    private companion object {
        const val MIN_PANEL_WIDTH = 260
        const val MAX_PANEL_WIDTH = 480
        const val MIN_PANEL_HEIGHT = 100
        const val MAX_PANEL_HEIGHT = 350
    }

    private enum class ResizeEdge {
        BOTTOM_LEFT,
        BOTTOM_RIGHT,
        BOTTOM,
        LEFT,
        RIGHT
    }

    var left = 10
    var top = 10
    var panelWidth = 340
    var panelHeight = 140
    var visible = true

    private var alpha = 1f
    private var contentFade = 0f
    var toastOpacity = 0f
    private var lastFrame = System.currentTimeMillis()

    private var dragging = false
    private var resizing = false
    private var mouseWasDown = false
    private var resizeEdge: ResizeEdge? = null
    private var dragOffsetX = 0
    private var dragOffsetY = 0
    private var resizeStartMouseX = 0
    private var resizeStartMouseY = 0
    private var startWidth = 0
    private var startHeight = 0
    private var startLeft = 0
    private var startTop = 0

    var toastMessage = ""
    private var cachedTextWidth = -1
    private var cachedQuestion = ""
    private var cachedAnswer = ""
    private var wrappedQuestion = emptyList<FormattedCharSequence>()
    private var wrappedAnswer = emptyList<FormattedCharSequence>()

    var toastTicksRemaining = 0
    private var pulse = 1f

    fun resetAnimation() {
        cachedTextWidth = -1
        contentFade = 0f
    }

    fun tick(minecraft: Minecraft) {
        pulse = 0.5f + 0.3f * sin(System.currentTimeMillis() * 0.003).toFloat()
        if (visible && !minecraft.mouseHandler.isMouseGrabbed) handleInput(minecraft)
        if (toastTicksRemaining > 0 && --toastTicksRemaining <= 0) {
            toastOpacity = 0f
            toastMessage = ""
        }
    }

    fun draw(ctx: GuiGraphicsExtractor) {
        val minecraft = Minecraft.getInstance()
        val dt = 15f * (System.currentTimeMillis() - lastFrame) / 1000f
        lastFrame = System.currentTimeMillis()

        val targetAlpha = if (visible) 1f else 0f
        if (abs(alpha - targetAlpha) > 0.005f) alpha += (targetAlpha - alpha) * dt
        else alpha = targetAlpha

        val targetContent = if (mod.solverState.answer.isEmpty()) 0f else 1f
        if (abs(contentFade - targetContent) > 0.005f) contentFade += (targetContent - contentFade) * (dt * 0.8f)
        else contentFade = targetContent

        if (toastMessage.isNotEmpty() || toastOpacity > 0.005f) {
            val targetToast = if (toastMessage.isEmpty()) 0f else 1f
            if (abs(toastOpacity - targetToast) > 0.005f) toastOpacity += (targetToast - toastOpacity) * dt
            else toastOpacity = targetToast
            drawToast(ctx, minecraft)
        }

        if (alpha < 0.005f) return
        left = Mth.clamp(left, 2, max(2, minecraft.window.guiScaledWidth - panelWidth - 2))
        top = Mth.clamp(top, 2, max(2, minecraft.window.guiScaledHeight - panelHeight - 2))
        val alphaValue = (255 * alpha).toInt()

        fillRoundedRect(ctx, left, top, panelWidth, panelHeight, applyAlpha(0x141417, alphaValue))
        drawRoundedBorder(ctx, left, top, panelWidth, panelHeight, applyAlpha(0x2A2A2E, alphaValue))
        ctx.fill(left + 5, top + 1, left + panelWidth - 5, top + 2, applyAlpha(0xA855F7, (alphaValue * 0.7f).toInt()))
        drawHeader(ctx, minecraft, alphaValue)
        ctx.enableScissor(left + 2, top + 29, left + panelWidth - 2, top + panelHeight - 2)
        drawBody(ctx, minecraft, alphaValue)
        ctx.disableScissor()

        if (dragging) {
            fillRoundedRect(ctx, left + 1, top + 2, panelWidth - 2, 26, applyAlpha(0xFFFFFF, (alphaValue * 0.05f).toInt()))
        }
        val handleAlpha = if (dragging || resizing) (alphaValue * 0.9f).toInt() else (alphaValue * 0.45f).toInt()
        drawHandles(ctx, applyAlpha(0xA855F7, handleAlpha))
    }

    private fun drawHeader(ctx: GuiGraphicsExtractor, minecraft: Minecraft, alphaValue: Int) {
        fillRoundedRect(ctx, left + 1, top + 2, panelWidth - 2, 26, applyAlpha(0x1A1A1E, alphaValue))
        ctx.fill(left + 3, top + 27, left + panelWidth - 3, top + 28, applyAlpha(0x2A2A2E, alphaValue))
        ctx.text(minecraft.font, "ChatGameSolver", left + 12, top + 9, applyAlpha(0xFFFFFF, alphaValue), false)

        val syncLabel = "Synced: " + mod.answerDatabase.syncTime
        ctx.text(
            minecraft.font, syncLabel,
            left + panelWidth - 38 - minecraft.font.width(syncLabel), top + 9,
            applyAlpha(0x444444, alphaValue), false
        )

        val bx = left + panelWidth - 20
        val by = top + 14
        for (i in -3..3) {
            ctx.fill(bx + i, by + i, bx + i + 1, by + i + 1, applyAlpha(0x888888, alphaValue))
            ctx.fill(bx + i, by - i, bx + i + 1, by - i + 1, applyAlpha(0x888888, alphaValue))
        }
    }

    private fun drawBody(ctx: GuiGraphicsExtractor, minecraft: Minecraft, alphaValue: Int) {
        if (mod.answerDatabase.isSyncing && !mod.answerDatabase.isLoaded) {
            ctx.text(minecraft.font, "Connecting to answer database...", left + 12, top + 38, applyAlpha(0xAAAAAA, alphaValue), false)
            return
        }
        if (!mod.answerDatabase.isLoaded) {
            ctx.text(minecraft.font, "Answer database unavailable", left + 12, top + 38, applyAlpha(0xE53935, alphaValue), false)
            return
        }
        if (mod.solverState.answer.isEmpty()) {
            ctx.text(
                minecraft.font,
                "Waiting for a question...",
                left + 12,
                top + 38,
                applyAlpha(0x555555, (alphaValue * pulse).toInt()),
                false
            )
            return
        }

        rebuildWrap(minecraft)
        val contentAlpha = (alphaValue * contentFade).toInt()
        if (contentAlpha < 1) return

        ctx.text(minecraft.font, "Question:", left + 12, top + 38, applyAlpha(0x555555, contentAlpha), false)
        var currentY = top + 50
        for (line in wrappedQuestion) {
            ctx.text(minecraft.font, line, left + 12, currentY, applyAlpha(0xFFFFFF, contentAlpha), false)
            currentY += 12
        }
        currentY += 8

        val answerHeight = (wrappedAnswer.size + 1) * 12 + 10
        fillRoundedRect(ctx, left + 8, currentY, panelWidth - 16, answerHeight, applyAlpha(0x222228, contentAlpha))
        ctx.fill(left + 8, currentY + 3, left + 11, currentY + answerHeight - 3, applyAlpha(0xA855F7, contentAlpha))
        drawRoundedBorder(ctx, left + 8, currentY, panelWidth - 16, answerHeight, applyAlpha(0x333338, (contentAlpha * 0.9f).toInt()))

        ctx.text(minecraft.font, "Answer", left + 18, currentY + 5, applyAlpha(0x4CAF50, contentAlpha), false)
        currentY += 17
        for (line in wrappedAnswer) {
            ctx.text(minecraft.font, line, left + 18, currentY, applyAlpha(0xFFFFFF, contentAlpha), false)
            currentY += 12
        }

        currentY += 8

        val now = System.currentTimeMillis()
        val timeSinceLastGame = now - mod.solverState.lastGameAtMillis
        val timeUntilNextGame = mod.solverState.gameIntervalMillis - timeSinceLastGame

        if (mod.solverState.lastGameAtMillis > 0 && timeUntilNextGame > 0) {
            val minutes = (timeUntilNextGame / 60000).toInt()
            val seconds = ((timeUntilNextGame % 60000) / 1000).toInt()
            val countdownText = String.format("Next chat game: %d:%02d", minutes, seconds)

            ctx.text(
                minecraft.font,
                countdownText,
                left + 12,
                currentY,
                applyAlpha(0x4CAF50, (alphaValue * pulse).toInt()),
                false
            )
        }
    }

    private fun drawToast(ctx: GuiGraphicsExtractor, minecraft: Minecraft) {
        val toastWidth = minecraft.font.width(toastMessage)
        val toastX = minecraft.window.guiScaledWidth / 2 - (toastWidth + 34) / 2
        val toastY = (-24 + toastOpacity * 30).toInt()
        val opacity = (255 * toastOpacity).toInt()

        fillRoundedRect(ctx, toastX, toastY, toastWidth + 34, 24, applyAlpha(0x1A1A1E, opacity))
        drawRoundedBorder(ctx, toastX, toastY, toastWidth + 34, 24, applyAlpha(0x2A2A2E, opacity))
        ctx.fill(toastX + 5, toastY + 23, toastX + toastWidth + 29, toastY + 24, applyAlpha(0xA855F7, (opacity * 0.5f).toInt()))

        val dotColor = if (
            toastMessage.contains("error", ignoreCase = true) ||
            toastMessage.startsWith("Failed", ignoreCase = true)
        ) 0xE53935 else 0x4CAF50
        ctx.fill(toastX + 8, toastY + 8, toastX + 14, toastY + 14, applyAlpha(dotColor, opacity))
        ctx.text(minecraft.font, toastMessage, toastX + 20, toastY + 7, applyAlpha(0xFFFFFF, opacity), false)
    }

    private fun rebuildWrap(minecraft: Minecraft) {
        val usable = max(10, panelWidth - 32)
        if (cachedTextWidth == usable && mod.solverState.displayQuestion == cachedQuestion && mod.solverState.answer == cachedAnswer) return
        cachedTextWidth = usable
        cachedQuestion = mod.solverState.displayQuestion
        cachedAnswer = mod.solverState.answer
        wrappedQuestion = if (cachedQuestion.isEmpty()) emptyList() else minecraft.font.split(Component.literal(cachedQuestion), usable)
        wrappedAnswer = if (cachedAnswer.isEmpty()) emptyList() else minecraft.font.split(Component.literal(cachedAnswer), usable)
        val minimumHeight = 28 + 20 + (wrappedQuestion.size + wrappedAnswer.size + 2) * 12 + 40
        panelHeight = Mth.clamp(max(config.hudHeight, minimumHeight), MIN_PANEL_HEIGHT, MAX_PANEL_HEIGHT)
    }

    private fun handleInput(minecraft: Minecraft) {
        val mx = minecraft.mouseHandler.getScaledXPos(minecraft.window)
        val my = minecraft.mouseHandler.getScaledYPos(minecraft.window)
        val isDown = minecraft.mouseHandler.isLeftPressed()

        if (isDown && !mouseWasDown) onPress(mx, my)
        if (dragging && isDown) {
            left = mx.toInt() - dragOffsetX
            top = my.toInt() - dragOffsetY
        }
        if (resizing && isDown) applyResize(mx.toInt(), my.toInt())
        if (!isDown && mouseWasDown && (dragging || resizing)) {
            dragging = false
            resizing = false
            config.hudX = left
            config.hudY = top
            config.hudWidth = panelWidth
            config.hudHeight = panelHeight
            mod.saveConfig()
        }
        mouseWasDown = isDown
    }

    private val config get() = mod.config

    private fun onPress(mx: Double, my: Double) {
        if (alpha < 0.1f || mx < left || mx > left + panelWidth || my < top || my > top + panelHeight) return

        if (my <= top + 28 && mx >= left + panelWidth - 29) {
            visible = false
            mod.config.showHud = false
            mod.saveConfig()
            return
        }

        val edge = detectEdge(mx, my)
        if (edge != null) {
            resizing = true
            resizeEdge = edge
            resizeStartMouseX = mx.toInt()
            resizeStartMouseY = my.toInt()
            startWidth = panelWidth
            startHeight = panelHeight
            startLeft = left
            startTop = top
            return
        }

        if (my <= top + 28) {
            dragging = true
            dragOffsetX = mx.toInt() - left
            dragOffsetY = my.toInt() - top
        }
    }

    private fun detectEdge(mx: Double, my: Double): ResizeEdge? = when {
        my >= top + panelHeight - 14 && mx <= left + 14 -> ResizeEdge.BOTTOM_LEFT
        my >= top + panelHeight - 14 && mx >= left + panelWidth - 14 -> ResizeEdge.BOTTOM_RIGHT
        my >= top + panelHeight - 10 -> ResizeEdge.BOTTOM
        mx <= left + 10 && my > top + 28 -> ResizeEdge.LEFT
        mx >= left + panelWidth - 10 && my > top + 28 -> ResizeEdge.RIGHT
        else -> null
    }

    private fun applyResize(mx: Int, my: Int) {
        val dx = mx - resizeStartMouseX
        val dy = my - resizeStartMouseY
        when (resizeEdge) {
            ResizeEdge.BOTTOM_LEFT -> {
                panelWidth = Mth.clamp(startWidth - dx, MIN_PANEL_WIDTH, MAX_PANEL_WIDTH)
                panelHeight = Mth.clamp(startHeight + dy, MIN_PANEL_HEIGHT, MAX_PANEL_HEIGHT)
                left = startLeft + startWidth - panelWidth
            }
            ResizeEdge.BOTTOM_RIGHT -> {
                panelWidth = Mth.clamp(startWidth + dx, MIN_PANEL_WIDTH, MAX_PANEL_WIDTH)
                panelHeight = Mth.clamp(startHeight + dy, MIN_PANEL_HEIGHT, MAX_PANEL_HEIGHT)
            }
            ResizeEdge.BOTTOM -> panelHeight = Mth.clamp(startHeight + dy, MIN_PANEL_HEIGHT, MAX_PANEL_HEIGHT)
            ResizeEdge.LEFT -> {
                panelWidth = Mth.clamp(startWidth - dx, MIN_PANEL_WIDTH, MAX_PANEL_WIDTH)
                left = startLeft + startWidth - panelWidth
            }
            ResizeEdge.RIGHT -> panelWidth = Mth.clamp(startWidth + dx, MIN_PANEL_WIDTH, MAX_PANEL_WIDTH)
            null -> Unit
        }
    }

    private fun drawHandles(ctx: GuiGraphicsExtractor, col: Int) {
        ctx.fill(left, top + panelHeight - 2, left + 8, top + panelHeight, col)
        ctx.fill(left, top + panelHeight - 9, left + 2, top + panelHeight, col)
        ctx.fill(left + panelWidth - 8, top + panelHeight - 2, left + panelWidth, top + panelHeight, col)
        ctx.fill(left + panelWidth - 2, top + panelHeight - 9, left + panelWidth, top + panelHeight, col)
        ctx.fill(left, top + panelHeight / 2 - 4, left + 2, top + panelHeight / 2 + 4, col)
        ctx.fill(left + panelWidth - 2, top + panelHeight / 2 - 4, left + panelWidth, top + panelHeight / 2 + 4, col)
        ctx.fill(left + panelWidth / 2 - 4, top + panelHeight - 2, left + panelWidth / 2 + 4, top + panelHeight, col)
    }
}
