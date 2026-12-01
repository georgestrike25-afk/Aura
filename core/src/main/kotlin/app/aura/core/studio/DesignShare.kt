package app.aura.core.studio

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/** Obra de Signature de la que salió un diseño: con esto, otro teléfono baja la misma imagen. */
@Serializable
data class SignatureSource(
    val base: String,
    val workId: String,
    val title: String,
    val image: String,
    val thumb: String,
    val mask: String? = null,
)

/** Lo que viaja en un código QR: el diseño, el encuadre, la atmósfera y la obra de Signature. */
@Serializable
data class SharedDesign(
    val v: Int = 1,
    val name: String,
    val source: SignatureSource? = null,
    val design: ClockDesign = ClockDesign(),
    val frame: PhotoFrame = PhotoFrame(),
    val atmosphere: Atmosphere = Atmosphere(),
)

/**
 * Compartir diseños de Studio de teléfono a teléfono, sin servidores:
 * `AURA1:` + JSON comprimido en base64url. Entra en un QR y se puede mandar como texto.
 */
object DesignShare {
    const val PREFIX = "AURA1:"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val pattern = Regex("""AURA1:[A-Za-z0-9_-]+""")

    fun of(project: StudioProject): SharedDesign? {
        val source = project.source ?: return null
        return SharedDesign(name = project.name, source = source, design = project.design, frame = project.frame, atmosphere = project.atmosphere)
    }

    fun encode(shared: SharedDesign): String {
        val bytes = json.encodeToString(shared).toByteArray(Charsets.UTF_8)
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true).apply { setInput(bytes); finish() }
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    /** Busca un código en cualquier texto (un mensaje de WhatsApp, un enlace, el QR) y lo lee. */
    fun decode(text: String?): SharedDesign? {
        val code = text?.let { pattern.find(it)?.value } ?: return null
        return runCatching {
            val data = Base64.getUrlDecoder().decode(code.removePrefix(PREFIX))
            val inflater = Inflater(true).apply { setInput(data) }
            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            var guard = 0
            while (!inflater.finished() && guard++ < 10_000) {
                val n = inflater.inflate(buf)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                out.write(buf, 0, n)
                check(out.size() < 512 * 1024) { "Código demasiado grande" }
            }
            inflater.end()
            json.decodeFromString<SharedDesign>(out.toString(Charsets.UTF_8.name()))
                .let { it.copy(design = it.design.normalized(), atmosphere = it.atmosphere.normalized()) }
        }.getOrNull()
    }

    /** Mensaje para mandar por WhatsApp, Telegram, etc. */
    fun message(shared: SharedDesign, code: String): String =
        "Te comparto un diseño de Aura: «${shared.name}».\n" +
            "Abrilo con Aura › Studio › Recibir diseño (copiá este mensaje o escaneá el QR).\n\n$code"
}
