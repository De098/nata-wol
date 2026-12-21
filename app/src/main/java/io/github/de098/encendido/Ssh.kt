package io.github.de098.encendido

import android.content.Context
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Apagado por SSH (y encendido a través de un puente). La app tiene su propia llave (ECDSA P-256, creada en el móvil la primera vez y guardada en la
 * carpeta privada de la app); la parte pública se pone en el ~/.ssh/authorized_keys de cada ordenador.
 * La llave del ordenador se apunta la primera vez (como hace ssh) y, si un día cambia, no se manda nada.
 */
object Ssh {
    private const val COMENTARIO = "Encendido"

    /** Resultado del apagado, con la clave que la página traduce. */
    enum class Resultado(val clave: String) {
        OK("ok"), NO_RESPONDE("no_responde"), LLAVE_NO("llave_no"), LLAVE_CAMBIADA("llave_cambiada"),
        SIN_PERMISO("sin_permiso"), SIN_USUARIO("sin_usuario"), NO_PREPARADO("no_preparado"), ERROR("error")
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

    /**
     * Con esto se prueba la siguiente dirección: no contesta, o contesta otro aparato (en otra wifi, la IP de casa puede ser
     * de otro) y no se ha mandado ninguna orden.
     */
    private val OTRO_SITIO = setOf(Resultado.NO_RESPONDE, Resultado.LLAVE_NO, Resultado.LLAVE_CAMBIADA)

    /**
     * Apaga, reinicia o suspende (que = "apagar", "reiniciar" o "suspender"): prueba la dirección de casa y, si no
     * contesta, la de fuera (Tailscale). Con la orden nueva (masOrdenes) se manda la palabra y el ordenador elige;
     * con la de antes solo se puede apagar, porque cualquier cosa que se mande lo apaga.
     */
    fun apagar(c: Context, e: Equipo, que: String = "apagar"): Pair<Resultado, String> {
        if (e.usuario.isBlank() || e.hosts().isEmpty()) return Resultado.SIN_USUARIO to ""
        val orden = when {
            e.masOrdenes && que in setOf("apagar", "reiniciar", "suspender") -> que
            que != "apagar" -> return Resultado.NO_PREPARADO to ""
            e.sistema == "win" -> Equipo.ORDEN_WINDOWS
            else -> e.orden
        }
        var r: Pair<Resultado, String> = Resultado.NO_RESPONDE to ""
        for (h in e.hosts()) {
            // apagando (o reiniciando, o suspendiendo), el corte de la conexión es normal: −1 también vale
            val x = ejecutar(c, e.usuario, h, e.puertoSsh, orden, "huella_${e.id}", 6000, true)
            if (r.first == Resultado.NO_RESPONDE || x.first !in OTRO_SITIO) r = x      // se cuenta el primer fallo que diga algo
            if (x.first !in OTRO_SITIO) break
        }
        return r
    }

    /** Lo que cuenta el ordenador de sí mismo (0.5): tiempo encendido (s), uso de CPU (%) y temperatura (°C). Lo que falte, null. */
    data class Info(val uptime: Long?, val cpu: Int?, val temp: Int?)

    /**
     * Pide el estado del ordenador con la palabra «estado». SOLO si tiene la orden de esta versión (conEstado) y usuario:
     * con una orden anterior, cualquier palabra lo APAGA. Si no, devuelve null sin conectar con nada.
     */
    fun estado(c: Context, e: Equipo): Info? {
        if (!e.conEstado || e.usuario.isBlank() || e.hosts().isEmpty()) return null
        for (h in e.hosts()) {
            val salida = StringBuilder()
            val (r, _) = ejecutar(c, e.usuario, h, e.puertoSsh, "estado", "huella_${e.id}", 5000, false, 5000, salida)
            if (r == Resultado.OK) return parsearEstado(salida.toString())
            if (r !in OTRO_SITIO) return null
        }
        return null
    }

    /** Líneas clave=valor: uptime, cpu1 y cpu2 (dos lecturas de /proc/stat), cpu (Windows) y temp (miligrados o grados). */
    internal fun parsearEstado(t: String): Info {
        val m = t.lines().mapNotNull { l -> l.trim().takeIf { "=" in it }?.let { it.substringBefore('=').trim() to it.substringAfter('=').trim() } }.toMap()
        val up = m["uptime"]?.toDoubleOrNull()?.toLong()?.takeIf { it >= 0 }
        // /proc/stat: «cpu user nice system idle iowait irq softirq steal …»; ocioso = idle + iowait, total = los 8 primeros
        fun lectura(s: String?): Pair<Long, Long>? {
            val n = s?.trim()?.split(Regex("\\s+"))?.drop(1)?.mapNotNull { it.toLongOrNull() } ?: return null
            if (n.size < 5) return null
            return n.take(8).sum() to (n[3] + n[4])
        }
        val a = lectura(m["cpu1"]); val b = lectura(m["cpu2"])
        val cpu = if (a != null && b != null && b.first > a.first)
            Math.round(100.0 * (1.0 - (b.second - a.second).toDouble() / (b.first - a.first))).toInt().coerceIn(0, 100)
        else m["cpu"]?.toDoubleOrNull()?.let { Math.round(it).toInt().coerceIn(0, 100) }
        val tv = m["temp"]?.toDoubleOrNull()
        val temp = tv?.let { Math.round(if (it < 200) it else it / 1000.0).toInt() }?.takeIf { it in -20..150 }
        return Info(up, cpu, temp)
    }

    /**
     * «Probar» del formulario: entra en el ordenador con la llave del móvil y sale SIN mandar ninguna orden (con la
     * llave preparada, cualquier orden lo apagaría). Dice si contesta, si acepta la llave o si la suya ha cambiado.
     */
    fun probarPc(c: Context, e: Equipo): Pair<Resultado, String> {
        if (e.usuario.isBlank() || e.hosts().isEmpty()) return Resultado.SIN_USUARIO to ""
        var r: Pair<Resultado, String> = Resultado.NO_RESPONDE to ""
        for (h in e.hosts()) {
            val x = ejecutar(c, e.usuario, h, e.puertoSsh, null, "huella_${e.id}", 0, false, 6000)
            if (r.first == Resultado.NO_RESPONDE || x.first !in OTRO_SITIO) r = x      // se cuenta el primer fallo que diga algo
            if (x.first !in OTRO_SITIO) break
        }
        return r
    }

    /** Igual con el puente: entra y sale sin pedirle que lance la señal. */
    fun probarPuente(c: Context, e: Equipo): Pair<Resultado, String> {
        val (u, h, pt) = partirPuente(e.puente) ?: return Resultado.ERROR to "puente"
        return ejecutar(c, u, h, pt, null, "huellap_${e.id}", 0, false, 6000)
    }

    /** «[usuario@]equipo[:puerto]» → (usuario, equipo, puerto). Termux acepta cualquier usuario. */
    fun partirPuente(p: String): Triple<String, String, Int>? {
        var s = p.trim()
        if (s.isEmpty()) return null
        val usuario = if ('@' in s) s.substringBefore('@').also { s = s.substringAfter('@') } else "wol"
        var puerto = 22
        if (s.count { it == ':' } == 1) {     // con más de un «:» sería IPv6 sin puerto
            puerto = s.substringAfter(':').toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            s = s.substringBefore(':')
        }
        if (s.isBlank() || usuario.isBlank()) return null
        return Triple(usuario, s, puerto)
    }

    /**
     * Pide al puente (equipo siempre encendido en casa) que lance la señal: «despertar MAC difusión».
     * En el puente, la llave del móvil va con command= apuntando a un programita que lee SSH_ORIGINAL_COMMAND.
     */
    fun despertarPorPuente(c: Context, e: Equipo): Pair<Resultado, String> {
        val (u, h, pt) = partirPuente(e.puente) ?: return Resultado.ERROR to "puente"
        val mac = Equipos.macBytes(e.mac)?.joinToString(":") { "%02X".format(it) } ?: return Resultado.ERROR to "mac"
        val dif = e.difusion.filter { it.isDigit() || it == '.' }.ifBlank { "255.255.255.255" }
        return ejecutar(c, u, h, pt, "despertar $mac $dif", "huellap_${e.id}", 3000, false, 6000)   // corto: el widget tiene unos 10 s
    }

    /** orden = null: solo entra (comprueba la llave) y sale. Con salida, además se recoge lo que escribe la orden. */
    private fun ejecutar(c: Context, usuario: String, host: String, puerto: Int, orden: String?, claveHuella: String,
                         esperaMs: Long, corteVale: Boolean, conectarMs: Int = 8000, salida: StringBuilder? = null): Pair<Resultado, String> {
        asegurarLlave(c)
        val jsch = JSch()
        jsch.addIdentity(COMENTARIO, privada(c).readBytes(), publica(c).readBytes(), null)
        val s = jsch.getSession(usuario, host, puerto)
        // la llave del otro equipo la comprobamos nosotros abajo, antes de mandar la orden
        s.setConfig("StrictHostKeyChecking", "no")
        s.setConfig("PreferredAuthentications", "publickey")
        try {
            try { s.connect(conectarMs) } catch (x: JSchException) {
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
            val antes = Equipos.huellaClave(c, claveHuella)
            if (antes != null && antes != huella) return Resultado.LLAVE_CAMBIADA to huella
            if (antes == null) Equipos.guardarHuellaClave(c, claveHuella, huella)
            if (orden == null) return Resultado.OK to ""

            val ch = s.openChannel("exec") as ChannelExec
            ch.setCommand(orden)
            val err = ByteArrayOutputStream()
            ch.setErrStream(err, true)
            val ins = ch.inputStream   // abre la salida (si no, algunos servidores esperan)
            ch.connect(5000)
            val fin = System.currentTimeMillis() + esperaMs
            val buf = ByteArray(1024)
            val recogido = ByteArrayOutputStream()
            fun recoger() { while (salida != null && ins.available() > 0) { val n = ins.read(buf); if (n <= 0) break; recogido.write(buf, 0, n) } }
            while (!ch.isClosed && s.isConnected && System.currentTimeMillis() < fin) { recoger(); Thread.sleep(100) }
            recoger()
            salida?.append(recogido.toString())
            val codigo = ch.exitStatus
            ch.disconnect()
            val texto = err.toString().trim()
            return when {
                codigo == 0 || (codigo == -1 && corteVale) -> Resultado.OK to ""
                "password" in texto.lowercase() || "contraseña" in texto.lowercase() ||
                    "denied" in texto.lowercase() || "denegado" in texto.lowercase() ||   // Windows: «Acceso denegado»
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
