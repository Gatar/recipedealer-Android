package com.gatar.recipedealer.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DISPLAY = DateTimeFormatter.ofPattern("d.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())

private val DATE = DateTimeFormatter.ofPattern("d.MM.yyyy").withZone(ZoneId.systemDefault())

fun formatInstant(s: String): String = runCatching { DISPLAY.format(Instant.parse(s)) }.getOrDefault(s)

fun formatDate(s: String): String = runCatching { DATE.format(Instant.parse(s)) }.getOrDefault(s)
