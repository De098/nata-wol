package io.github.de098.encendido

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * Acceso directo de un ordenador (0.5): enciende ese ordenador al pulsarlo y, si está marcado, abre Moonlight.
 * No tiene pantalla (tema transparente): avisa con un Toast y se cierra al acabar.
 */
class Atajo : Activity() {
    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        val app = applicationContext
        val e = Equipos.buscar(app, intent?.getStringExtra("id") ?: "")
        if (e == null) {
            Toast.makeText(app, R.string.atajo_no_existe, Toast.LENGTH_LONG).show()
            finish(); return
        }
        Toast.makeText(app, getString(R.string.atajo_encendiendo, e.nombre), Toast.LENGTH_SHORT).show()
        // sin Moonlight la ventana (transparente, pero se come los toques) se cierra ya y la señal sale por detrás:
        // con el puente puede tardar varios segundos. Con Moonlight hay que seguir delante, porque Android no deja
        // abrir otra app desde segundo plano
        val esperar = e.moonlight
        if (!esperar) finish()
        val principal = Handler(Looper.getMainLooper())
        thread {
            val ok = try { Equipos.encender(app, e).ok } catch (_: Exception) { false }
            principal.post {
                if (!ok) Toast.makeText(app, R.string.w_no_enviado, Toast.LENGTH_LONG).show()
                else if (esperar && !Moonlight.abrir(app)) Toast.makeText(app, R.string.moonlight_no, Toast.LENGTH_LONG).show()
                if (esperar) finish()
            }
        }
    }
}

/** Accesos directos fijados en la pantalla de inicio: uno por ordenador, con id «equipo_<id>». */
object Atajos {
    const val ACCION = "io.github.de098.encendido.ATAJO"

    private fun id(e: String) = "equipo_$e"

    private fun info(c: Context, e: Equipo): ShortcutInfo =
        ShortcutInfo.Builder(c, id(e.id))
            .setShortLabel(e.nombre.take(10))
            .setLongLabel(e.nombre.take(25))
            .setIcon(Icon.createWithResource(c, R.drawable.ic_atajo))
            .setIntent(Intent(c, Atajo::class.java).setAction(ACCION).putExtra("id", e.id))
            .build()

    /** Pide al lanzador fijar el acceso directo. false si no lo admite. */
    fun fijar(c: Context, e: Equipo): Boolean = try {
        val m = c.getSystemService(ShortcutManager::class.java)
        if (m == null || !m.isRequestPinShortcutSupported) false else m.requestPinShortcut(info(c, e), null)
    } catch (_: Exception) { false }

    /** Si ese ordenador tiene el acceso directo fijado, le pone el nombre nuevo. */
    fun actualizar(c: Context, e: Equipo) {
        try {
            val m = c.getSystemService(ShortcutManager::class.java) ?: return
            if (m.pinnedShortcuts.any { it.id == id(e.id) }) m.updateShortcuts(listOf(info(c, e)))
        } catch (_: Exception) {}
    }

    /** Al borrar el ordenador, el acceso directo queda desactivado con un mensaje. */
    fun quitar(c: Context, equipoId: String) {
        try {
            c.getSystemService(ShortcutManager::class.java)
                ?.disableShortcuts(listOf(id(equipoId)), c.getString(R.string.atajo_no_existe))
        } catch (_: Exception) {}
    }
}
