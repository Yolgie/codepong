package at.cnoize.codepong.challenges

/**
 * Contract implemented by every MVP challenge module.
 *
 * A challenge is responsible for describing itself and producing deterministic, player-specific round data.
 * Determinism requirement: for identical `(id, eventSeed, playerId)` input tuple, [generateInput] must return
 * semantically identical [PlayerRoundData].
 */
interface ChallengeDefinition {
    /** Stable unique challenge identifier (UUID recommended, format not strictly enforced in MVP). */
    val id: String

    /** Human-readable challenge title shown in UI and event records. */
    val title: String

    /**
     * Numeric difficulty value used for tiering and progression.
     *
     * Tiers:
     * - 0..99 = Tutorial
     * - 100..299 = Easy
     * - 300..599 = Medium
     * - 600..999 = Hard
     * - 1000+ = Insane
     */
    val difficulty: Int

    /** Returns the challenge statement in Markdown format. */
    fun descriptionMarkdown(): String

    /** Returns examples in Markdown format. */
    fun examplesMarkdown(): String

    /**
     * Creates deterministic player-specific round data.
     *
     * @param eventSeed stable seed for the event.
     * @param playerId unique player identifier in the event.
     * @return player input text plus expected output text.
     */
    fun generateInput(eventSeed: String, playerId: String): PlayerRoundData
}

/**
 * Generated round data for one player.
 *
 * @property playerSpecificInput plain UTF-8 input payload sent to the player.
 * @property expectedResult canonical plain UTF-8 output for [playerSpecificInput].
 */
data class PlayerRoundData(
    val playerSpecificInput: String,
    val expectedResult: String,
) {
    private val normalizedExpectedResult: String = normalize(expectedResult)

    /**
     * Validates a submitted result by normalizing line endings, trimming whitespace on each line,
     * and comparing against the pre-normalized expected result.
     *
     * @param submittedResult plain UTF-8 output submitted by player code.
     * @return `true` when normalized outputs are equal, otherwise `false`.
     */
    fun validate(submittedResult: String): Boolean {
        return normalizedExpectedResult == normalize(submittedResult)
    }

    private fun normalize(value: String): String {
        return value
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .split("\n")
            .joinToString("\n") { it.trim() }
            .trim()
    }
}
