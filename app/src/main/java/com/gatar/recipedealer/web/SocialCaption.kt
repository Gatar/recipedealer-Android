package com.gatar.recipedealer.web

/**
 * Instagram / Facebook posts and reels (2026-11-30): without a login the page body is an "open in the app" screen or a
 * cookie dialog over the player, but the post's caption – often the whole recipe – is in the page metadata
 * (`og:title`, `og:description`, `<title>`), wrapped in platform text. Pure Kotlin, unit-tested.
 */
object SocialCaption {
    private val HOSTS = listOf("instagram.com", "facebook.com", "fb.watch", "fb.com")

    /** Shorter texts are a page name or a teaser, not a caption worth reading. */
    private const val MIN_LENGTH = 40
    private const val MAX_TITLE = 80

    private val IG_TITLE = Regex("""^.{1,120}? on Instagram: ["“](.*)["”]\s*\.?$""", RegexOption.DOT_MATCHES_ALL)
    private val IG_DESCRIPTION = Regex("""^[\d.,\s]+[KkMm]? likes?, [\d.,\s]+[KkMm]? comments? - .{1,120}? (?:on|[–-]) [^:\n]{1,40}: ["“](.*)["”]\s*\.?$""",
        RegexOption.DOT_MATCHES_ALL)
    private val FB_COUNTS = Regex("""^[\d.,\s]+[KkMm]? (views|wyświetle\w*)\s*·\s*[\d.,\s]+[KkMm]? (reactions|reakcj\w*)\s*\|\s*""")
    private val FB_SUFFIX = Regex("""\s*\|\s*[^|\n]{1,100}\s*\|\s*Facebook\s*$""")
    private val FB_PAGE_SUFFIX = Regex("""\s*\|\s*[^|\n]{1,100}$""")
    private val FB_SUFFIX_SHORT =Regex("""\s*\|\s*Facebook\s*$""")

    fun isSocialPost(url: String?): Boolean {
        val host = url?.let { Regex("""^https?://([^/:?#]+)""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
            ?.lowercase() ?: return false
        return HOSTS.any { host == it || host.endsWith(".$it") }
    }

    /** The caption without the platform's wrapping ("X on Instagram: "…"", counts, "| Page | Facebook"). */
    fun clean(text: String?): String? {
        var t = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        IG_TITLE.find(t)?.let { t = it.groupValues[1] }
            ?: IG_DESCRIPTION.find(t)?.let { t = it.groupValues[1] }
        if (FB_COUNTS.containsMatchIn(t)) {
            // og:title "417K views · 997 reactions | <caption> | <page>"
            t = t.replace(FB_COUNTS, "").replace(FB_PAGE_SUFFIX, "")
        }
        t = t.replace(FB_SUFFIX, "").replace(FB_SUFFIX_SHORT, "")
        return t.trim().takeIf { it.isNotEmpty() }
    }

    /** The longest cleaned candidate (og:description is cut short on Facebook, the title is not). */
    fun best(candidates: List<String?>): String? =
        candidates.mapNotNull(::clean).maxByOrNull { it.length }?.takeIf { it.length >= MIN_LENGTH }

    private val BULLET = Regex("""(?m)^[ \t]*[-–—•*▪️✅🔸🔹]++[ \t]*(?=\S)""")

    /** Caption lines as the text heuristic expects them: "-4 small pitas" / "• 2 eggs" → "4 small pitas". */
    fun withoutBullets(caption: String): String = caption.replace(BULLET, "")

    private val URL_ONLY = Regex("""^(https?://|www\.)\S+$""", RegexOption.IGNORE_CASE)
    private val HASHTAG = Regex("""(^|\s)#[\p{L}\p{N}_]+""")

    /**
     * First line of the caption that is not a bare link, without hashtags and trailing emoji and punctuation
     * ("Arayes 🔥" → "Arayes", "Onion Pasta 🧅 #shorts #recipe" → "Onion Pasta").
     */
    fun title(caption: String): String? {
        val line = caption.lineSequence().map { it.replace(HASHTAG, " ").trim() }
            .firstOrNull { it.isNotEmpty() && !URL_ONLY.matches(it) && it.any(Char::isLetter) } ?: return null
        val end = line.indexOfLast { it.isLetterOrDigit() || it == ')' }
        if (end < 0) return null
        val t = line.substring(0, end + 1).trim()
        if (t.length <= MAX_TITLE) return t
        val cut = t.lastIndexOf(' ', MAX_TITLE).takeIf { it > MAX_TITLE / 2 } ?: MAX_TITLE
        return t.substring(0, cut).trimEnd() + "…"
    }
}
