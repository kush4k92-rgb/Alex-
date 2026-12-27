package com.vesper.assistant.core.phone_control

import java.util.Locale

enum class IntentClassification {
    ACTIONABLE,
    EMERGENCY_STOP,
    NEGATED,
    QUESTION,
    PAST_TENSE,
    FRAGMENT
}

/**
 * Guards all local fast-intent phone/app control shortcuts against false triggers:
 * - Emergency stops ("Stop", "Ruk jao", "Cancel", "Band karo") immediately abort active tasks.
 * - Negations ("mat kholna", "don't open", "band mat karo") are blocked.
 * - Capability/meta questions ("kya tum YouTube chala sakte ho?", "can you call?") are blocked.
 * - Past-tense narration ("maine kal WhatsApp khola tha") is blocked.
 * - Noisy 1-word fragments are blocked unless they match explicit emergency stops.
 */
object IntentGuard {

    private val EMERGENCY_STOP_EXACT = setOf(
        "stop", "cancel", "abort", "ruko", "ruk", "ruk jao", "rukjao",
        "band karo", "band kr", "bas karo", "bas", "chhodo", "rehne do",
        "stop it", "stop task", "cancel task", "stop automation", "stop control"
    )

    private val EMERGENCY_STOP_PHRASES = listOf(
        Regex("""\b(ruk\s*jao|band\s+karo|bas\s+karo|stop\s+(?:the\s+)?(?:task|action|automation|control|it|now)|cancel\s+(?:the\s+)?(?:task|action|automation|it))\b""")
    )

    private val NEGATION_PATTERNS = listOf(
        Regex("""\bdon['’]?t\b"""),
        Regex("""\bdo\s+not\b"""),
        Regex("""\bnever\b"""),
        Regex("""\bmat\s+(?:khol\w*|kar\w*|bhej\w*|call\s+kar\w*|chala\w*|baja\w*|band\s+kar\w*|on\s+kar\w*|off\s+kar\w*|delete\w*|laga\w*)\b"""),
        Regex("""\bband\s+mat\s+kar\w*\b"""),
        Regex("""\bnahi\s+(?:khol\w*|kar\w*|bhej\w*|chahiye|chala\w*|baja\w*)\b"""),
        Regex("""\bnahin\s+(?:khol\w*|kar\w*|bhej\w*|chahiye)\b"""),
        Regex("""\bno\s+need\s+to\b"""),
        Regex("""\bplease\s+don['’]?t\b"""),
        Regex("""\bnot\s+now\b""")
    )

    private val QUESTION_PATTERNS = listOf(
        Regex("""\bkya\s+(?:tum|aap|vesper|tu)\b"""),
        Regex("""\b(?:can|could|would|will|do)\s+you\b"""),
        Regex("""\bare\s+you\s+able\b"""),
        Regex("""\bdo\s+you\s+know\s+how\b"""),
        Regex("""\bhow\s+(?:do\s+i|to|can\s+i)\b"""),
        Regex("""\b(?:chala|khol|bhej|kar|bajaa?)\s+sakt[aei]\s+ho\b"""),
        Regex("""\bsakt[aei]\s+ho\s*(?:\?|$)"""),
        Regex("""\bis\s+it\s+possible\b"""),
        Regex("""\bwhat\s+(?:is|are|does|do)\b"""),
        Regex("""\bwhy\s+(?:is|are|did|does)\b""")
    )

    private val PAST_TENSE_PATTERNS = listOf(
        Regex("""\bmaine\s+kal\b"""),
        Regex("""\bi\s+(?:already\s+)?(?:opened|called|sent|texted|turned|switched|set|deleted|checked|launched)\b"""),
        Regex("""\b(?:yesterday|last\s+night|earlier\s+today|pichle\s+din|kal\s+raat)\b"""),
        Regex("""\b(?:khola|bheja|kiya|chalaya|bajaya|lagaya|band\s+kiya)\s+tha\b"""),
        Regex("""\b(?:kholi|bheji|ki|chalayi)\s+thi\b"""),
        Regex("""\bwas\s+(?:opening|calling|sending|turning)\b""")
    )

    private val SINGLE_WORD_ACTION_ALLOWLIST = setOf(
        "mute", "unmute", "pause", "play", "next", "previous", "back", "home",
        "flashlight", "torch", "wifi", "wi-fi", "hotspot", "bluetooth", "silent", "vibrate", "dnd"
    )

    fun isEmergencyStop(raw: String): Boolean {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) return false
        if (normalized in EMERGENCY_STOP_EXACT) return true
        return EMERGENCY_STOP_PHRASES.any { it.containsMatchIn(normalized) }
    }

    fun classify(raw: String): IntentClassification {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return IntentClassification.FRAGMENT

        val normalized = normalize(trimmed)
        if (isEmergencyStop(normalized)) return IntentClassification.EMERGENCY_STOP

        // Negation MUST always win before question/action checks
        if (NEGATION_PATTERNS.any { it.containsMatchIn(normalized) }) {
            return IntentClassification.NEGATED
        }

        // Capability or meta questions
        if (QUESTION_PATTERNS.any { it.containsMatchIn(normalized) }) {
            return IntentClassification.QUESTION
        }
        if (trimmed.endsWith("?") && Regex("""\b(can|could|kya|how|what|why|when|where|possible|sakte|sakti)\b""").containsMatchIn(normalized)) {
            return IntentClassification.QUESTION
        }

        // Past-tense narration
        if (PAST_TENSE_PATTERNS.any { it.containsMatchIn(normalized) }) {
            return IntentClassification.PAST_TENSE
        }

        // Drop noisy 1-word fragments (unless exact allowlisted control keyword)
        val tokens = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.size == 1 && tokens[0] !in SINGLE_WORD_ACTION_ALLOWLIST) {
            return IntentClassification.FRAGMENT
        }

        return IntentClassification.ACTIONABLE
    }

    fun isSafeToExecuteShortcut(raw: String): Boolean =
        classify(raw) == IntentClassification.ACTIONABLE

    private fun normalize(raw: String): String =
        raw.trim()
            .lowercase(Locale.US)
            .replace("'", "")
            .replace("’", "")
            .replace(Regex("""[.!,;:"()\[\]{}]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
}
