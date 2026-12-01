package io.github.de098.encendido

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.quicksettings.TileService
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * 1-dic (D): que el widget, el botón rápido y la app se enteren solos de que un ordenador se está encendiendo
 * o apagando y de cuándo termina. Aquí se guarda «en qué está» cada ordenador (enc, apa, rei, sus) hasta
 * cuándo, y un trabajo corto (JobScheduler, sin librerías) lo va mirando cada 3 s y repinta el widget.
 * Lo comparten la app, el widget, el acceso directo, el botón rápido y el encendido a una hora.
 */
object Vigilante {
    private const val PREFS = "encendido"
    const val ESPERA_MS = 3 * 60 * 1000L   // lo mismo que esperaba la página
    private const val JOB = 4401

    data class Transito(val que: String, val hasta: Long, val bajo: Boolean)

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun transito(c: Context, id: String): Transito? {
        val s = prefs(c).getString("trans_$id", null) ?: return null
        val p = s.split("|")
        val t = Transito(p.getOrElse(0) { "" }, p.getOrNull(1)?.toLongOrNull() ?: 0L, p.getOrNull(2) == "1")
        return if (System.currentTimeMillis() > t.hasta) null else t
    }

    private fun guardar(c: Context, id: String, t: Transito?) {
        val ed = prefs(c).edit()
        if (t == null) ed.remove("trans_$id") else ed.putString("trans_$id", t.que + "|" + t.hasta + "|" + (if (t.bajo) "1" else "0"))
        ed.apply()
    }

    /** que = "enc", "apa", "rei" o "sus". Lo pinta ya y se queda mirando hasta que llegue o pasen 3 min. */
    fun empezar(c: Context, id: String, que: String) {
        val app = c.applicationContext
        guardar(app, id, Transito(que, System.currentTimeMillis() + ESPERA_MS, false))
        avisar(app)
        programar(app)
    }

    /** Lo que la página necesita: {id: {que, hasta}} de los que siguen a medias. */
    fun json(c: Context): String {
        val o = JSONObject()
        for (e in Equipos.lista(c)) transito(c, e.id)?.let { o.put(e.id, JSONObject().put("que", it.que).put("hasta", it.hasta)) }
        return o.toString()
    }

    /** Con un estado recién visto: ¿ya ha llegado? Se llama desde Equipos.comprobarTodos. */
    fun alVer(c: Context, id: String, est: Estado) {
        if (!prefs(c).contains("trans_$id")) return
        val t = transito(c, id) ?: run { guardar(c, id, null); return }   // caducado
        when {
            t.que == "enc" && est == Estado.ENCENDIDO -> guardar(c, id, null)
            (t.que == "apa" || t.que == "sus") && est == Estado.APAGADO -> guardar(c, id, null)
            // al reiniciar tiene que verse primero apagado y luego encendido otra vez
            t.que == "rei" && est == Estado.APAGADO && !t.bajo -> guardar(c, id, t.copy(bajo = true))
            t.que == "rei" && t.bajo && est == Estado.ENCENDIDO -> guardar(c, id, null)
            else -> {}
        }
    }

    fun hayAlguno(c: Context) = Equipos.lista(c).any { transito(c, it.id) != null }

    /** Repinta el widget y pide al botón rápido que se repinte. */
    fun avisar(c: Context) {
        try { Widgets.actualizarTodos(c) } catch (_: Exception) {}
        try { TileService.requestListeningState(c, ComponentName(c, Rapido::class.java)) } catch (_: Exception) {}
    }

    private fun programar(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java) ?: return
        val b = JobInfo.Builder(JOB, ComponentName(c, VigilaJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
        // «urgente» (Android 12+): arranca al momento aunque la app no esté abierta; si se acaba el cupo, normal
        val urgente = Build.VERSION.SDK_INT >= 31
        try {
            if (urgente) js.schedule(b.setExpedited(true).build()) else js.schedule(b.setOverrideDeadline(0).build())
        } catch (_: Exception) {
            try { js.schedule(JobInfo.Builder(JOB, ComponentName(c, VigilaJob::class.java)).setOverrideDeadline(0).build()) } catch (_: Exception) {}
        }
    }
}

/** Mira cada 3 s los que están a medias, guarda el estado y repinta el widget; acaba cuando no queda ninguno. */
class VigilaJob : JobService() {
    @Volatile private var parar = false

    override fun onStartJob(p: JobParameters): Boolean {
        parar = false
        thread {
            val c = applicationContext
            val fin = System.currentTimeMillis() + Vigilante.ESPERA_MS + 10_000
            try {
                while (!parar && System.currentTimeMillis() < fin) {
                    val l = Equipos.lista(c).filter { Vigilante.transito(c, it.id) != null }
                    if (l.isEmpty()) break
                    Equipos.comprobarTodos(c, l)   // guarda el estado y llama a Vigilante.alVer
                    Vigilante.avisar(c)
                    Thread.sleep(3000)
                }
            } catch (_: Exception) {}
            Vigilante.avisar(c)   // por si caducó alguno: que el widget deje de poner «Encendiendo…»
            jobFinished(p, false)
        }
        return true
    }

    // si Android lo corta antes de tiempo, que lo vuelva a poner mientras quede alguno a medias
    override fun onStopJob(p: JobParameters): Boolean { parar = true; return Vigilante.hayAlguno(applicationContext) }
}
