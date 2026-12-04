package com.sam.closedloop.notification

import com.google.re2j.Pattern

/**
 * Bounded, linear-time matcher for signed vendor parameters.
 *
 * RE2/J deliberately excludes backreferences and lookaround, the constructs that require
 * backtracking. Nested repetitions remain safe, so existing vendor shapes do not need to be
 * weakened merely to satisfy an ad-hoc Java-regex grammar.
 */
internal class ProfilePattern private constructor(
    val expression: String,
    private val compiled: Pattern
) {
    fun containsMatchIn(value: CharSequence): Boolean = compiled.matcher(value).find()

    companion object {
        private const val MAX_PATTERN_LENGTH = 512
        private const val MAX_GROUPS = 32
        private const val MAX_ALTERNATIONS = 32

        fun compile(expression: String): ProfilePattern {
            require(expression.isNotBlank() && expression.length <= MAX_PATTERN_LENGTH) {
                "invalid vendor rule pattern"
            }
            require(expression.count { it == '(' } <= MAX_GROUPS) {
                "invalid vendor rule pattern"
            }
            require(expression.count { it == '|' } <= MAX_ALTERNATIONS) {
                "invalid vendor rule pattern"
            }
            require(!Regex("\\\\[1-9]").containsMatchIn(expression)) {
                "invalid vendor rule pattern"
            }
            require(noUnsupportedQuestionGroups(expression)) {
                "invalid vendor rule pattern"
            }
            // RE2/J 1.8 does not need non-capturing groups for safety. Normalize them to ordinary
            // groups because the engine never reads capture indexes from a signed rule.
            val normalized = expression.replace("(?:", "(")
            val pattern = runCatching {
                Pattern.compile(
                    normalized,
                    Pattern.CASE_INSENSITIVE or Pattern.DOTALL
                )
            }.getOrElse { throw IllegalArgumentException("invalid vendor rule pattern", it) }
            return ProfilePattern(expression, pattern)
        }

        private fun noUnsupportedQuestionGroups(expression: String): Boolean {
            var escaped = false
            var inCharacterClass = false
            var index = 0
            while (index < expression.length) {
                val character = expression[index]
                if (escaped) {
                    escaped = false
                    index++
                    continue
                }
                if (character == '\\') {
                    escaped = true
                    index++
                    continue
                }
                if (inCharacterClass) {
                    if (character == ']') inCharacterClass = false
                    index++
                    continue
                }
                if (character == '[') {
                    inCharacterClass = true
                    index++
                    continue
                }
                if (character == '(' && expression.getOrNull(index + 1) == '?' &&
                    expression.getOrNull(index + 2) != ':'
                ) {
                    return false
                }
                index++
            }
            return !escaped && !inCharacterClass
        }
    }
}
