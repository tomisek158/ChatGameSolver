package com.nullnode

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

object TextNormalizer {
    private val formattingCodes = Regex("\u00A7[0-9a-fk-or]", RegexOption.IGNORE_CASE)
    private val metadataPrefix = Regex(
        """(?i)^(?:\s*\[[^\]]*]|\s*\([^\)]*\)|\s*<[^>]*>)+\s*"""
    )
    private val questionPrefix = Regex(
        """(?i)^(?:\s*(?:chat\s*games?|question|q|game|trivia|solver)\s*[:|-]?\s*|[»›>\u27A4\u21D2]+\s*)+"""
    )
    private val combiningMarks = Regex("\\p{Mn}+")

    private val excludedWords = setOf(
        "here", "zde", "server", "serveru", "player", "hrac", "hrace", "hráče", "hráč",
        "the", "to", "for", "pro", "se", "na", "poprve", "poprvé", "pripojil", "připojil",
        "welcome", "vitej", "vítaj", "vítáme", "vitame", "privitej", "přivítej", "raffle",
        "tombola", "click", "klikni", "warm", "give", "them", "lets", "let"
    )

    private val welcomePatterns = listOf(
        Regex("""(?i)klikni\s+zde\s+pro\s+pozdrav\s+\*?\s*([a-zA-Z0-9_]{3,16})"""),
        Regex("""(?i)\*?\s*([a-zA-Z0-9_]{3,16})\s+je\s+u\s+nás\s+poprvé"""),
        Regex("""(?i)\*?\s*([a-zA-Z0-9_]{3,16})\s+je\s+u\s+nas\s+poprve"""),
        Regex("""(?i)(?:přivítejne|privitejne|přivítejme|privitejme)\s+(?:ho|ji)?\s*\*?\s*([a-zA-Z0-9_]{3,16})"""),
        Regex("""(?i)click\s+here\s+to\s+welcome\s+([a-zA-Z0-9_]{3,16})"""),
        Regex("""(?i)klikni\s+zde\s+pro\s+přivítání\s+([a-zA-Z0-9_]{3,16})"""),
        Regex("""(?i)klikni\s+zde\s+pro\s+privitani\s+([a-zA-Z0-9_]{3,16})"""),
        Regex("""(?i)welcome\s+([a-zA-Z0-9_]{3,16})\s+to\s+the\s+server"""),
        Regex("""(?i)(?:přivítejne|privitejne|přivítej|privitej)\s+(?:hráče|hrace)?\s*\*?\s*([a-zA-Z0-9_]{3,16})"""),
        Regex("""(?i)vítáme\s+(?:hráče|hrace)?\s*\*?\s*([a-zA-Z0-9_]{3,16})"""),
        Regex("""(?i)vitame\s+(?:hráče|hrace)?\s*\*?\s*([a-zA-Z0-9_]{3,16})"""),
        Regex("""(?i)vítaj\s+([a-zA-Z0-9_]{3,16})\s+na\s+serveru"""),
        Regex("""(?i)vitej\s+([a-zA-Z0-9_]{3,16})\s+na\s+serveru"""),
        Regex("""(?i)vítáme\s+te\s+([a-zA-Z0-9_]{3,16})"""),
        Regex("""(?i)hráč\s+\*?\s*([a-zA-Z0-9_]{3,16})\s+se\s+(?:poprvé|poprve)?\s*připojil"""),
        Regex("""(?i)hrac\s+\*?\s*([a-zA-Z0-9_]{3,16})\s+se\s+(?:poprvé|poprve)?\s*pripojil"""),
        Regex("""(?i)napiš\s+['"]?(?:welcome|vitej|vítaj)\s+([a-zA-Z0-9_]{3,16})['"]?"""),
        Regex("""(?i)napis\s+['"]?(?:welcome|vitej|vítaj)\s+([a-zA-Z0-9_]{3,16})['"]?""")
    )

    fun extractWelcomePlayer(raw: String): String? {
        val clean = formattingCodes.replace(raw, "").trim()
        for (pattern in welcomePatterns) {
            val match = pattern.find(clean)
            if (match != null) {
                val name = match.groupValues[1].trim().trimStart('*').trim()
                if (name.length in 3..16 && !excludedWords.contains(name.lowercase(Locale.ROOT))) {
                    return name
                }
            }
        }
        return null
    }

    fun extractQuestion(raw: String): String? {
        return normalize(cleanForDisplay(raw)).takeIf { it.length >= 3 }
    }

    fun cleanForDisplay(raw: String): String {
        if (raw.length < 3) return ""
        val withoutFormatting = formattingCodes.replace(raw, "")
        return questionPrefix.replace(metadataPrefix.replace(withoutFormatting, ""), "").trim()
    }

    fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(
            value.lowercase(Locale.ROOT).replace("?", "").replace(":", ""),
            Normalizer.Form.NFD
        )
        val withoutMarks = combiningMarks.replace(decomposed, "")
        return buildString(withoutMarks.length) {
            var previousWasSpace = true
            for (character in withoutMarks) {
                if (character.isLetterOrDigit() || character in "+-*/.") {
                    append(character)
                    previousWasSpace = false
                } else if (!previousWasSpace) {
                    append(' ')
                    previousWasSpace = true
                }
            }
        }.trim()
    }
}

object FuzzyMatcher {
    internal fun distanceAtMost(first: String, second: String, maxDistance: Int): Int? {
        require(maxDistance >= 0) { "maxDistance must not be negative" }
        if (abs(first.length - second.length) > maxDistance) return null
        if (first.isEmpty()) return second.length
        if (second.isEmpty()) return first.length

        val infinity = maxDistance + 1
        var previous = IntArray(second.length + 1) { infinity }
        var current = IntArray(second.length + 1) { infinity }
        for (column in 0..minOf(second.length, maxDistance)) {
            previous[column] = column
        }

        for (row in 1..first.length) {
            val firstColumn = maxOf(1, row - maxDistance)
            val lastColumn = minOf(second.length, row + maxDistance)
            current[firstColumn - 1] = infinity
            if (lastColumn < second.length) current[lastColumn + 1] = infinity
            current[0] = if (row <= maxDistance) row else infinity

            for (column in firstColumn..lastColumn) {
                val substitution = previous[column - 1] +
                    if (first[row - 1] == second[column - 1]) 0 else 1
                current[column] = minOf(
                    previous[column] + 1,
                    current[column - 1] + 1,
                    substitution
                )
            }

            val swap = previous
            previous = current
            current = swap
        }

        return previous[second.length].takeIf { it <= maxDistance }
    }

    fun distance(first: String, second: String): Int {
        val maximumDistance = maxOf(first.length, second.length)
        return distanceAtMost(first, second, maximumDistance) ?: maximumDistance
    }

    fun anagramKey(value: String): String = value.toCharArray().also { it.sort() }.concatToString()

    fun isClose(first: String, second: String, maxDistance: Int): Boolean =
        maxDistance > 0 && distanceAtMost(first, second, maxDistance - 1) != null
}
