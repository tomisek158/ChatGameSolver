package com.nullnode

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import java.util.Locale
import kotlin.math.abs

class SettingsScreen(private val mod: ChatGameSolver) : Screen(Component.literal("Settings")) {
    private var sliderDrag = false
    private var lastFrame = System.currentTimeMillis()
    private val toggleAnimations = FloatArray(Toggle.entries.size)

    private enum class Toggle {
        SHOW_HUD,
        AUTO_SEND,
        COPY_ANSWER,
        PLAY_SOUNDS,
        WELCOME_RAFFLE,
        SAFE_MODE
    }

    private companion object {
        const val PANEL_WIDTH = 300
        const val PANEL_HEIGHT = 350
        const val DELAY_MIN_SECONDS = 1.0
        const val DELAY_MAX_SECONDS = 5.0
        const val DELAY_SLIDER_WIDTH = 268
    }

    init {
        toggleAnimations[Toggle.SHOW_HUD.ordinal] = if (mod.config.showHud) 1f else 0f
        toggleAnimations[Toggle.AUTO_SEND.ordinal] = if (mod.config.autoSend) 1f else 0f
        toggleAnimations[Toggle.COPY_ANSWER.ordinal] = if (mod.config.copyAnswer) 1f else 0f
        toggleAnimations[Toggle.PLAY_SOUNDS.ordinal] = if (mod.config.playSounds) 1f else 0f
        toggleAnimations[Toggle.WELCOME_RAFFLE.ordinal] = if (mod.config.welcomeRaffle) 1f else 0f
        toggleAnimations[Toggle.SAFE_MODE.ordinal] = if (mod.config.safeMode) 1f else 0f
    }

    override fun extractBackground(ctx: GuiGraphicsExtractor, x: Int, y: Int, d: Float) {}

    override fun extractRenderState(ctx: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(ctx, mouseX, mouseY, delta)

        val cx = (width - PANEL_WIDTH) / 2
        val cy = (height - PANEL_HEIGHT) / 2
        val dt = ((System.currentTimeMillis() - lastFrame) / 1000f).coerceIn(0f, 0.1f)
        lastFrame = System.currentTimeMillis()

        ctx.fill(0, 0, width, height, 0x80000000.toInt())

        fillRoundedRect(ctx, cx, cy, PANEL_WIDTH, PANEL_HEIGHT, 0xFF141417.toInt())
        drawRoundedBorder(ctx, cx, cy, PANEL_WIDTH, PANEL_HEIGHT, 0xFF2A2A2E.toInt())
        ctx.fill(cx + 5, cy + 1, cx + 295, cy + 2, 0xB0A855F7.toInt())

        fillRoundedRect(ctx, cx + 1, cy + 2, 298, 28, 0xFF1A1A1E.toInt())
        ctx.fill(cx + 4, cy + 29, cx + 296, cy + 30, 0xFF222226.toInt())
        ctx.text(font, "Settings", cx + 14, cy + 12, 0xFFFFFFFF.toInt(), false)

        val bx = cx + 279
        val by = cy + 14
        for (i in -3..3) {
            ctx.fill(bx + i, by + i, bx + i + 1, by + i + 1, 0xFF666666.toInt())
            ctx.fill(bx + i, by - i, bx + i + 1, by - i + 1, 0xFF666666.toInt())
        }

        var row = cy + 38
        row = renderToggle(ctx, cx + 16, row, "Show HUD", mod.config.showHud, Toggle.SHOW_HUD, dt)
        row = renderToggle(ctx, cx + 16, row, "Send answers", mod.config.autoSend, Toggle.AUTO_SEND, dt)
        row = renderToggle(ctx, cx + 16, row, "Copy answers", mod.config.copyAnswer, Toggle.COPY_ANSWER, dt)
        row = renderToggle(ctx, cx + 16, row, "Sounds", mod.config.playSounds, Toggle.PLAY_SOUNDS, dt)
        row = renderToggle(
            ctx, cx + 16, row, "Welcome raffle", mod.config.welcomeRaffle,
            Toggle.WELCOME_RAFFLE, dt, sub = "DreamLand only"
        )
        row = renderToggle(
            ctx, cx + 16, row, "Safe mode", mod.config.safeMode,
            Toggle.SAFE_MODE, dt, sub = "Typing delay"
        ) + 6

        ctx.text(font, "Answer delay", cx + 16, row, 0xFFCCCCCC.toInt(), false)
        val delayText = String.format(Locale.ROOT, "%.1fs", mod.config.responseDelaySeconds)
        ctx.text(
            font,
            delayText,
            cx + 284 - font.width(delayText),
            row,
            0xFFA855F7.toInt(),
            false
        )

        val sy = row + 14
        ctx.fill(cx + 16, sy + 1, cx + 284, sy + 4, 0xFF252528.toInt())
        val delayRange = DELAY_MAX_SECONDS - DELAY_MIN_SECONDS
        val pct = ((mod.config.responseDelaySeconds - DELAY_MIN_SECONDS) / delayRange).coerceIn(0.0, 1.0)
        val hx = cx + 16 + (pct * DELAY_SLIDER_WIDTH).toInt()
        if (pct > 0) ctx.fill(cx + 16, sy + 1, hx, sy + 4, 0xFFA855F7.toInt())

        for (i in -4..4) for (j in -4..4) {
            if (i * i + j * j <= 20) ctx.fill(hx + i, sy + 2 + j, hx + i + 1, sy + 2 + j + 1, 0xFFFFFFFF.toInt())
        }
        ctx.fill(hx - 1, sy + 1, hx + 1, sy + 3, 0xFFA855F7.toInt())

        val dbX = cx + 186
        val dbY = cy + 306
        fillRoundedRect(ctx, dbX, dbY, 100, 28, 0xFF1E1E22.toInt())
        drawRoundedBorder(ctx, dbX, dbY, 100, 28, 0xFF333338.toInt())
        val dbLabel = if (mod.answerDatabase.isLoaded) "Reload answers" else "Loading..."
        ctx.text(
            font,
            dbLabel,
            dbX + 50 - font.width(dbLabel) / 2,
            dbY + 10,
            0xFFAAAAAA.toInt(),
            false
        )

        ctx.text(font, "Made by NullNode", cx + 10, cy + 337, 0xFF2E2E32.toInt(), false)
    }

    private fun renderToggle(
        ctx: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        label: String,
        on: Boolean,
        toggle: Toggle,
        dt: Float,
        sub: String? = null
    ): Int {
        val index = toggle.ordinal
        val target = if (on) 1f else 0f
        if (abs(toggleAnimations[index] - target) > 0.01f)
            toggleAnimations[index] += (target - toggleAnimations[index]) * 12f * dt
        else
            toggleAnimations[index] = target

        ctx.text(font, label, x, y + 4, 0xFFCCCCCC.toInt(), false)
        if (sub != null) {
            val labelW = font.width(label)
            ctx.text(font, "($sub)", x + labelW + 6, y + 4, 0xFF777777.toInt(), false)
        }

        val animationProgress = toggleAnimations[index]
        val trackColor = 0xFF000000.toInt() or
                ((30 + (138 * animationProgress)).toInt() shl 16) or
                ((30 + (55 * animationProgress)).toInt() shl 8) or
                (34 + (213 * animationProgress)).toInt()

        val trackX = x + 232
        val trackY = y + 2
        ctx.fill(trackX - 1, trackY - 1, trackX + 43, trackY + 15, 0xFF18181B.toInt())
        ctx.fill(trackX, trackY, trackX + 42, trackY + 14, trackColor)

        val knobX = trackX + 2 + (animationProgress * (42 - 14)).toInt()
        val knobColor = if (animationProgress > 0.5f) 0xFFFFFFFF.toInt() else 0xFF999999.toInt()
        ctx.fill(knobX, trackY + 2, knobX + 10, trackY + 12, knobColor)
        return y + 26
    }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        if (click.button() != 0) return false
        val mx = click.x
        val my = click.y
        val cx = (width - PANEL_WIDTH) / 2
        val cy = (height - PANEL_HEIGHT) / 2

        if (mx >= cx + 270 && mx <= cx + 300 && my >= cy && my <= cy + 30) {
            onClose()
            playClick()
            return true
        }

        var row = cy + 38
        if (inRect(mx, my, cx + 16, row, 268, 23)) {
            mod.config.showHud = !mod.config.showHud
            mod.hudWindow.visible = mod.config.showHud
            playClick()
            return true
        }
        row += 26
        if (inRect(mx, my, cx + 16, row, 268, 23)) {
            mod.config.autoSend = !mod.config.autoSend
            playClick()
            return true
        }
        row += 26
        if (inRect(mx, my, cx + 16, row, 268, 23)) {
            mod.config.copyAnswer = !mod.config.copyAnswer
            playClick()
            return true
        }
        row += 26
        if (inRect(mx, my, cx + 16, row, 268, 23)) {
            mod.config.playSounds = !mod.config.playSounds
            playClick()
            return true
        }
        row += 26
        if (inRect(mx, my, cx + 16, row, 268, 23)) {
            mod.config.welcomeRaffle = !mod.config.welcomeRaffle
            playClick()
            return true
        }
        row += 26
        if (inRect(mx, my, cx + 16, row, 268, 23)) {
            mod.config.safeMode = !mod.config.safeMode
            playClick()
            return true
        }
        row += 32

        if (mx >= cx + 16 && mx <= cx + 284 && my >= row + 8 && my <= row + 24) {
            sliderDrag = true
            setSliderValue(mx, cx)
            return true
        }

        if (inRect(mx, my, cx + 186, cy + 306, 100, 28)) {
            mod.answerDatabase.fetchAnswers()
            playClick()
            return true
        }

        return super.mouseClicked(click, doubled)
    }

    override fun mouseDragged(click: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (sliderDrag) {
            setSliderValue(click.x, (width - PANEL_WIDTH) / 2)
            return true
        }
        return super.mouseDragged(click, dx, dy)
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        sliderDrag = false
        return super.mouseReleased(click)
    }

    override fun onClose() {
        mod.saveConfig()
        mod.settingsScreenOpen = false
        super.onClose()
    }

    private fun setSliderValue(mx: Double, cx: Int) {
        val progress = ((mx - (cx + 16)) / DELAY_SLIDER_WIDTH).coerceIn(0.0, 1.0)
        mod.config.responseDelaySeconds = DELAY_MIN_SECONDS +
            progress * (DELAY_MAX_SECONDS - DELAY_MIN_SECONDS)
    }

    private fun inRect(mx: Double, my: Double, rx: Int, ry: Int, rw: Int, rh: Int) =
        mx >= rx && mx <= rx + rw && my >= ry && my <= ry + rh

    private fun playClick() =
        minecraft.soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f))

    override fun isPauseScreen() = false
}
