package io.github.de098.encendido

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * Widget «Ordenadores»: una fila por ordenador con su estado y los botones Encender y Apagar.
 * Encender manda el paquete mágico al momento; Apagar abre la app para confirmar (un widget no puede preguntar).
 * El estado se mira al ponerlo, al pulsar ⟳ y cuando la app lo comprueba. Al encender o apagar, Vigilante lo va
 * mirando cada 3 s (máx. 3 min) y la fila pasa de azul («Encendiendo…») a verde sola.
 */
object Widgets {
    const val ACCION_REFRESCAR = "io.github.de098.encendido.REFRESCAR"
    const val ACCION_ENCENDER = "io.github.de098.encendido.ENCENDER"
    private const val MAX_FILAS = 6

    fun actualizarTodos(c: Context) {
        val am = AppWidgetManager.getInstance(c)
        for (wid in am.getAppWidgetIds(ComponentName(c, WEquipos::class.java))) pintar(c, am, wid)
    }

    private fun pi(c: Context, codigo: Int, i: Intent) =
        PendingIntent.getBroadcast(c, codigo, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun pintar(c: Context, am: AppWidgetManager, wid: Int) {
        val v = RemoteViews(c.packageName, R.layout.w_equipos)
        val abrirApp = PendingIntent.getActivity(c, 7100 + wid,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        v.setOnClickPendingIntent(R.id.titulo, abrirApp)
        v.setOnClickPendingIntent(R.id.vacio, abrirApp)
        v.setOnClickPendingIntent(R.id.refrescar, pi(c, 7300 + wid, Intent(c, WEquipos::class.java).setAction(ACCION_REFRESCAR)))

        val l = Equipos.lista(c).take(MAX_FILAS)
        v.removeAllViews(R.id.raiz_filas)
        for ((i, e) in l.withIndex()) {
            val f = RemoteViews(c.packageName, R.layout.w_equipo_fila)   // cada fila es su propio RemoteViews
            val est = Equipos.estadoGuardado(c, e.id)
            val tr = Vigilante.transito(c, e.id)
            f.setTextViewText(R.id.t, e.nombre)
            f.setTextViewText(R.id.s, c.getString(when {
                tr?.que == "enc" -> R.string.est_encendiendo; tr?.que == "apa" -> R.string.est_apagando
                tr?.que == "rei" -> R.string.est_reiniciando; tr?.que == "sus" -> R.string.est_suspendiendo
                est == Estado.ENCENDIDO -> R.string.est_encendido; est == Estado.APAGADO -> R.string.est_apagado
                else -> R.string.est_desconocido }))
            // 1-dic (D): que se vea de un vistazo: la fila entera verde si está encendido y azul mientras se enciende o se apaga
            f.setInt(R.id.fila, "setBackgroundResource", when {
                tr != null -> R.drawable.w_fila_espera; est == Estado.ENCENDIDO -> R.drawable.w_fila_on; else -> R.drawable.w_fila_off })
            f.setTextColor(R.id.punto, c.getColor(when {
                tr != null -> R.color.azul; est == Estado.ENCENDIDO -> R.color.verde; est == Estado.APAGADO -> R.color.borde; else -> R.color.linea }))
            f.setTextColor(R.id.s, c.getColor(when { tr != null -> R.color.azul; est == Estado.ENCENDIDO -> R.color.verde; else -> R.color.suave }))
            f.setOnClickPendingIntent(R.id.cuerpo, abrirApp)
            // como en la app: mientras está a medias no se puede pulsar lo contrario (ni volver a apagar); el botón queda gris
            val bloqEnc = tr != null && tr.que != "enc"
            val bloqApa = tr != null
            if (bloqEnc) {
                f.setInt(R.id.encender, "setBackgroundResource", R.drawable.w_boton_bloq)
                f.setTextColor(R.id.encender, c.getColor(R.color.borde))
                f.setOnClickPendingIntent(R.id.encender, abrirApp)
            } else {
                // el id va en los datos del intent para que cada botón tenga su propio PendingIntent
                f.setOnClickPendingIntent(R.id.encender, pi(c, 7500 + wid * 50 + i,
                    Intent(c, WEquipos::class.java).setAction(ACCION_ENCENDER).setData(Uri.parse("encendido://equipo/" + e.id)).putExtra("id", e.id)))
            }
            if (e.usuario.isBlank()) f.setViewVisibility(R.id.apagar, View.GONE)
            else if (bloqApa) {
                f.setInt(R.id.apagar, "setBackgroundResource", R.drawable.w_boton_bloq)
                f.setTextColor(R.id.apagar, c.getColor(R.color.borde))
                f.setOnClickPendingIntent(R.id.apagar, abrirApp)
            }
            else f.setOnClickPendingIntent(R.id.apagar, PendingIntent.getActivity(c, 7800 + wid * 50 + i,
                Intent(c, MainActivity::class.java).setData(Uri.parse("encendido://apagar/" + e.id)).putExtra(MainActivity.EXTRA_APAGAR, e.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            v.addView(R.id.raiz_filas, f)
        }
        v.setViewVisibility(R.id.vacio, if (l.isEmpty()) View.VISIBLE else View.GONE)
        am.updateAppWidget(wid, v)
    }
}

class WEquipos : AppWidgetProvider() {
    override fun onUpdate(c: Context, am: AppWidgetManager, ids: IntArray) = Widgets.actualizarTodos(c)

    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            Widgets.ACCION_REFRESCAR, AppWidgetManager.ACTION_APPWIDGET_UPDATE -> {
                Widgets.actualizarTodos(c)
                val pend = goAsync()
                thread {
                    try { Equipos.comprobarTodos(c); Widgets.actualizarTodos(c) } catch (_: Exception) {} finally { pend.finish() }
                }
            }
            Widgets.ACCION_ENCENDER -> {
                val id = i.getStringExtra("id") ?: return
                val pend = goAsync()
                thread {
                    try {
                        val e = Equipos.buscar(c, id)
                        val ok = e != null && Equipos.encender(c, e).ok
                        val txt = if (ok) c.getString(R.string.w_enviado, e!!.nombre) else c.getString(R.string.w_no_enviado)
                        Handler(Looper.getMainLooper()).post { Toast.makeText(c, txt, Toast.LENGTH_SHORT).show() }
                    } finally { pend.finish() }
                }
            }
            else -> super.onReceive(c, i)
        }
    }
}
