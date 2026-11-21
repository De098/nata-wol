package io.github.de098.encendido

import android.content.Context
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Apagado por SSH. La app tiene su propia llave (ECDSA P-256, creada en el móvil la primera vez y guardada en la
 * carpeta privada de la app); la parte pública se pone en el ~/.ssh/authorized_keys de cada ordenador.
 * La llave del ordenador se apunta la primera vez (como hace ssh) y, si un día cambia, no se manda nada.
 */
object Ssh {
    private const val COMENTARIO = "Encendido"

    /** Resultado del apagado, con la clave que la página traduce. */
    enum class Resultado(val clave: String) {
        OK("ok"), NO_RESPONDE("no_responde"), LLAVE_NO("llave_no"), LLAVE_CAMBIADA("llave_cambiada"),
        SIN_PERMISO("sin_permiso"), SIN_USUARIO("sin_usuario"), ERROR("error")
    }

    private fun privada(c: Context) = File(c.filesDir, "llave")
    private fun publica(c: Context) = File(c.filesDir, "llave.pub")

    /** Crea la llave si aún no existe. */
    @Synchronized
    fun asegurarLlave(c: Context) {
        if (privada(c).exists() && publica(c).exists()) return
        val kp = KeyPair.genKeyPair(JSch(), KeyPair.ECDSA, 256)
        val prv = ByteArrayOutputStream().also { kp.writePrivateKey(it) }.toByteArray()
        val pub = ByteArrayOutputStream().also { kp.writePublicKey(it, COMENTARIO) }.toByteArray()
        kp.dispose()
        // primero en temporales y luego se renombran: así nunca queda una llave a medias
        val tp = File(c.filesDir, "llave.tmp").apply { writeBytes(prv) }
        val tu = File(c.filesDir, "llave.pub.tmp").apply { writeBytes(pub) }
        tp.renameTo(privada(c)); tu.renameTo(publica(c))
    }

    /** Línea pública, tal cual va en authorized_keys: «ecdsa-sha2-nistp256 AAAA… Encendido». */
    fun llavePublica(c: Context): String {
        asegurarLlave(c)
        return publica(c).readText().trim()
    }

    /** Crea una llave nueva (la anterior deja de valer en los ordenadores). */
    @Synchronized
    fun nuevaLlave(c: Context) {
        privada(c).delete(); publica(c).delete()
        asegurarLlave(c)
    }

    fun apagar(c: Context, e: Equipo): Pair<Resultado, String> {
        if (e.usuario.isBlank() || e.host.isBlank()) return Resultado.SIN_USUARIO to ""
        asegurarLlave(c)
        val jsch = JSch()
        jsch.addIdentity(COMENTARIO, privada(c).readBytes(), publica(c).readBytes(), null)
        val s = jsch.getSession(e.usuario, e.host, e.puertoSsh)
        // la llave del ordenador la comprobamos nosotros abajo, antes de mandar la orden
        s.setConfig("StrictHostKeyChecking", "no")
        s.setConfig("PreferredAuthentications", "publickey")
        try {
            try { s.connect(8000) } catch (x: JSchException) {
                val m = (x.message ?: "").lowercase()
                return when {
                    "auth" in m -> Resultado.LLAVE_NO to ""
                    "timeout" in m || "timed out" in m || x.cause is java.net.ConnectException ||
                        x.cause is java.net.SocketTimeoutException || x.cause is java.net.UnknownHostException ||
                        x.cause is java.net.NoRouteToHostException -> Resultado.NO_RESPONDE to ""
                    else -> Resultado.ERROR to (x.message ?: "")
                }
            }
            val huella = s.hostKey.getFingerPrint(jsch)
            val antes = Equipos.huella(c, e.id)
            if (antes != null && antes != huella) return Resultado.LLAVE_CAMBIADA to huella
            if (antes == null) Equipos.guardarHuella(c, e.id, huella)

            val ch = s.openChannel("exec") as ChannelExec
            ch.setCommand(e.orden)
            val err = ByteArrayOutputStream()
            ch.setErrStream(err, true)
            ch.inputStream   // abre la salida (si no, algunos servidores esperan)
            ch.connect(5000)
            // poweroff corta la conexión enseguida: esperamos como mucho 6 s a que acabe la orden
            val fin = System.currentTimeMillis() + 6000
            while (!ch.isClosed && s.isConnected && System.currentTimeMillis() < fin) Thread.sleep(100)
            val codigo = ch.exitStatus
            ch.disconnect()
            val texto = err.toString().trim()
            return when {
                codigo == 0 || codigo == -1 -> Resultado.OK to ""    // −1: se cortó porque ya se estaba apagando
                "password" in texto.lowercase() || "contraseña" in texto.lowercase() ||
                    "interactive authentication" in texto.lowercase() -> Resultado.SIN_PERMISO to texto
                else -> Resultado.ERROR to texto.ifBlank { "código $codigo" }
            }
        } catch (x: Exception) {
            return Resultado.ERROR to (x.message ?: x.javaClass.simpleName)
        } finally {
            try { s.disconnect() } catch (_: Exception) {}
        }
    }
}
