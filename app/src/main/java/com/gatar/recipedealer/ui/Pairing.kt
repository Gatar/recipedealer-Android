package com.gatar.recipedealer.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.PairingCode
import com.gatar.recipedealer.api.PairingCodes
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/**
 * Google code scanner (ML Kit, through Play services: no camera permission). [onCode] gets the pairing code of a
 * RecipeDealer QR code, [onError] a Polish text (not our code, scanner unavailable); cancelling calls neither.
 */
fun scanPairingCode(context: Context, onCode: (String) -> Unit, onError: (String) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    GmsBarcodeScanning.getClient(context, options).startScan()
        .addOnSuccessListener { barcode ->
            PairingCodes.fromScan(barcode.rawValue)?.let(onCode) ?: onError(context.getString(R.string.pair_scan_not_ours))
        }
        .addOnFailureListener { e -> onError(context.getString(R.string.pair_scan_failed, e.message ?: e.javaClass.simpleName)) }
}

/** A black-on-white QR code of [text], [size] px square (zxing; the margin is one module). */
fun qrCode(text: String, size: Int = 512): ImageBitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) BLACK else WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private const val BLACK = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

/**
 * "Dodaj urządzenie lub domownika": the pairing code as a QR code, as text to type and with the share sheet; the
 * warning that the code opens all the household's recipes stands next to it and in the shared text (plan §5).
 */
@Composable
fun PairingCodeDialog(code: PairingCode, householdName: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val display = PairingCodes.display(code.code)
    val expires = code.expiresAt?.let(::formatInstant) ?: "?"
    val qr = remember(code.url, code.code) { qrCode(code.url ?: code.code) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.pair_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(qr, contentDescription = stringResource(R.string.pair_qr), filterQuality = FilterQuality.None,
                    modifier = Modifier.size(240.dp))
                Text(display, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
                Text(stringResource(R.string.pair_how, expires), style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.pair_warning), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                share(context, resources.getString(R.string.pair_share_text, householdName, display, code.url ?: "", expires))
            }) { Text(stringResource(R.string.share)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
}

fun share(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
