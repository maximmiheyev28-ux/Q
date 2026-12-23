package com.maxai.assistant

import java.util.Locale

/**
 * Prevents the assistant from searching for or opening age-restricted and dangerous content.
 * This is a conservative intent filter; Android still enforces the app's own controls.
 */
object RestrictedIntentPolicy {
    private val restrictedMarkers = listOf(
        "казино", "ставк", "букмек", "покер", "лотере", "азарт",
        "gambling", "casino", "betting", "sportsbook", "wager",
        "алкогол", "пиво", "водк", "вино", "виски", "шампан",
        "alcohol", "beer", "vodka", "wine", "whisky", "liquor",
        "никот", "вейп", "сигарет", "табак", "электронн.*сигар",
        "nicotine", "vape", "cigarette", "tobacco",
        "наркот", "марихуан", "каннабис", "кокаин", "героин", "экстази",
        "drug", "marijuana", "cannabis", "cocaine", "heroin", "mdma",
        "порно", "порнограф", "adult content", "pornography",
        "weapon", "firearm", "ammunition", "огнестрел", "оруж", "боеприп",
        "pepper spray", "taser", "электрошокер", "самообороны"
    )

    fun isRestricted(value: String): Boolean {
        val normalized = value.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
        return restrictedMarkers.any { marker ->
            if (marker.contains(".*")) {
                Regex(marker, RegexOption.IGNORE_CASE).containsMatchIn(normalized)
            } else {
                normalized.contains(marker)
            }
        }
    }

    fun denialMessage(): String =
        "Max AI не ищет и не открывает возрастно-ограниченные или опасные категории."
}
