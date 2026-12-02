package app.aura.studio.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.aura.R
import app.aura.core.studio.DesignShare
import app.aura.core.studio.SharedDesign
import app.aura.studio.share.Incoming
import app.aura.ui.theme.Aura
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** QR en blanco y negro (corrección media, para que se lea bien aunque el código sea largo). */
internal fun qrBitmap(text: String, size: Int): Bitmap {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1)
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val px = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) 0xFF1B1F24.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
}

private fun copy(context: Context, label: String, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
}

@Composable
private fun ShareOption(icon: Int, title: String, detail: String, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, tint = if (enabled) Aura.tokens.accent else Aura.tokens.mutedText)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) MaterialTheme.colorScheme.onSurface else Aura.tokens.mutedText)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
            }
        }
    }
}

/** Hoja «Compartir diseño»: código QR (obras de Signature) o archivo .aura (cualquier foto). */
@Composable
internal fun ShareDesignDialog(vm: StudioViewModel, project: app.aura.core.studio.StudioProject? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val code = remember { if (project != null) vm.shareCode(project) else vm.shareCode() }
    var showQr by remember { mutableStateOf(false) }
    // «Guardar el archivo .aura»: elegís la carpeta (en BlueStacks, una compartida con Windows) para
    // publicarlo después en Signature desde la PC.
    val target = project ?: vm.current
    val saver = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        // El diálogo se cierra recién acá: si se cerraba antes, la respuesta del selector se perdía y el
        // archivo quedaba creado pero vacío (0 bytes).
        if (uri != null && target != null) vm.saveShareFile(target, uri)
        onDismiss()
    }
    if (showQr && code != null) {
        QrCodeDialog(code.first, code.second, onDismiss)
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compartir diseño") },
        text = {
            Column {
                Text("Va directo de tu teléfono al de la otra persona. No pasa por ningún servidor.",
                    style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText, modifier = Modifier.padding(bottom = 8.dp))
                ShareOption(
                    R.drawable.ic_ui_qr, "Código QR",
                    if (code != null) "Para obras de Signature. Pesa muy poco: se escanea o se manda como mensaje."
                    else "Solo para diseños hechos con una obra de Signature.",
                    enabled = code != null,
                ) { showQr = true }
                ShareOption(R.drawable.ic_ui_file, "Archivo .aura", "Diseño + foto + recorte. Sirve también con tus fotos. Por WhatsApp, Drive…") {
                    vm.exportShareFile(project ?: vm.current) { uri ->
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "application/octet-stream"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(send, "Compartir diseño"))
                    }
                    onDismiss()
                }
                ShareOption(R.drawable.ic_ui_file, "Guardar el archivo .aura", "En una carpeta del teléfono (o de BlueStacks), para publicarlo en Signature desde la PC.") {
                    val name = (target?.name ?: "Diseño").replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifBlank { "Diseño" }.take(60)
                    saver.launch("$name.aura")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun QrCodeDialog(shared: SharedDesign, code: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // El QR lleva un enlace aura://: la cámara del teléfono ofrece abrirlo directo en Aura.
    val qr = remember(code) { qrBitmap("aura://diseno/" + code, 720).asImageBitmap() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Código del diseño", style = MaterialTheme.typography.titleLarge)
                Text("«${shared.name}» · ${shared.source?.title.orEmpty()}", style = MaterialTheme.typography.bodySmall,
                    color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
                Box(Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White).padding(10.dp)) {
                    Image(qr, contentDescription = "Código QR del diseño", modifier = Modifier.size(240.dp))
                }
                Text("Escaneá con la cámara del otro teléfono o con Aura › Studio › Recibir diseño", style = MaterialTheme.typography.bodySmall,
                    color = Aura.tokens.mutedText, modifier = Modifier.padding(top = 8.dp, bottom = 14.dp))
                Button(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, DesignShare.message(shared, code))
                        }
                        context.startActivity(Intent.createChooser(send, "Enviar diseño"))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Enviar como mensaje…") }
                OutlinedButton(onClick = { copy(context, "Diseño de Aura", DesignShare.message(shared, code)) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Copiar código")
                }
                TextButton(onClick = onDismiss) { Text("Cerrar") }
            }
        }
    }
}

/** «Recibir diseño»: escanear un QR, pegar un código copiado o abrir un archivo .aura. */
@Composable
internal fun ReceiveDesignDialog(vm: StudioViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { vm.receive(Incoming.File(it)) }
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recibir diseño") },
        text = {
            Column {
                ShareOption(R.drawable.ic_ui_qr, "Escanear código QR", "Con la cámara, sin dar permisos a Aura.") {
                    runCatching {
                        com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(context).startScan()
                            .addOnSuccessListener { code -> code.rawValue?.let { vm.receive(Incoming.Code(it)) } }
                            .addOnFailureListener { vm.notify("No se pudo abrir el escáner. Probá pegando el código.") }
                    }
                    onDismiss()
                }
                ShareOption(R.drawable.ic_ui_add, "Pegar código", "Copiá el mensaje que te mandaron y tocá acá.") {
                    val text = context.getSystemService(ClipboardManager::class.java).primaryClip
                        ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (text != null && DesignShare.decode(text) != null) vm.receive(Incoming.Code(text))
                    else vm.notify("No hay un código de Aura copiado.")
                    onDismiss()
                }
                ShareOption(R.drawable.ic_ui_file, "Abrir archivo .aura", "El que te llegó por WhatsApp, Drive, correo…") {
                    file.launch(arrayOf("*/*"))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** «Diseño recibido»: vista previa y «Abrir en Studio». */
@Composable
internal fun ReceivedDesignDialog(vm: StudioViewModel, onOpen: (String) -> Unit) {
    val received by vm.received.collectAsStateWithLifecycle()
    val r = received ?: return
    AlertDialog(
        onDismissRequest = vm::dismissReceived,
        title = { Text("Diseño recibido") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text("«${r.name}» · compartido con Aura", style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
                r.preview?.let {
                    Image(it, contentDescription = r.name, contentScale = ContentScale.Crop,
                        modifier = Modifier.padding(vertical = 12.dp).width(150.dp).height(325.dp).clip(RoundedCornerShape(16.dp)))
                }
                Text("Se agrega a tus diseños de Studio. Podés cambiar todo después.", style = MaterialTheme.typography.bodySmall, color = Aura.tokens.mutedText)
            }
        },
        confirmButton = {
            Button(onClick = { vm.acceptReceived(onOpen) },
                colors = ButtonDefaults.buttonColors(containerColor = Aura.tokens.accent, contentColor = Aura.tokens.onAccent)) { Text("Abrir en Studio") }
        },
        dismissButton = { TextButton(onClick = vm::dismissReceived) { Text("Cancelar") } },
    )
}

/** Lee lo que dejó MainActivity en el buzón (enlace, texto o archivo que abrió Aura). */
@Composable
internal fun ShareInboxEffect(vm: StudioViewModel) {
    val incoming by app.aura.studio.share.ShareInbox.incoming.collectAsStateWithLifecycle()
    LaunchedEffect(incoming) {
        incoming?.let { vm.receive(it); app.aura.studio.share.ShareInbox.consume() }
    }
}

/** Al abrir Studio: si copiaste un mensaje con un diseño de Aura, aparece «Diseño recibido» sin buscar nada. */
@Composable
internal fun ClipboardShareEffect(vm: StudioViewModel) {
    val context = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            kotlinx.coroutines.delay(400) // con la ventana enfocada (Android solo deja leer el portapapeles así)
            val text = runCatching {
                context.getSystemService(ClipboardManager::class.java).primaryClip
                    ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
            }.getOrNull()
            vm.checkClipboard(text)
        }
    }
}
