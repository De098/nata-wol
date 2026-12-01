package io.github.de098.encendido

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * Botón «Encender» de los ajustes rápidos (la persiana de arriba), 0.4. Enciende el ordenador elegido en la app
 * (o el único que haya). Si no hay ninguno, abre la app.
 */
class Rapido : TileService() {

    override fun onStartListening() {
        val t = qsTile ?: return
        val e = Equipos.delBotonRapido(this)
        t.label = getString(R.string.encender)
        // 1-dic: el botón se ilumina con el ordenador encendido y dice «Encendiendo…» mientras arranca
        val tr = e?.let { Vigilante.transito(this, it.id) }
        val est = e?.let { Equipos.estadoGuardado(this, it.id) }
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = when {
            e == null -> getString(R.string.qs_ninguno)
            tr?.que == "enc" -> getString(R.string.est_encendiendo); tr?.que == "apa" -> getString(R.string.est_apagando)
            tr?.que == "rei" -> getString(R.string.est_reiniciando); tr?.que == "sus" -> getString(R.string.est_suspendiendo)
            else -> e.nombre }
        t.state = if (tr == null && est == Estado.ENCENDIDO) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.updateTile()
    }

    override fun onClick() {
        val e = Equipos.delBotonRapido(this)
        if (e == null) { abrirApp(); return }
        val app = applicationContext
        thread {
            val ok = try { Equipos.encender(app, e).ok } catch (_: Exception) { false }
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(app, if (ok) app.getString(R.string.w_enviado, e.nombre) else app.getString(R.string.w_no_enviado),
                    Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun abrirApp() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34)
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        else startActivityAndCollapse(i)
    }
}
