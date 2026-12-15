package com.gatar.recipedealer.crash

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Kinds of `POST /v1/diagnostics/crash-reports`. */
object CrashKinds {
    const val CRASH = "crash"
    const val ANR = "anr"
    const val NATIVE_CRASH = "native_crash"
    const val LOW_MEMORY = "low_memory"
}

/** A capture in progress when the app crashed (docs/crash-reporting.md §2, `context.captures`). */
@Serializable
data class CrashCapture(
    val captureId: String? = null,
    val sourceType: String? = null,
    val sourceUrl: String? = null,
    val sourceMimeType: String? = null,
    val sourceSize: Long? = null,
    val stage: String? = null,
)

/** The app's state when it crashed: the screen (route template, no ids), an open recipe, captures in progress. */
@Serializable
data class CrashContextData(
    val screen: String? = null,
    val recipeId: String? = null,
    val captures: List<CrashCapture>? = null,
)

/** The request body; nulls are left out (`CrashJson`). */
@Serializable
data class CrashReportBody(
    val kind: String,
    val occurredAt: String,
    val appVersion: String,
    val versionCode: Int,
    val buildType: String,
    val androidSdk: Int,
    val deviceManufacturer: String,
    val deviceModel: String,
    val appLanguage: String? = null,
    val foreground: Boolean? = null,
    val thread: String? = null,
    val exceptionClass: String? = null,
    val stackTrace: String? = null,
    val anrTrace: String? = null,
    val nativeTombstone: String? = null,
    val exitDescription: String? = null,
    val context: CrashContextData? = null,
)

/**
 * A report waiting on the phone: the environment whose server it goes to, the process it came from (to skip the same
 * crash in `ApplicationExitInfo`), whether it may open the consent dialog (a low-memory kill may not) and whether the
 * user approved it with "Tylko tym razem".
 */
@Serializable
data class StoredCrash(
    val environment: String,
    val pid: Int,
    val askable: Boolean = true,
    val approved: Boolean = false,
    val report: CrashReportBody,
)

val CrashJson = Json {
    explicitNulls = false
    encodeDefaults = true
    ignoreUnknownKeys = true
}
