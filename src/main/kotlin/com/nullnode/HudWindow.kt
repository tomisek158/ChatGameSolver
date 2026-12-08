package com.nullnode

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.util.FormattedCharSequence
import org.lwjgl.glfw.GLFW
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class HudWindow(private val mod: ChatGameSolver) {
    private companion object {
        const val MIN_PANEL_WIDTH = 260
        const val MAX_PANEL_WIDTH = 480
        const val MIN_PANEL_HEIGHT = 100
        const val MAX_PANEL_HEIGHT = 350
    }

    private enum class ResizeEdge(val horizontal: Int, val vertical: Int) {
        TOP_LEFT(-1, -1), TOP(0, -1), TOP_RIGHT(1, -1),
        LEFT(-1, 0), RIGHT(1, 0),
        BOTTOM_LEFT(-1, 1), BOTTOM(0, 1), BOTTOM_RIGHT(1, 1)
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
    private var mouseWasDown = true
    private var resizeEdge: ResizeEdge? = null
    private var dragOffsetX = 0.0
    private var dragOffsetY = 0.0
    private var resizeStartMouseX = 0.0
    private var resizeStartMouseY = 0.0
    private var startWidth = 0
    private var startHeight = 0
    private var startLeft = 0
    private var startTop = 0

    private var interactionScreen: Screen? = null
    private var viewportWidth = 0
    private var viewportHeight = 0
    private var viewportScale = 0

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
        updateViewport(minecraft)
        if (validateInteraction(minecraft) && !isMouseDown(minecraft) && (dragging || resizing)) {
            handleInput(minecraft)
        }
        if (toastTicksRemaining > 0 && --toastTicksRemaining <= 0) {
            toastOpacity = 0f
            toastMessage = ""
        }
    }

    fun draw(ctx: GuiGraphicsExtractor) {
        val minecraft = Minecraft.getInstance()
        updateViewport(minecraft)
        if (validateInteraction(minecraft)) handleInput(minecraft)
        val dt = (15f * (System.currentTimeMillis() - lastFrame) / 1000f).coerceIn(0f, 1f)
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
        if (mod.answerDatabase.isLoaded && mod.solverState.answer.isNotEmpty()) rebuildWrap(minecraft)
        clampToViewport(viewportWidth, viewportHeight)
        val alphaValue = (255 * alpha).toInt()

        fillRoundedRect(ctx, left, top, panelWidth, panelHeight, applyAlpha(0x141417, alphaValue))
        drawRoundedBorder(ctx, left, top, panelWidth, panelHeight, applyAlpha(0x2A2A2E, alphaValue))
        ctx.enableScissor(left, top, left + panelWidth, top + panelHeight)
        if (panelWidth >= 40 && panelHeight >= 28) {
            ctx.fill(left + 5, top + 1, left + panelWidth - 5, top + 2, applyAlpha(0xA855F7, (alphaValue * 0.7f).toInt()))
            drawHeader(ctx, minecraft, alphaValue)
            if (dragging) {
                fillRoundedRect(ctx, left + 1, top + 2, panelWidth - 2, 26, applyAlpha(0xFFFFFF, (alphaValue * 0.05f).toInt()))
            }
        }
        if (panelWidth > 32 && panelHeight > 31) {
            ctx.enableScissor(left + 2, top + 29, left + panelWidth - 2, top + panelHeight - 2)
            drawBody(ctx, minecraft, alphaValue)
            ctx.disableScissor()
        }
        if (panelWidth >= 16 && panelHeight >= 16) {
            val handleAlpha = if (dragging || resizing) (alphaValue * 0.9f).toInt() else (alphaValue * 0.45f).toInt()
            drawHandles(ctx, applyAlpha(0xA855F7, handleAlpha))
        }
        ctx.disableScissor()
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
        val contentChanged = mod.solverState.displayQuestion != cachedQuestion || mod.solverState.answer != cachedAnswer
        cachedTextWidth = usable
        cachedQuestion = mod.solverState.displayQuestion
        cachedAnswer = mod.solverState.answer
        wrappedQuestion = if (cachedQuestion.isEmpty()) emptyList() else minecraft.font.split(Component.literal(cachedQuestion), usable)
        wrappedAnswer = if (cachedAnswer.isEmpty()) emptyList() else minecraft.font.split(Component.literal(cachedAnswer), usable)
        if (contentChanged && !dragging && !resizing) {
            val minimumHeight = 28 + 20 + (wrappedQuestion.size + wrappedAnswer.size + 2) * 12 + 40
            panelHeight = max(config.hudHeight, minimumHeight).coerceIn(MIN_PANEL_HEIGHT, MAX_PANEL_HEIGHT)
        }
    }

    private val config get() = mod.config

    private fun updateViewport(minecraft: Minecraft) {
        val window = minecraft.window
        val width = max(1, window.guiScaledWidth)
        val height = max(1, window.guiScaledHeight)
        if (width != viewportWidth || height != viewportHeight || window.guiScale != viewportScale) {
            clampToViewport(width, height)
            finishInteraction()
            mouseWasDown = true
            viewportWidth = width
            viewportHeight = height
            viewportScale = window.guiScale
        }
    }

    private fun validateInteraction(minecraft: Minecraft): Boolean {
        val unavailable = !visible || minecraft.player == null || !minecraft.isWindowActive ||
            minecraft.window.isMinimized || minecraft.mouseHandler.isMouseGrabbed ||
            minecraft.gui.overlay() != null
        if (unavailable || ((dragging || resizing) && minecraft.gui.screen() !== interactionScreen)) {
            finishInteraction()
            mouseWasDown = true
            return false
        }
        return true
    }

    private fun finishInteraction() {
        if (!dragging && !resizing) return
        dragging = false
        resizing = false
        resizeEdge = null
        interactionScreen = null
        config.hudX = left
        config.hudY = top
        config.hudWidth = panelWidth
        config.hudHeight = panelHeight
        mod.saveConfig()
    }

    private fun clampToViewport(width: Int, height: Int) {
        val safeWidth = max(1, width)
        val safeHeight = max(1, height)
        val marginX = min(2, (safeWidth - 1) / 2)
        val marginY = min(2, (safeHeight - 1) / 2)
        val maxWidth = min(MAX_PANEL_WIDTH, safeWidth - 2 * marginX)
        val maxHeight = min(MAX_PANEL_HEIGHT, safeHeight - 2 * marginY)
        panelWidth = panelWidth.coerceIn(min(MIN_PANEL_WIDTH, maxWidth), maxWidth)
        panelHeight = panelHeight.coerceIn(min(MIN_PANEL_HEIGHT, maxHeight), maxHeight)
        left = left.coerceIn(marginX, safeWidth - marginX - panelWidth)
        top = top.coerceIn(marginY, safeHeight - marginY - panelHeight)
    }

    private fun isMouseDown(minecraft: Minecraft): Boolean =
        GLFW.glfwGetMouseButton(minecraft.window.handle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS

    private fun handleInput(minecraft: Minecraft) {
        val mx = minecraft.mouseHandler.getScaledXPos(minecraft.window)
        val my = minecraft.mouseHandler.getScaledYPos(minecraft.window)
        val isDown = isMouseDown(minecraft)

        if (isDown && !mouseWasDown) {
            onPress(mx, my)
            if (dragging || resizing) interactionScreen = minecraft.gui.screen()
        }
        if (dragging) {
            left = (mx - dragOffsetX).roundToInt()
            top = (my - dragOffsetY).roundToInt()
            clampToViewport(viewportWidth, viewportHeight)
        }
        if (resizing) applyResize(mx, my, viewportWidth, viewportHeight)
        if (!isDown) finishInteraction()
        mouseWasDown = isDown
    }

    private fun onPress(mx: Double, my: Double) {
        if (alpha < 0.1f || mx < left || mx >= left + panelWidth || my < top || my >= top + panelHeight) return

        val edge = detectEdge(mx, my)
        if (edge != null) {
            resizing = true
            resizeEdge = edge
            resizeStartMouseX = mx
            resizeStartMouseY = my
            startWidth = panelWidth
            startHeight = panelHeight
            startLeft = left
            startTop = top
            return
        }

        if (panelWidth >= 40 && panelHeight >= 28 && my < top + 28 && mx >= left + panelWidth - 29) {
            visible = false
            mod.config.showHud = false
            mod.saveConfig()
            return
        }

        if (my < top + 28) {
            dragging = true
            dragOffsetX = mx - left
            dragOffsetY = my - top
        }
    }

    private fun detectEdge(mx: Double, my: Double): ResizeEdge? {
        if (mx < left || mx >= left + panelWidth || my < top || my >= top + panelHeight) return null
        val zoneX = min(6.0, panelWidth / 3.0)
        val zoneY = min(6.0, panelHeight / 3.0)
        val horizontal = when {
            mx < left + zoneX -> -1
            mx >= left + panelWidth - zoneX -> 1
            else -> 0
        }
        val vertical = when {
            my < top + zoneY -> -1
            my >= top + panelHeight - zoneY -> 1
            else -> 0
        }
        return ResizeEdge.entries.firstOrNull { it.horizontal == horizontal && it.vertical == vertical }
    }

    private fun applyResize(mx: Double, my: Double, width: Int, height: Int) {
        val edge = resizeEdge ?: return
        val dx = (mx - resizeStartMouseX).roundToInt()
        val dy = (my - resizeStartMouseY).roundToInt()
        val marginX = min(2, (max(1, width) - 1) / 2)
        val marginY = min(2, (max(1, height) - 1) / 2)
        val right = startLeft + startWidth
        val bottom = startTop + startHeight
        if (edge.horizontal != 0) {
            val available = if (edge.horizontal < 0) right - marginX else width - marginX - startLeft
            val maximum = min(MAX_PANEL_WIDTH, available).coerceAtLeast(1)
            panelWidth = (startWidth + edge.horizontal * dx).coerceIn(min(MIN_PANEL_WIDTH, maximum), maximum)
            left = if (edge.horizontal < 0) right - panelWidth else startLeft
        }
        if (edge.vertical != 0) {
            val available = if (edge.vertical < 0) bottom - marginY else height - marginY - startTop
            val maximum = min(MAX_PANEL_HEIGHT, available).coerceAtLeast(1)
            panelHeight = (startHeight + edge.vertical * dy).coerceIn(min(MIN_PANEL_HEIGHT, maximum), maximum)
            top = if (edge.vertical < 0) bottom - panelHeight else startTop
        }
    }

    private fun drawHandles(ctx: GuiGraphicsExtractor, col: Int) {
        ctx.fill(left, top, left + 8, top + 2, col)
        ctx.fill(left, top, left + 2, top + 9, col)
        ctx.fill(left + panelWidth - 8, top, left + panelWidth, top + 2, col)
        ctx.fill(left + panelWidth - 2, top, left + panelWidth, top + 9, col)
        ctx.fill(left + panelWidth / 2 - 4, top, left + panelWidth / 2 + 4, top + 2, col)
        ctx.fill(left, top + panelHeight - 2, left + 8, top + panelHeight, col)
        ctx.fill(left, top + panelHeight - 9, left + 2, top + panelHeight, col)
        ctx.fill(left + panelWidth - 8, top + panelHeight - 2, left + panelWidth, top + panelHeight, col)
        ctx.fill(left + panelWidth - 2, top + panelHeight - 9, left + panelWidth, top + panelHeight, col)
        ctx.fill(left, top + panelHeight / 2 - 4, left + 2, top + panelHeight / 2 + 4, col)
        ctx.fill(left + panelWidth - 2, top + panelHeight / 2 - 4, left + panelWidth, top + panelHeight / 2 + 4, col)
        ctx.fill(left + panelWidth / 2 - 4, top + panelHeight - 2, left + panelWidth / 2 + 4, top + panelHeight, col)
    }
}
