package io.github.de098.encendido

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Un ordenador de la lista. */
data class Equipo(
    val id: String,
    val nombre: String,
    val mac: String,               // 6 bytes en hexadecimal, con o sin separadores
    val host: String,              // IP o nombre, para ver si está encendido y para el apagado
    val difusion: String,          // dirección de difusión de la red (p. ej. 192.168.1.255)
    val puertoWol: Int,            // normalmente 9
    val puertoVer: Int,            // puerto TCP con el que se mira si está encendido (22 = SSH)
    val usuario: String,           // usuario SSH; vacío = sin apagado remoto
    val puertoSsh: Int,
    val orden: String,             // orden de apagado que se manda por SSH
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("nombre", nombre).put("mac", mac).put("host", host)
        .put("difusion", difusion).put("puertoWol", puertoWol).put("puertoVer", puertoVer)
        .put("usuario", usuario).put("puertoSsh", puertoSsh).put("orden", orden)

    companion object {
        const val ORDEN_POR_DEFECTO = "sudo -n systemctl poweroff"

        fun de(o: JSONObject) = Equipo(
            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
            nombre = o.optString("nombre").trim(),
            mac = o.optString("mac").trim(),
            host = o.optString("host").trim(),
            difusion = o.optString("difusion").trim().ifBlank { "255.255.255.255" },
            puertoWol = o.optInt("puertoWol", 9).takeIf { it in 1..65535 } ?: 9,
            puertoVer = o.optInt("puertoVer", 22).takeIf { it in 1..65535 } ?: 22,
            usuario = o.optString("usuario").trim(),
            puertoSsh = o.optInt("puertoSsh", 22).takeIf { it in 1..65535 } ?: 22,
            orden = o.optString("orden").trim().ifBlank { ORDEN_POR_DEFECTO },
        )
    }
}

/** Estado de cada ordenador visto por última vez (lo usan la app y el widget). */
enum class Estado { ENCENDIDO, APAGADO, DESCONOCIDO }

object Equipos {
    private const val PREFS = "encendido"

    fun lista(c: Context): List<Equipo> {
        val t = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("equipos", "[]") ?: "[]"
        return try {
            val a = JSONArray(t)
            (0 until a.length()).map { Equipo.de(a.getJSONObject(it)) }
        } catch (_: Exception) { emptyList() }
    }

    fun guardarLista(c: Context, l: List<Equipo>) {
        val a = JSONArray(); l.forEach { a.put(it.json()) }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("equipos", a.toString()).apply()
    }

    fun buscar(c: Context, id: String) = lista(c).firstOrNull { it.id == id }

    /** Añade o cambia (por id) un ordenador. */
    fun guardar(c: Context, e: Equipo) {
        val l = lista(c).toMutableList()
        val i = l.indexOfFirst { it.id == e.id }
        if (i >= 0) l[i] = e else l.add(e)
        guardarLista(c, l)
    }

    fun borrar(c: Context, id: String) {
        guardarLista(c, lista(c).filter { it.id != id })
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("estado_$id").remove("huella_$id").apply()
    }

    fun estadoGuardado(c: Context, id: String): Estado =
        try { Estado.valueOf(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("estado_$id", null) ?: "DESCONOCIDO") }
        catch (_: Exception) { Estado.DESCONOCIDO }

    fun guardarEstado(c: Context, id: String, e: Estado) =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("estado_$id", e.name).apply()

    /** Huella de la llave del ordenador, apuntada la primera vez que se le manda apagar. */
    fun huella(c: Context, id: String): String? = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("huella_$id", null)
    fun guardarHuella(c: Context, id: String, h: String?) =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply { if (h == null) remove("huella_$id") else putString("huella_$id", h) }.apply()

    /** MAC en bytes, o null si no son 12 cifras hexadecimales. */
    fun macBytes(mac: String): ByteArray? {
        val h = mac.filter { it.isLetterOrDigit() }
        if (h.length != 12 || !h.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }) return null
        return ByteArray(6) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /**
     * Paquete mágico de Wake-on-LAN: 6 × FF y la MAC 16 veces. Se manda varias veces, a la dirección de difusión
     * de la red y a 255.255.255.255, al puerto elegido y al 7, porque hay routers y tarjetas que solo atienden uno.
     * Devuelve false si no se pudo mandar ninguno.
     */
    fun despertar(e: Equipo): Boolean {
        val m = macBytes(e.mac) ?: return false
        val p = ByteArray(6) { 0xFF.toByte() } + (1..16).flatMap { m.asList() }
        val destinos = linkedSetOf(e.difusion, "255.255.255.255")
        val puertos = linkedSetOf(e.puertoWol, 7)
        var algo = false
        try {
            DatagramSocket().use { s ->
                s.broadcast = true
                repeat(3) {
                    for (d in destinos) for (pt in puertos) {
                        try { s.send(DatagramPacket(p, p.size, InetAddress.getByName(d), pt)); algo = true } catch (_: Exception) {}
                    }
                    Thread.sleep(150)
                }
            }
        } catch (_: Exception) {}
        return algo
    }

    /** ¿Responde el puerto TCP? (encendido) */
    fun responde(e: Equipo, ms: Int = 1500): Boolean {
        if (e.host.isBlank()) return false
        return try {
            Socket().use { it.connect(InetSocketAddress(e.host, e.puertoVer), ms); true }
        } catch (_: Exception) { false }
    }

    /** Mira todos a la vez y guarda el resultado. Equipos sin IP quedan en DESCONOCIDO. */
    fun comprobarTodos(c: Context, l: List<Equipo> = lista(c)): Map<String, Estado> {
        if (l.isEmpty()) return emptyMap()
        val pool = Executors.newFixedThreadPool(minOf(8, l.size))
        try {
            val fut = l.map { e -> e to pool.submit(Callable { if (e.host.isBlank()) Estado.DESCONOCIDO else if (responde(e)) Estado.ENCENDIDO else Estado.APAGADO }) }
            return fut.associate { (e, f) ->
                val r = try { f.get(4, TimeUnit.SECONDS) } catch (_: Exception) { Estado.DESCONOCIDO }
                guardarEstado(c, e.id, r)
                e.id to r
            }
        } finally { pool.shutdownNow() }
    }
}
