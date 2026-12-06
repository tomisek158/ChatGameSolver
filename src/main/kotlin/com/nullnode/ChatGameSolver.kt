package com.nullnode

import com.mojang.blaze3d.platform.InputConstants
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundEvents
import net.minecraft.util.Mth
import org.slf4j.LoggerFactory
import org.lwjgl.glfw.GLFW
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.Executors
import java.util.concurrent.ThreadLocalRandom

class SolverState {
    var displayQuestion = ""
    var answer = ""
    var lastNormalizedQuestion = ""
    var lastQuestionAtMillis = 0L
    var lastAnswerSentAtMillis = 0L
    var lastDatabaseFetchAtMillis = 0L
    var lastGameAtMillis = 0L
    val gameIntervalMillis = 9 * 60 * 1000L
}

class ChatGameSolver : ClientModInitializer {
    private val logger = LoggerFactory.getLogger(ChatGameSolver::class.java)
    private val keyCategory = KeyMapping.Category.register(
        Identifier.fromNamespaceAndPath("chatgamesolver", "main")
    )
    internal val answerDatabase = DatabaseHandler(this)
    internal val hudWindow = HudWindow(this)
    internal val config = ModConfiguration()
    internal val solverState = SolverState()

    private val backgroundExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "chatgamesolver-worker").apply { isDaemon = true }
    }

    @Volatile
    private var pendingSend = false

    @Volatile
    private var sendAtMillis = 0L

    @Volatile
    private var lastWelcomePlayer = ""

    @Volatile
    private var lastWelcomeAtMillis = 0L

    private var toggleHudKey: KeyMapping? = null
    private var openSettingsKey: KeyMapping? = null
    private var configPath: Path? = null

    private companion object {
        const val DATABASE_REFRESH_INTERVAL_MILLIS = 20 * 60 * 1000L
        const val DUPLICATE_QUESTION_WINDOW_MILLIS = 3_000L
        const val WELCOME_REPEAT_WINDOW_MILLIS = 5_000L
        const val MINIMUM_SEND_INTERVAL_MILLIS = 2_400L

        const val HUD_VISIBLE_KEY = "h"
        const val HUD_X_KEY = "x"
        const val HUD_Y_KEY = "y"
        const val HUD_WIDTH_KEY = "w"
        const val HUD_HEIGHT_KEY = "h_px"
        const val AUTO_SEND_KEY = "as"
        const val COPY_ANSWER_KEY = "ac"
        const val RESPONSE_DELAY_KEY = "ad"
        const val PLAY_SOUNDS_KEY = "ps"
        const val WELCOME_RAFFLE_KEY = "awel"
        const val WELCOME_DELAY_KEY = "awel_dly"
        const val WELCOME_MESSAGE_KEY = "awel_msg"
        const val SAFE_MODE_KEY = "safeMode"
    }

    internal var settingsScreenOpen = false

    override fun onInitializeClient() {
        toggleHudKey = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.chatgamesolver.toggle_hud",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_INSERT,
                keyCategory
            )
        )
        openSettingsKey = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.chatgamesolver.toggle_menu",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_HOME,
                keyCategory
            )
        )
        configPath = Paths.get(
            Minecraft.getInstance().gameDirectory.absolutePath,
            "config",
            "chatgamesolver.json"
        )
        loadConfig()
        answerDatabase.fetchAnswers()

        if (solverState.lastGameAtMillis == 0L) {
            solverState.lastGameAtMillis = System.currentTimeMillis()
        }

        ClientReceiveMessageEvents.CHAT.register { msg, _, _, _, _ ->
            handleChatMessage(msg.string)
        }
        ClientReceiveMessageEvents.GAME.register { msg, overlay ->
            if (!overlay) handleChatMessage(msg.string)
        }

        @Suppress("DEPRECATION")
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("chatgamesolver", "hud")) { ctx, _ ->
            if (Minecraft.getInstance().player != null) hudWindow.draw(ctx)
        }

        ClientTickEvents.END_CLIENT_TICK.register { client ->
            toggleHudKey?.let { key ->
                while (key.consumeClick()) {
                    hudWindow.visible = !hudWindow.visible
                    config.showHud = hudWindow.visible
                    saveConfig()
                }
            }
            openSettingsKey?.let { key ->
                while (key.consumeClick()) {
                    if (!settingsScreenOpen) {
                        settingsScreenOpen = true
                        client.setScreenAndShow(SettingsScreen(this))
                    }
                }
            }

            if (config.autoSend && pendingSend) sendPendingAnswer(client)

            val now = System.currentTimeMillis()
            if (solverState.lastDatabaseFetchAtMillis == 0L ||
                now - solverState.lastDatabaseFetchAtMillis > DATABASE_REFRESH_INTERVAL_MILLIS
            ) {
                solverState.lastDatabaseFetchAtMillis = now
                answerDatabase.fetchAnswers()
            }
            hudWindow.tick(client)
        }

        Runtime.getRuntime().addShutdownHook(Thread { saveConfig() })
    }

    private fun handleChatMessage(raw: String) {
        if (config.welcomeRaffle && scheduleWelcomeRaffle(raw)) return

        val question = TextNormalizer.extractQuestion(raw) ?: return
        if (
            question == solverState.lastNormalizedQuestion &&
            System.currentTimeMillis() - solverState.lastQuestionAtMillis < DUPLICATE_QUESTION_WINDOW_MILLIS
        ) return

        backgroundExecutor.submit {
            val answer = answerDatabase.lookup(question) ?: return@submit
            Minecraft.getInstance().execute {
                solverState.lastNormalizedQuestion = question
                solverState.lastQuestionAtMillis = System.currentTimeMillis()
                solverState.lastGameAtMillis = System.currentTimeMillis()
                solverState.displayQuestion = TextNormalizer.cleanForDisplay(raw)
                solverState.answer = answer
                pendingSend = false
                hudWindow.resetAnimation()

                if (config.playSounds) {
                    Minecraft.getInstance().soundManager.play(
                        SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 0.5f)
                    )
                }
                if (config.copyAnswer) Minecraft.getInstance().keyboardHandler.setClipboard(answer)
                if (config.autoSend) {
                    val baseDelaySeconds = if (config.safeMode) {
                        val questionLength = solverState.displayQuestion.length
                        val answerLength = answer.length
                        (questionLength / 30.0) + (answerLength / 12.0) + 0.25
                    } else {
                        config.responseDelaySeconds
                    }
                    sendAtMillis = System.currentTimeMillis() + (baseDelaySeconds * 1000).toLong() +
                        ThreadLocalRandom.current().nextLong(200, 600)
                    pendingSend = true
                }
            }
        }
    }

    private fun scheduleWelcomeRaffle(raw: String): Boolean {
        val playerName = TextNormalizer.extractWelcomePlayer(raw) ?: return false
        val client = Minecraft.getInstance()
        val currentPlayerName = client.player?.name?.string
        if (currentPlayerName != null && currentPlayerName.equals(playerName, ignoreCase = true)) return false

        val now = System.currentTimeMillis()
        if (
            playerName.equals(lastWelcomePlayer, ignoreCase = true) &&
            now - lastWelcomeAtMillis <= WELCOME_REPEAT_WINDOW_MILLIS
        ) return false

        lastWelcomePlayer = playerName
        lastWelcomeAtMillis = now
        val delayMillis = (
            (config.welcomeDelaySeconds * 1000).toLong() +
                ThreadLocalRandom.current().nextLong(30, 100)
            ).coerceIn(100L, 950L)

        backgroundExecutor.submit {
            try {
                Thread.sleep(delayMillis)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return@submit
            }

            client.execute {
                val connection = client.player?.connection ?: return@execute
                connection.sendCommand("welcomeraffle $playerName")

                hudWindow.toastMessage = "Welcomed $playerName to DreamLand."
                hudWindow.toastOpacity = 1f
                hudWindow.toastTicksRemaining = 50
                if (config.playSounds) {
                    client.soundManager.play(
                        SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 0.6f)
                    )
                }
            }
        }
        return true
    }

    private fun sendPendingAnswer(client: Minecraft) {
        val net = client.player?.connection ?: return
        val now = System.currentTimeMillis()
        if (now < sendAtMillis || solverState.answer.isEmpty()) return
        if (now - solverState.lastAnswerSentAtMillis < MINIMUM_SEND_INTERVAL_MILLIS) return
        if (client.hasShiftDown()) return

        pendingSend = false
        if (solverState.answer.startsWith("/")) {
            net.sendCommand(solverState.answer.substring(1))
        } else {
            net.sendChat(solverState.answer)
        }
        solverState.lastAnswerSentAtMillis = now
    }

    internal fun normalizeText(text: String): String = TextNormalizer.normalize(text)

    internal fun saveConfig() {
        val path = configPath ?: return
        backgroundExecutor.submit {
            try {
                Files.createDirectories(path.parent)
                val obj = JsonObject()
                obj.addProperty(HUD_VISIBLE_KEY, config.showHud)
                obj.addProperty(HUD_X_KEY, config.hudX)
                obj.addProperty(HUD_Y_KEY, config.hudY)
                obj.addProperty(HUD_WIDTH_KEY, config.hudWidth)
                obj.addProperty(HUD_HEIGHT_KEY, config.hudHeight)
                obj.addProperty(AUTO_SEND_KEY, config.autoSend)
                obj.addProperty(COPY_ANSWER_KEY, config.copyAnswer)
                obj.addProperty(RESPONSE_DELAY_KEY, config.responseDelaySeconds)
                obj.addProperty(PLAY_SOUNDS_KEY, config.playSounds)
                obj.addProperty(WELCOME_RAFFLE_KEY, config.welcomeRaffle)
                obj.addProperty(WELCOME_DELAY_KEY, config.welcomeDelaySeconds)
                obj.addProperty(WELCOME_MESSAGE_KEY, config.welcomeMessage)
                obj.addProperty(SAFE_MODE_KEY, config.safeMode)
                Files.writeString(path, GsonBuilder().setPrettyPrinting().create().toJson(obj))
            } catch (exception: Exception) {
                logger.error("Failed to save ChatGameSolver settings", exception)
            }
        }
    }

    private fun loadConfig() {
        val path = configPath ?: return
        if (!Files.exists(path)) return
        try {
            val configJson = GsonBuilder().create().fromJson(Files.readString(path), JsonObject::class.java) ?: return
            config.showHud = configJson.booleanValue(HUD_VISIBLE_KEY, true)
            config.hudX = configJson.intValue(HUD_X_KEY, 10)
            config.hudY = configJson.intValue(HUD_Y_KEY, 10)
            config.hudWidth = Mth.clamp(configJson.intValue(HUD_WIDTH_KEY, 340), 260, 480)
            config.hudHeight = Mth.clamp(configJson.intValue(HUD_HEIGHT_KEY, 140), 100, 350)
            config.autoSend = configJson.booleanValue(AUTO_SEND_KEY, false)
            config.copyAnswer = configJson.booleanValue(COPY_ANSWER_KEY, false)
            config.responseDelaySeconds = Mth.clamp(configJson.doubleValue(RESPONSE_DELAY_KEY, 2.0), 1.0, 5.0)
            config.playSounds = configJson.booleanValue(PLAY_SOUNDS_KEY, true)
            config.welcomeRaffle = configJson.booleanValue(WELCOME_RAFFLE_KEY, true)
            config.welcomeDelaySeconds = Mth.clamp(configJson.doubleValue(WELCOME_DELAY_KEY, 0.3), 0.1, 1.0)
            config.welcomeMessage = if (configJson.has(WELCOME_MESSAGE_KEY)) {
                configJson.get(WELCOME_MESSAGE_KEY).asString
            } else {
                "/welcomeraffle {player}"
            }
            config.safeMode = configJson.booleanValue(SAFE_MODE_KEY, false)
            hudWindow.visible = config.showHud
            hudWindow.left = config.hudX
            hudWindow.top = config.hudY
            hudWindow.panelWidth = config.hudWidth
            hudWindow.panelHeight = config.hudHeight
        } catch (exception: Exception) {
            logger.error("Failed to load ChatGameSolver settings", exception)
        }
    }
}

private fun JsonObject.booleanValue(key: String, defaultValue: Boolean): Boolean =
    if (has(key)) get(key).asBoolean else defaultValue

private fun JsonObject.intValue(key: String, defaultValue: Int): Int =
    if (has(key)) get(key).asInt else defaultValue

private fun JsonObject.doubleValue(key: String, defaultValue: Double): Double =
    if (has(key)) get(key).asDouble else defaultValue
