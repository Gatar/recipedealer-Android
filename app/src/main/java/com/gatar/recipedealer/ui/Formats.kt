package com.gatar.recipedealer.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DISPLAY = DateTimeFormatter.ofPattern("d.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())

fun formatInstant(s: String): String = runCatching { DISPLAY.format(Instant.parse(s)) }.getOrDefault(s)
