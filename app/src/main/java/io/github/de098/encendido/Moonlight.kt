package io.github.de098.encendido

import android.content.Context
import android.content.Intent

/** Moonlight (cliente de streaming del PC): se abre al encender si el ordenador lo pide (0.5). */
object Moonlight {
    private const val PAQUETE = "com.limelight"

    fun instalado(c: Context): Boolean = c.packageManager.getLaunchIntentForPackage(PAQUETE) != null

    /** Abre Moonlight. false si no está instalada. */
    fun abrir(c: Context): Boolean {
        val i = c.packageManager.getLaunchIntentForPackage(PAQUETE) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { c.startActivity(i); true } catch (_: Exception) { false }
    }
}
