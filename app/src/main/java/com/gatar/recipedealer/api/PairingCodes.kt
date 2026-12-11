package com.gatar.recipedealer.api

/**
 * Pairing codes (`POST /v1/household/pairing-codes`): 10 characters without 0/O/1/I/L, shown as `ABCDE-FGHJK`; the QR
 * code holds `https://recipedealer.com/j#ABCDEFGHJK` (the code in the fragment). The server ignores case, spaces and
 * dashes, so a typed code is sent as typed.
 */
object PairingCodes {
    const val LENGTH = 10

    /** The code in a scanned QR text (the `/j#…` link or the bare code); null when it is not one of ours. */
    fun fromScan(raw: String?): String? {
        val text = raw?.trim() ?: return null
        val candidate = when {
            text.contains("#") -> {
                if (!text.substringBefore('#').trimEnd('/').endsWith("/j")) return null
                text.substringAfter('#')
            }
            text.contains("://") -> return null
            else -> text
        }
        val code = candidate.filter { it.isLetterOrDigit() }.uppercase()
        return code.takeIf { it.length == LENGTH && it.all { c -> c in ALPHABET } }
    }

    /** `ABCDEFGHJK` → `ABCDE-FGHJK`. */
    fun display(code: String): String {
        val c = code.filter { it.isLetterOrDigit() }.uppercase()
        return if (c.length == LENGTH) c.take(5) + "-" + c.drop(5) else code
    }

    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
}
