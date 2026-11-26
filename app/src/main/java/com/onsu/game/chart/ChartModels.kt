package com.onsu.game.chart

/** Direction codes: 0=Up, 1=UpRight, 2=Right, 3=DownRight, 4=Down, 5=DownLeft, 6=Left, 7=UpLeft. */
data class Arrow(val direction: Int, val reverse: Boolean = false) {
    init {
        require(direction in 0..7) { "direction must be 0..7" }
    }

    /** A reverse (red) arrow must be answered with the opposite direction. */
    val requiredDirection: Int
        get() = if (reverse) (direction + 4) % 8 else direction
}

data class Phrase(val arrows: List<Arrow>, val targetOffsetMs: Int) {
    init {
        require(arrows.isNotEmpty()) { "a phrase needs at least one arrow" }
        require(targetOffsetMs >= 0) { "targetOffsetMs must not be negative" }
    }
}

/**
 * A complete immutable chart. Persisted as a single encoded string, so no
 * serialization library is needed (none is available on this project's classpath).
 */
data class GameChart(
    val version: Int,
    val slotMs: Int,
    val phrases: List<Phrase>
) {
    val phraseCount: Int
        get() = phrases.size

    init {
        require(version >= 1) { "chart version must be >= 1" }
        require(slotMs > 0) { "slotMs must be positive" }
        require(phrases.isNotEmpty()) { "a chart needs at least one phrase" }
        require(phrases.all { it.targetOffsetMs <= slotMs }) {
            "a beat target cannot fall outside its phrase slot"
        }
    }

    /** Format: `v1;1100;190;4,7R,2,5@900;...` */
    fun encode(): String = buildString {
        append('v').append(version).append(';').append(slotMs).append(';').append(phrases.size)
        for (phrase in phrases) {
            append(';')
            append(
                phrase.arrows.joinToString(",") { arrow ->
                    arrow.direction.toString() + if (arrow.reverse) "R" else ""
                }
            )
            append('@').append(phrase.targetOffsetMs)
        }
    }

    companion object {
        fun decode(raw: String): GameChart {
            val parts = raw.split(';')
            require(parts.size >= 4) { "chart header is incomplete" }
            val version = parts[0].removePrefix("v").toIntOrNull()
                ?: throw IllegalArgumentException("bad chart version header: ${parts[0]}")
            val slotMs = parts[1].toInt()
            val declaredCount = parts[2].toInt()
            val phraseTokens = parts.subList(3, parts.size)
            require(phraseTokens.size == declaredCount) {
                "chart declares $declaredCount phrases but carries ${phraseTokens.size}"
            }
            val phrases = phraseTokens.map { token ->
                val at = token.lastIndexOf('@')
                require(at > 0) { "phrase is missing its @target: $token" }
                val target = token.substring(at + 1).toInt()
                val arrowTokens = token.substring(0, at).split(',')
                val arrows = arrowTokens.map { arrowToken ->
                    val reverse = arrowToken.endsWith("R")
                    val directionText = if (reverse) arrowToken.dropLast(1) else arrowToken
                    Arrow(directionText.toInt(), reverse)
                }
                Phrase(arrows, target)
            }
            return GameChart(version, slotMs, phrases)
        }
    }
}
