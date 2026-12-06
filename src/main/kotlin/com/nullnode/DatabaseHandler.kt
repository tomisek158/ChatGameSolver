package com.nullnode

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import net.minecraft.client.Minecraft
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.LocalTime
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import org.slf4j.LoggerFactory

class DatabaseHandler(private val mod: ChatGameSolver) {
    private companion object {
        const val ANSWER_DATABASE_URL =
            "https://raw.githubusercontent.com/tomisek158/ChatGameSolver/main/awdaw.json"
        const val MAX_FUZZY_DISTANCE = 2
    }

    private val logger = LoggerFactory.getLogger(DatabaseHandler::class.java)

    @Volatile
    private var entries: Map<String, String> = emptyMap()

    @Volatile
    private var anagrams: Map<String, String> = emptyMap()

    @Volatile
    private var sortedKeys: List<String> = emptyList()

    @Volatile
    var isLoaded = false
        private set

    private val syncing = AtomicBoolean(false)
    val isSyncing: Boolean
        get() = syncing.get()

    @Volatile
    var syncTime = "Never"
        private set

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()

    fun fetchAnswers() {
        if (!syncing.compareAndSet(false, true)) return

        val client = Minecraft.getInstance()
        client.execute {
            mod.hudWindow.toastMessage = "Updating answers..."
            mod.hudWindow.toastOpacity = 1f
        }

        Thread {
            var ok = false
            var count = 0
            try {
                val request = HttpRequest.newBuilder(URI.create(ANSWER_DATABASE_URL))
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json")
                    .GET().build()
                val response = http.send(request, HttpResponse.BodyHandlers.ofString())
                if (response.statusCode() in 200..299) {
                    val json = response.body().lineSequence()
                        .filterNot { it.trimStart().startsWith("#") }
                        .joinToString("\n")
                    val root = GsonBuilder().create().fromJson(json, JsonObject::class.java)
                    if (root != null) {
                        val loadedAnswers = HashMap<String, String>()
                        val loadedAnagrams = HashMap<String, String>()
                        for ((key, node) in root.entrySet()) {
                            val normalizedQuestion = mod.normalizeText(key)
                            if (normalizedQuestion.length < 3) continue
                            val answer = if (node.isJsonArray) node.asJsonArray[0].asString else node.asString
                            loadedAnswers[normalizedQuestion] = answer
                            val anagramKey = FuzzyMatcher.anagramKey(mod.normalizeText(answer))
                            if (anagramKey.length >= 4) loadedAnagrams[anagramKey] = answer
                        }
                        entries = loadedAnswers
                        anagrams = loadedAnagrams
                        sortedKeys = loadedAnswers.keys.sortedByDescending(String::length)
                        isLoaded = true
                        ok = true
                        count = loadedAnswers.size
                        val now = LocalTime.now()
                        syncTime = String.format(Locale.ROOT, "%02d:%02d", now.hour, now.minute)
                    }
                }
            } catch (exception: Exception) {
                logger.error("Failed to fetch the answer database", exception)
            } finally {
                client.execute {
                    syncing.set(false)
                    mod.hudWindow.toastMessage = if (ok) "$count answers loaded" else "Failed to load answers"
                    mod.hudWindow.toastTicksRemaining = 70
                }
            }
        }.start()
    }

    fun lookup(query: String): String? {
        if (!isLoaded) return null
        val snap = entries
        val keys = sortedKeys

        snap[query]?.let { return it }

        for (key in keys) {
            if (key.length >= 4 && query.contains(key)) return snap[key]
        }

        if (query.length >= 6) {
            var best: String? = null
            var bestDistance = 3
            for (key in snap.keys) {
                val distance = FuzzyMatcher.distanceAtMost(key, query, MAX_FUZZY_DISTANCE) ?: continue
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = snap[key]
                }
            }
            if (best != null) return best
        }

        if (!query.contains(' ') && query.length >= 4) {
            return anagrams[FuzzyMatcher.anagramKey(query)]
        }
        return null
    }

}
