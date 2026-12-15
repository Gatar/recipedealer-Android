package com.gatar.recipedealer.crash

import java.io.File
import java.util.UUID

/**
 * Reports waiting on the phone, one JSON file each in `files/crash-reports/` (shared by both environments; each file
 * names its own). At most [MAX_FILES] (the oldest go), none older than [MAX_AGE_MS].
 */
class CrashStore(private val dir: File, private val now: () -> Long = System::currentTimeMillis) {

    data class Entry(val file: File, val crash: StoredCrash)

    /** Written synchronously (also from the crash handler): a temporary file, then renamed. */
    fun write(crash: StoredCrash) {
        dir.mkdirs()
        val name = "${now()}-${crash.pid}-${UUID.randomUUID().toString().take(8)}.json"
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(CrashJson.encodeToString(StoredCrash.serializer(), crash))
        tmp.renameTo(File(dir, name))
        prune()
    }

    /** Oldest first; unreadable files are deleted. */
    fun all(): List<Entry> = files().mapNotNull { f ->
        runCatching { Entry(f, CrashJson.decodeFromString(StoredCrash.serializer(), f.readText())) }
            .getOrElse { f.delete(); null }
    }

    fun delete(entry: Entry) {
        entry.file.delete()
    }

    fun deleteAll() {
        dir.listFiles()?.forEach { it.delete() }
    }

    /** "Tylko tym razem": the reports waiting now may go; later ones ask again. */
    fun approveAll() {
        all().filter { !it.crash.approved }.forEach { e ->
            e.file.writeText(CrashJson.encodeToString(StoredCrash.serializer(), e.crash.copy(approved = true)))
        }
    }

    fun prune() {
        val files = files()
        val cutoff = now() - MAX_AGE_MS
        files.filter { created(it) < cutoff }.forEach { it.delete() }
        files.filter { created(it) >= cutoff }.dropLast(MAX_FILES).forEach { it.delete() }
        dir.listFiles { f -> f.name.endsWith(".tmp") && f.lastModified() < now() - 60_000 }?.forEach { it.delete() }
    }

    private fun files(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }?.sortedBy { created(it) }.orEmpty()

    private fun created(f: File) = f.name.substringBefore('-').toLongOrNull() ?: f.lastModified()

    companion object {
        const val MAX_FILES = 10
        const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    }
}
