package com.gatar.recipedealer.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

// built per call: the app's language can change while the process runs (Settings → language)
private fun display() = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    .withLocale(Locale.getDefault()).withZone(ZoneId.systemDefault())

private fun date() = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    .withLocale(Locale.getDefault()).withZone(ZoneId.systemDefault())

fun formatInstant(s: String): String = runCatching { display().format(Instant.parse(s)) }.getOrDefault(s)

fun formatDate(s: String): String = runCatching { date().format(Instant.parse(s)) }.getOrDefault(s)
