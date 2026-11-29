package app.aura.studio.share

import android.content.Intent
import android.net.Uri
import app.aura.core.studio.DesignShare
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Lo que llegó de otra persona: un código (texto, enlace o QR) o un archivo .aura. */
sealed interface Incoming {
    data class Code(val text: String) : Incoming
    data class File(val uri: Uri) : Incoming
}

/** Buzón de diseños recibidos: MainActivity lo llena con lo que abre Aura y Studio lo muestra. */
object ShareInbox {
    private val _incoming = MutableStateFlow<Incoming?>(null)
    val incoming: StateFlow<Incoming?> = _incoming.asStateFlow()

    fun offer(item: Incoming) { _incoming.value = item }
    fun consume() { _incoming.value = null }

    /** Lee un Intent (enlace aura://, texto compartido o archivo). Devuelve true si traía un diseño. */
    fun handle(intent: Intent?): Boolean {
        intent ?: return false
        val data = intent.data
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                if (data == null) return false
                if (data.scheme == "aura") {
                    offer(Incoming.Code(data.toString()))
                    return DesignShare.decode(data.toString()) != null
                }
                offer(Incoming.File(data))
                return true
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (text != null && DesignShare.decode(text) != null) {
                    offer(Incoming.Code(text))
                    return true
                }
                @Suppress("DEPRECATION")
                val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return false
                offer(Incoming.File(stream))
                return true
            }
        }
        return false
    }
}
