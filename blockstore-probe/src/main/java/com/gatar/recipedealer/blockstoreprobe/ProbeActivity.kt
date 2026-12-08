package com.gatar.recipedealer.blockstoreprobe

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.gms.auth.blockstore.Blockstore
import com.google.android.gms.auth.blockstore.DeleteBytesRequest
import com.google.android.gms.auth.blockstore.RetrieveBytesRequest
import com.google.android.gms.auth.blockstore.StoreBytesData
import java.time.Instant

/**
 * Three buttons: "Zapisz" stores two entries, `probe-cloud` (cloud backup when end-to-end encryption is available)
 * and `probe-local` (never backed up to the cloud), each with this device's ANDROID_ID, model and time;
 * "Odczytaj" lists every entry Block Store gives back (also at start); "Usuń" deletes them. Everything is also
 * logged under the tag `BlockStoreProbe` (`adb logcat -s BlockStoreProbe`).
 */
class ProbeActivity : Activity() {
    private val client by lazy { Blockstore.getClient(this) }
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        output = TextView(this).apply { setTextIsSelectable(true); textSize = 15f }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 400, 48, 48)
            addView(button("Zapisz") { store() })
            addView(button("Odczytaj") { read() })
            addView(button("Usuń") { delete() })
            addView(output)
        }
        setContentView(ScrollView(this).apply { addView(column) })
        read()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    @SuppressLint("HardwareIds")
    private fun androidId() = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)

    private fun value() = "androidId=${androidId()};model=${Build.MODEL};written=${Instant.now()}"

    private fun store() {
        client.isEndToEndEncryptionAvailable.addOnCompleteListener { e2ee ->
            val cloud = e2ee.isSuccessful && e2ee.result == true
            val entries = listOf(
                StoreBytesData.Builder().setKey(CLOUD).setBytes(value().toByteArray()).setShouldBackupToCloud(cloud).build(),
                StoreBytesData.Builder().setKey(LOCAL).setBytes(value().toByteArray()).setShouldBackupToCloud(false).build(),
            )
            report("E2EE available: $cloud (${e2ee.exception?.message ?: "ok"}); storing ${entries.size} entries")
            entries.forEach { data ->
                client.storeBytes(data).addOnCompleteListener { t ->
                    report("store ${data.key}: " + if (t.isSuccessful) "ok (${t.result} bytes)" else "failed: ${t.exception}")
                }
            }
        }
    }

    private fun read() {
        val request = RetrieveBytesRequest.Builder().setRetrieveAll(true).build()
        client.retrieveBytes(request).addOnCompleteListener { t ->
            if (!t.isSuccessful) {
                report("read failed: ${t.exception}")
                return@addOnCompleteListener
            }
            val entries = t.result.blockstoreDataMap
            report("this device: androidId=${androidId()}; model=${Build.MODEL}; entries: ${entries.size}" +
                entries.entries.sortedBy { it.key }.joinToString("") { (key, data) ->
                    "\n  $key = ${String(data.bytes)}"
                })
        }
    }

    private fun delete() {
        client.deleteBytes(DeleteBytesRequest.Builder().setDeleteAll(true).build()).addOnCompleteListener { t ->
            report("delete: " + if (t.isSuccessful) "ok (${t.result})" else "failed: ${t.exception}")
        }
    }

    private fun report(line: String) {
        Log.i(TAG, line)
        output.text = "${Instant.now()}  $line\n\n${output.text}"
    }

    private companion object {
        const val TAG = "BlockStoreProbe"
        const val CLOUD = "probe-cloud"
        const val LOCAL = "probe-local"
    }
}
