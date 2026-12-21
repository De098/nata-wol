package io.github.de098.encendido

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.window.OnBackInvokedDispatcher
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Encendido. La interfaz es una página web empaquetada (assets/web/encendido.html) en un WebView, servida desde un
 * host inventado: la página no puede pedir nada a internet. La red (paquete mágico, comprobar, SSH) la hace Kotlin.
 * La página habla con la app por el puente «Enc» y las respuestas vuelven con window.alNativo({tipo: …}).
 */
class MainActivity : Activity() {

    companion object {
        private const val HOST = "encendido.local"
        const val EXTRA_APAGAR = "apagar"     // id del ordenador a apagar (desde el widget: se pide confirmación)
    }

    private lateinit var web: WebView
    private val comprobando = AtomicBoolean(false)
    private val buscando = AtomicBoolean(false)
    @Volatile private var pendiente: String? = null
    /** Huellas apuntadas con «Probar» antes de guardar (para no borrarlas al guardar con la dirección nueva). */
    private val probados = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    /** Estado por SSH (0.5): última vez que se pidió a cada ordenador y cuáles están pidiéndose ahora. No se guarda en disco. */
    private val ultimoEstado = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val pidiendo = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private inner class Puente {
        /** Lista de ordenadores con su último estado conocido. */
        @JavascriptInterface
        fun lista(): String {
            val a = JSONArray()
            for (e in Equipos.lista(this@MainActivity))
                a.put(e.json().put("estado", Equipos.estadoGuardado(this@MainActivity, e.id).name)
                    // ya entró alguna vez (en «Probar» o al apagar / encender por el puente): esa parte está lista
                    .put("probadoPc", Equipos.huella(this@MainActivity, e.id) != null)
                    .put("probadoPuente", Equipos.huellaClave(this@MainActivity, "huellap_${e.id}") != null)
                    .put("rapido", Equipos.rapido(this@MainActivity) == e.id)
                    // próxima vez que se enciende solo (milisegundos), para la etiqueta de la lista
                    .put("siguiente", Programador.siguiente(e.programa) ?: JSONObject.NULL))
            return a.toString()
        }

        /** Guarda (nuevo o cambiado). Devuelve "" si va bien o la clave del error para la página. */
        @JavascriptInterface
        fun guardar(t: String): String {
            val o = try { JSONObject(t) } catch (_: Exception) { return "error" }
            if (o.optString("id").isBlank()) o.put("id", UUID.randomUUID().toString())
            val e = Equipo.de(o)
            if (e.nombre.isBlank()) return "falta_nombre"
            if (Equipos.macBytes(e.mac) == null) return "mac_mal"
            // encendido programado activado pero que no tocaría nunca (sin días, hora mal…)
            if (Programa.de(e.programa)?.activo == true && Programador.siguiente(e.programa) == null) return "prog_mal"
            val vieja = Equipos.buscar(this@MainActivity, e.id)
            // si cambia a dónde se conecta, la llave apuntada del ordenador ya no sirve (salvo si se acaba de apuntar con «Probar»)
            if (vieja != null && (vieja.host != e.host || vieja.puertoSsh != e.puertoSsh) && "huella_${e.id}" !in probados)
                Equipos.guardarHuella(this@MainActivity, e.id, null)
            if (vieja != null && vieja.puente != e.puente && "huellap_${e.id}" !in probados)
                Equipos.guardarHuellaClave(this@MainActivity, "huellap_${e.id}", null)
            probados.remove("huella_${e.id}"); probados.remove("huellap_${e.id}")
            Equipos.guardar(this@MainActivity, e)
            // botón de los ajustes rápidos: solo uno; si se desmarca el que estaba, se queda sin elegir
            if (o.optBoolean("rapido")) Equipos.ponerRapido(this@MainActivity, e.id)
            else if (Equipos.rapido(this@MainActivity) == e.id) Equipos.ponerRapido(this@MainActivity, "")
            Programador.programar(this@MainActivity, e)
            Atajos.actualizar(this@MainActivity, e)
            Widgets.actualizarTodos(this@MainActivity)
            return ""
        }

        @JavascriptInterface
        fun borrar(id: String) {
            Programador.quitar(this@MainActivity, id)
            Equipos.borrar(this@MainActivity, id)
            Atajos.quitar(this@MainActivity, id)
            Widgets.actualizarTodos(this@MainActivity)
        }

        /** Mira cuáles están encendidos; contesta con {tipo: "estados"}. */
        @JavascriptInterface
        fun comprobar() {
            if (!comprobando.compareAndSet(false, true)) return
            thread {
                try {
                    val l = Equipos.lista(this@MainActivity)
                    val r = Equipos.comprobarTodos(this@MainActivity, l)
                    val o = JSONObject(); r.forEach { (id, e) -> o.put(id, e.name) }
                    js(JSONObject().put("tipo", "estados").put("estados", o))
                    Widgets.actualizarTodos(this@MainActivity)
                    // tiempo encendido, temperatura y CPU de los que están encendidos y tienen la orden de la 0.5
                    for (e in l) if (r[e.id] == Estado.ENCENDIDO && e.conEstado && e.usuario.isNotBlank()) pedirInfo(e)
                } finally { comprobando.set(false) }
            }
        }

        /** «Buscar en la red» del formulario (Red.kt). Contesta con {tipo: "busca", fase: "avance" | "fin", …}. */
        @JavascriptInterface
        fun buscarRed() {
            if (!buscando.compareAndSet(false, true)) return
            thread {
                try {
                    val r = Red.buscar { h, t -> js(JSONObject().put("tipo", "busca").put("fase", "avance").put("hechas", h).put("total", t)) }
                    js(r.put("tipo", "busca").put("fase", "fin"))
                } catch (_: Exception) {
                    js(JSONObject().put("tipo", "busca").put("fase", "fin").put("ok", false).put("error", "error"))
                } finally { buscando.set(false) }
            }
        }

        @JavascriptInterface
        fun encender(id: String) {
            thread {
                val e = Equipos.buscar(this@MainActivity, id)
                val r = if (e == null) Equipos.Encendido(false, "") else Equipos.encender(this@MainActivity, e)
                // 0.5: si el ordenador lo pide y la señal salió, se abre Moonlight (si no está instalada, la página avisa)
                var falta = false
                if (e != null && r.ok && e.moonlight) {
                    if (Moonlight.instalado(this@MainActivity)) runOnUiThread { Moonlight.abrir(this@MainActivity) } else falta = true
                }
                js(JSONObject().put("tipo", "encender").put("id", id).put("ok", r.ok).put("puente", r.puente).put("moonlightFalta", falta))
            }
        }

        /** Los que están encendiéndose o apagándose (JSON {id: {que, hasta}}), los empiece la app, el widget o el botón rápido. */
        @JavascriptInterface
        fun transitos(): String = Vigilante.json(this@MainActivity)

        /** Grupos de ordenadores (JSON). */
        @JavascriptInterface
        fun grupos(): String {
            val a = JSONArray(); Grupos.lista(this@MainActivity).forEach { a.put(it.json()) }
            return a.toString()
        }

        /** Guarda (nuevo o cambiado) un grupo. Devuelve "" si va bien o la clave del error para la página. */
        @JavascriptInterface
        fun guardarGrupo(t: String): String {
            val o = try { JSONObject(t) } catch (_: Exception) { return "error" }
            if (o.optString("id").isBlank()) o.put("id", UUID.randomUUID().toString())
            val g = Grupo.de(o)
            if (g.nombre.isBlank()) return "falta_nombre"
            // solo valen los ordenadores que existen
            val ids = Equipos.lista(this@MainActivity).map { it.id }.toSet()
            val bien = g.copy(equipos = g.equipos.filter { it in ids })
            if (bien.equipos.size < 2) return "grupo_pocos"
            Grupos.guardar(this@MainActivity, bien)
            return ""
        }

        @JavascriptInterface
        fun borrarGrupo(id: String) = Grupos.borrar(this@MainActivity, id)

        /** Pide al lanzador un acceso directo en la pantalla de inicio para encender este ordenador. false = no lo admite. */
        @JavascriptInterface
        fun atajo(id: String): Boolean {
            val e = Equipos.buscar(this@MainActivity, id) ?: return false
            return Atajos.fijar(this@MainActivity, e)
        }

        /** que = "apagar", "reiniciar" o "suspender". Contesta con {tipo: "apagar", que}. */
        @JavascriptInterface
        fun orden(id: String, que: String) {
            thread {
                val e = Equipos.buscar(this@MainActivity, id)
                val (r, detalle) = if (e == null) Ssh.Resultado.ERROR to "" else
                    try { Ssh.apagar(this@MainActivity, e, que) } catch (x: Exception) { Ssh.Resultado.ERROR to (x.message ?: "") }
                if (r == Ssh.Resultado.OK) Vigilante.empezar(this@MainActivity, id, when (que) { "reiniciar" -> "rei"; "suspender" -> "sus"; else -> "apa" })
                js(JSONObject().put("tipo", "apagar").put("que", que).put("id", id).put("res", r.clave).put("detalle", detalle))
            }
        }

        /** Próxima vez de un programa aún sin guardar (milisegundos, o -1 = nunca), para enseñarla en el formulario. */
        @JavascriptInterface
        fun siguiente(programa: String): Long = Programador.siguiente(programa) ?: -1L

        /** ¿Deja Android poner la alarma a la hora en punto? */
        @JavascriptInterface
        fun alarmasExactas(): Boolean = Programador.exactas(this@MainActivity)

        /** Abre el ajuste de Android para dar el permiso de alarmas (Android 12 o más). */
        @JavascriptInterface
        fun pedirAlarmas() = runOnUiThread {
            if (Build.VERSION.SDK_INT >= 31) try {
                startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:$packageName")))
            } catch (_: Exception) {}
        }

        /**
         * Botones «Probar» del formulario, con lo que haya escrito (aún sin guardar). que = "enc" (manda la señal),
         * "pc" (entra por SSH y sale, sin apagar) o "puente" (igual con el puente). Contesta con {tipo: "probar"}.
         */
        @JavascriptInterface
        fun probar(que: String, t: String) {
            val o = try { JSONObject(t) } catch (_: Exception) { return }
            thread {
                val e = Equipo.de(o)
                val (res, detalle) = try {
                    when (que) {
                        "enc" -> (if (Equipos.despertar(e)) "ok" else "no_enviado") to ""
                        "pc" -> if (e.usuario.isBlank())
                            (if (e.hosts().isNotEmpty() && Equipos.responde(e)) "solo_ver" else "no_responde") to ""
                        else Ssh.probarPc(this@MainActivity, e).let { (r, d) -> r.clave to d }
                        "puente" -> Ssh.probarPuente(this@MainActivity, e).let { (r, d) -> r.clave to d }
                        else -> "error" to ""
                    }
                } catch (x: Exception) { "error" to (x.message ?: "") }
                if (res == "ok" && que == "pc") probados.add("huella_${e.id}")
                if (res == "ok" && que == "puente") probados.add("huellap_${e.id}")
                js(JSONObject().put("tipo", "probar").put("id", e.id).put("que", que).put("res", res).put("detalle", detalle))
            }
        }

        /** Olvida la llave apuntada del ordenador (si se reinstaló, la siguiente vez se apunta la nueva). */
        @JavascriptInterface
        fun olvidarLlavePc(id: String) = Equipos.guardarHuella(this@MainActivity, id, null)

        /** Igual, pero la del puente. */
        @JavascriptInterface
        fun olvidarLlavePuente(id: String) = Equipos.guardarHuellaClave(this@MainActivity, "huellap_$id", null)

        /** Llave pública del móvil (la crea si hace falta). */
        @JavascriptInterface
        fun llave(): String = try { Ssh.llavePublica(this@MainActivity) } catch (_: Exception) { "" }

        @JavascriptInterface
        fun nuevaLlave(): String {
            Ssh.nuevaLlave(this@MainActivity)
            for (e in Equipos.lista(this@MainActivity)) {
                Equipos.guardarHuella(this@MainActivity, e.id, null)
                Equipos.guardarHuellaClave(this@MainActivity, "huellap_${e.id}", null)
            }
            return llave()
        }

        /** «Hecho por De098» de abajo: abre el perfil de GitHub en el navegador (dirección fija, la página no elige cuál). */
        @JavascriptInterface
        fun github() = runOnUiThread {
            try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/De098"))) } catch (_: Exception) {}
        }

        /** «Código» en Ajustes › Acerca de: abre el repositorio en el navegador (dirección fija). */
        @JavascriptInterface
        fun codigo() = runOnUiThread {
            try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/De098/nata-wol"))) } catch (_: Exception) {}
        }

        /** Versión de la app, para Ajustes › Acerca de. */
        @JavascriptInterface
        fun version(): String = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (_: Exception) { "" }

        @JavascriptInterface
        fun copiar(t: String) = runOnUiThread {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Encendido", t))
        }

        @JavascriptInterface
        fun compartir(t: String) = runOnUiThread {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t)
            try { startActivity(Intent.createChooser(i, null)) } catch (_: Exception) {}
        }

        /** Ordenador que el widget pidió apagar (se pide una vez y se borra). */
        @JavascriptInterface
        fun pendiente(): String = (pendiente ?: "").also { pendiente = null }

        /** Factor de letra de Android; la página lo aplica como zoom CSS (como Recordatorios). */
        @JavascriptInterface
        fun escala(): Float = resources.configuration.fontScale

        /** Tema elegido en Ajustes → Aspecto (aspecto.js): fondo de la ventana e iconos de las barras del sistema
         *  a juego, claros u oscuros (como en Recordatorios). */
        @Suppress("DEPRECATION")
        @JavascriptInterface
        fun tema(oscuro: Boolean, fondo: String) {
            val c = try { Color.parseColor(fondo) } catch (_: Exception) { return }
            runOnUiThread {
                web.setBackgroundColor(c)
                (web.parent as? View)?.setBackgroundColor(c)
                window.decorView.setBackgroundColor(c)
                if (Build.VERSION.SDK_INT >= 30) {
                    val claras = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    window.insetsController?.setSystemBarsAppearance(if (oscuro) 0 else claras, claras)
                } else {
                    val claras = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                    val f = window.decorView.systemUiVisibility and claras.inv()
                    window.decorView.systemUiVisibility = if (oscuro) f else f or claras
                }
            }
        }
    }

    /** Como mucho una vez por minuto por ordenador y nunca dos a la vez para el mismo. */
    private fun pedirInfo(e: Equipo) {
        val ahora = System.currentTimeMillis()
        if (ahora - (ultimoEstado[e.id] ?: 0L) < 60_000L || !pidiendo.add(e.id)) return
        ultimoEstado[e.id] = ahora
        thread {
            try {
                val i = try { Ssh.estado(this, e) } catch (_: Exception) { null } ?: return@thread
                js(JSONObject().put("tipo", "info").put("id", e.id).put("uptime", i.uptime ?: JSONObject.NULL)
                    .put("cpu", i.cpu ?: JSONObject.NULL).put("temp", i.temp ?: JSONObject.NULL))
            } finally { pidiendo.remove(e.id) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        pendiente = intent?.getStringExtra(EXTRA_APAGAR)
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.fondo))
        }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.setSupportZoom(false)
            settings.textZoom = minOf(100, Math.round(resources.configuration.fontScale * 100))
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            setBackgroundColor(getColor(R.color.fondo))
            webViewClient = Cliente()
            addJavascriptInterface(Puente(), "Enc")
        }
        raiz.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (Build.VERSION.SDK_INT >= 30) {
            // de borde a borde, dejando hueco para las barras del sistema y el teclado
            window.setDecorFitsSystemWindows(false)
            raiz.setOnApplyWindowInsetsListener { v, ins ->
                val s = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                v.setPadding(s.left, s.top, s.right, s.bottom)
                WindowInsets.CONSUMED
            }
        } else raiz.fitsSystemWindows = true   // Android 10: el sistema deja el hueco
        setContentView(raiz)
        if (Build.VERSION.SDK_INT >= 33)
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { atras() }
        web.loadUrl("https://$HOST/")
        thread { try { Ssh.asegurarLlave(this) } catch (_: Exception) {} }   // la primera vez tarda un poco: de antemano
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        val id = i.getStringExtra(EXTRA_APAGAR) ?: return
        js(JSONObject().put("tipo", "pedirApagar").put("id", id))
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = atras()

    private fun atras() {
        web.evaluateJavascript("window.atras ? atras() : false") { r -> if (r != "true") moveTaskToBack(true) }
    }

    private fun js(o: JSONObject) {
        val t = o.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        runOnUiThread { web.evaluateJavascript("window.alNativo && window.alNativo($t)", null) }
    }

    private fun mime(p: String) = when (p.substringAfterLast('.', "")) {
        "html" -> "text/html"; "js" -> "text/javascript"; "css" -> "text/css"; "svg" -> "image/svg+xml"
        "png" -> "image/png"; "woff2" -> "font/woff2"; else -> "application/octet-stream"
    }

    private inner class Cliente : WebViewClient() {
        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
            if (r.url.host != HOST) return WebResourceResponse("text/plain", "utf-8", 404, "Bloqueado", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            var path = r.url.path ?: "/"
            if (path == "/") path = "/encendido.html"
            if (path.contains("..")) return WebResourceResponse("text/plain", "utf-8", 404, "No", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            return try {
                WebResourceResponse(mime(path), "utf-8", assets.open("web$path"))
            } catch (_: Exception) {
                WebResourceResponse("text/plain", "utf-8", 404, "No encontrado", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
        }

        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean = r.url.host != HOST
    }
}
