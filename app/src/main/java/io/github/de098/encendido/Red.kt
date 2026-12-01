package io.github.de098.encendido

import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * «Buscar en la red» (0.5): recorre la red de la wifi (como mucho las 254 direcciones de alrededor del móvil) y
 * devuelve los aparatos que contestan, con nombre, IP y, si se puede, MAC.
 *
 * Desde Android 10 una app NO puede leer la tabla ARP (/proc/net/arp) ni `ip neigh`, así que la MAC sale de:
 *  1. la pregunta NetBIOS «¿quién eres?» (NBSTAT, puerto UDP 137): Windows contesta con su nombre y su MAC;
 *     Samba en Linux contesta con el nombre y casi siempre MAC 00:00:… (esa no vale);
 *  2. la tabla ARP / `ip neigh`, por si el móvil aún lo deja (algunos fabricantes o versiones): si falla, se ignora.
 * Nada se manda fuera de la red de casa.
 */
object Red {

    class Aparato(val ip: String) {
        @Volatile var nombre: String = ""
        @Volatile var mac: String = ""
        @Volatile var ssh = false
        @Volatile var vivo = false
        fun json(): JSONObject = JSONObject().put("ip", ip).put("nombre", nombre).put("mac", mac).put("ssh", ssh)
    }

    /** IPv4 del móvil en la wifi (o cable) y su prefijo; null si no está en una red local. */
    private fun redLocal(): Pair<Inet4Address, Int>? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual && !it.name.startsWith("rmnet") && !it.name.startsWith("tun") && !it.name.startsWith("ccmni") }
            // la wifi primero
            .sortedBy { if (it.name.startsWith("wlan")) 0 else if (it.name.startsWith("eth")) 1 else 2 }
            .flatMap { i -> i.interfaceAddresses.mapNotNull { a -> (a.address as? Inet4Address)?.let { it to a.networkPrefixLength.toInt() } } }
            .firstOrNull { (a, _) -> a.isSiteLocalAddress }
    } catch (_: Exception) { null }

    private fun aInt(a: InetAddress) = a.address.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xff) }
    private fun deInt(n: Int) = "${n ushr 24 and 0xff}.${n ushr 16 and 0xff}.${n ushr 8 and 0xff}.${n and 0xff}"

    /** Direcciones a mirar: las de la red del móvil, pero como mucho la /24 en la que está (254). */
    private fun direcciones(yo: Inet4Address, prefijo: Int): List<String> {
        val p = prefijo.coerceIn(24, 30)
        val mascara = -1 shl (32 - p)
        val base = aInt(yo) and mascara
        val cuantas = (1 shl (32 - p)) - 2
        val mia = aInt(yo)
        return (1..cuantas).map { base + it }.filter { it != mia }.map { deInt(it) }
    }

    /** Pregunta NBSTAT con el nombre comodín «*» (RFC 1002). */
    private fun preguntaNbstat(id: Int): ByteArray {
        val b = java.io.ByteArrayOutputStream()
        b.write(id ushr 8); b.write(id and 0xff)
        b.write(byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        b.write(0x20)
        val nombre = ByteArray(16).also { it[0] = '*'.code.toByte() }
        for (c in nombre) { val v = c.toInt() and 0xff; b.write('A'.code + (v ushr 4)); b.write('A'.code + (v and 0x0f)) }
        b.write(0)
        b.write(byteArrayOf(0, 0x21, 0, 1))
        return b.toByteArray()
    }

    /** Respuesta NBSTAT → (nombre del equipo, MAC o ""). */
    internal fun leerNbstat(d: ByteArray, n: Int): Pair<String, String>? {
        try {
            if (n < 12 + 2 + 10 + 1) return null
            var o = 12
            o += if ((d[o].toInt() and 0xc0) == 0xc0) 2 else { var k = o; while (k < n && d[k].toInt() != 0) k += (d[k].toInt() and 0xff) + 1; k + 1 - o }
            o += 10                                  // tipo, clase, TTL y longitud
            val cuantos = d[o].toInt() and 0xff; o++
            var nombre = ""
            for (i in 0 until cuantos) {
                if (o + 18 > n) return null
                val txt = String(d, o, 15, Charsets.ISO_8859_1).trim()
                val sufijo = d[o + 15].toInt() and 0xff
                val grupo = (d[o + 16].toInt() and 0x80) != 0
                if (nombre.isEmpty() && sufijo == 0 && !grupo) nombre = txt
                o += 18
            }
            var mac = ""
            if (o + 6 <= n) {
                val m = d.copyOfRange(o, o + 6)
                if (m.any { it.toInt() != 0 }) mac = m.joinToString(":") { "%02X".format(it.toInt() and 0xff) }
            }
            return nombre to mac
        } catch (_: Exception) { return null }
    }

    /** Lo que el móvil deje leer de su tabla de vecinos (casi nunca desde Android 10, pero no cuesta probar). */
    private fun tablaVecinos(): Map<String, String> {
        val r = HashMap<String, String>()
        val macBuena = Regex("^([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}$")
        try {
            java.io.File("/proc/net/arp").readLines().drop(1).forEach { l ->
                val c = l.trim().split(Regex("\\s+"))
                if (c.size >= 4 && macBuena.matches(c[3]) && c[3] != "00:00:00:00:00:00") r[c[0]] = c[3].uppercase()
            }
        } catch (_: Exception) {}
        try {
            val p = ProcessBuilder("ip", "neigh", "show").redirectErrorStream(true).start()
            val t = p.inputStream.bufferedReader().readText()
            p.waitFor(2, TimeUnit.SECONDS)
            Regex("""^(\d+\.\d+\.\d+\.\d+) .*lladdr (\S+)""", RegexOption.MULTILINE).findAll(t).forEach { m ->
                val mac = m.groupValues[2]
                if (macBuena.matches(mac) && mac != "00:00:00:00:00:00") r[m.groupValues[1]] = mac.uppercase()
            }
        } catch (_: Exception) {}
        return r
    }

    /** 2 = abierto, 1 = el aparato existe pero ese puerto está cerrado («conexión rechazada»), 0 = nada. */
    private fun puerto(ip: String, puerto: Int, ms: Int): Int = try {
        Socket().use { it.connect(InetSocketAddress(ip, puerto), ms); 2 }
    } catch (x: java.net.ConnectException) {
        if (x.message?.contains("ECONNREFUSED") == true) 1 else 0
    } catch (_: Exception) { 0 }

    /**
     * Busca (tarda unos 5-10 s). avance(hechas, total) se llama de vez en cuando. Devuelve JSON:
     * {ok: true, red: "192.168.1.0/24", aparatos: [{ip, nombre, mac, ssh}]} o {ok: false, error: "sin_wifi"}.
     */
    fun buscar(avance: (Int, Int) -> Unit): JSONObject {
        val (yo, prefijo) = redLocal() ?: return JSONObject().put("ok", false).put("error", "sin_wifi")
        val ips = direcciones(yo, prefijo)
        val todos = ConcurrentHashMap<String, Aparato>()
        ips.forEach { todos[it] = Aparato(it) }

        // 1) NBSTAT a todas a la vez desde un solo socket; las respuestas se recogen en otro hilo
        val sock = try { DatagramSocket().apply { soTimeout = 300 } } catch (_: Exception) { null }
        val escucha = sock?.let { s ->
            Thread {
                val buf = ByteArray(1024)
                while (!s.isClosed) {
                    try {
                        val p = DatagramPacket(buf, buf.size); s.receive(p)
                        val ip = p.address.hostAddress ?: continue
                        val a = todos[ip] ?: continue
                        leerNbstat(p.data, p.length)?.let { (nom, mac) ->
                            a.vivo = true
                            if (nom.isNotBlank()) a.nombre = nom
                            if (mac.isNotBlank()) a.mac = mac
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                    } catch (_: Exception) { break }
                }
            }.apply { isDaemon = true; start() }
        }
        sock?.let { s ->
            val q = preguntaNbstat(0x4e41)
            for (ip in ips) try { s.send(DatagramPacket(q, q.size, InetAddress.getByName(ip), 137)) } catch (_: Exception) {}
        }

        // 2) ¿quién contesta? ping (si Android lo deja) o puertos típicos de ordenador
        val hechas = AtomicInteger(0)
        val pool = Executors.newFixedThreadPool(48)
        for (ip in ips) pool.execute {
            val a = todos[ip]!!
            try {
                val p22 = puerto(ip, 22, 400)
                a.ssh = p22 == 2
                if (p22 > 0 || InetAddress.getByName(ip).isReachable(500) ||
                    listOf(445, 3389, 139).any { puerto(ip, it, 300) > 0 }) a.vivo = true
            } catch (_: Exception) {}
            val h = hechas.incrementAndGet()
            if (h % 16 == 0 || h == ips.size) avance(h, ips.size)
        }
        pool.shutdown()
        pool.awaitTermination(40, TimeUnit.SECONDS)
        try { Thread.sleep(300) } catch (_: Exception) {}
        sock?.close(); escucha?.join(500)

        // 3) MAC de la tabla de vecinos (si el móvil deja) y nombre por DNS inverso (el router suele saberlo)
        val vecinos = tablaVecinos()
        val vivos = todos.values.filter { it.vivo || vecinos.containsKey(it.ip) }
        val pool2 = Executors.newFixedThreadPool(16)
        for (a in vivos) pool2.execute {
            if (a.mac.isBlank()) vecinos[a.ip]?.let { a.mac = it }
            if (a.nombre.isBlank()) try {
                val n = InetAddress.getByName(a.ip).canonicalHostName
                if (n != a.ip) a.nombre = n.substringBefore('.').ifBlank { n }
            } catch (_: Exception) {}
        }
        pool2.shutdown(); pool2.awaitTermination(8, TimeUnit.SECONDS)

        val lista = vivos.sortedBy { aInt(InetAddress.getByName(it.ip)).toLong() and 0xffffffffL }
        val arr = JSONArray(); lista.forEach { arr.put(it.json()) }
        val red = deInt(aInt(yo) and (-1 shl (32 - prefijo.coerceIn(24, 30)))) + "/" + prefijo.coerceIn(24, 30)
        return JSONObject().put("ok", true).put("red", red).put("aparatos", arr)
    }
}
