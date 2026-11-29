package io.github.de098.encendido

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.concurrent.thread

/**
 * Encendido programado de un ordenador (0.4). Se guarda en el ordenador como JSON:
 * {activo, hora: "09:00", modo: "semana" | "ciclo" | "mes", dias: [1..7] (1 = lunes),
 *  si, no, inicio: "2026-11-30" (turnos: «si» días sí y «no» días no, contando desde «inicio»),
 *  diasMes: [15, 30] (si el mes no tiene ese día, se enciende el último del mes)}
 */
data class Programa(
    val activo: Boolean, val hora: Int, val minuto: Int, val modo: String,
    val dias: Set<Int>, val si: Int, val no: Int, val inicio: LocalDate?, val diasMes: Set<Int>,
) {
    /** ¿Toca encender ese día? */
    fun toca(d: LocalDate): Boolean = when (modo) {
        "semana" -> d.dayOfWeek.value in dias
        "ciclo" -> {
            val n = ChronoUnit.DAYS.between(inicio ?: return false, d)
            n >= 0 && n % (si + no) < si
        }
        "mes" -> d.dayOfMonth in diasMes || (d.dayOfMonth == d.lengthOfMonth() && diasMes.any { it > d.lengthOfMonth() })
        else -> false
    }

    /** Próxima vez después de «ahora» (null si está apagado o no toca nunca en el próximo año largo). */
    fun siguiente(ahora: LocalDateTime): LocalDateTime? {
        if (!activo) return null
        for (i in 0..400L) {
            val d = ahora.toLocalDate().plusDays(i)
            if (!toca(d)) continue
            val t = d.atTime(hora, minuto)
            if (t.isAfter(ahora)) return t
        }
        return null
    }

    companion object {
        /** Lee el JSON; null si está vacío o mal. */
        fun de(t: String): Programa? = try {
            val o = JSONObject(t)
            val (h, m) = o.optString("hora", "09:00").split(":").map { it.trim().toInt() }
            require(h in 0..23 && m in 0..59)
            fun nums(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optInt(it) }.toSet() } ?: emptySet()
            Programa(
                activo = o.optBoolean("activo", false), hora = h, minuto = m,
                modo = o.optString("modo", "semana"),
                dias = nums("dias").filter { it in 1..7 }.toSet(),
                si = o.optInt("si", 1).coerceIn(1, 365), no = o.optInt("no", 1).coerceIn(0, 365),
                inicio = try { LocalDate.parse(o.optString("inicio")) } catch (_: Exception) { null },
                diasMes = nums("diasMes").filter { it in 1..31 }.toSet(),
            )
        } catch (_: Exception) { null }
    }
}

/** Pone y quita las alarmas del encendido programado: una por ordenador, siempre solo la siguiente. */
object Programador {
    /** ¿Deja Android poner alarmas a la hora exacta? Sin ese permiso se pone igual, pero puede retrasarse unos minutos. */
    fun exactas(c: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()

    /** Próxima vez de un programa en JSON, en milisegundos (null = nunca). */
    fun siguiente(programa: String): Long? =
        Programa.de(programa)?.siguiente(LocalDateTime.now())?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()

    private fun aviso(c: Context, id: String, crear: Boolean): PendingIntent? = PendingIntent.getBroadcast(
        c, 0,
        // la dirección distingue la alarma de cada ordenador
        Intent(c, Programado::class.java).setData(Uri.parse("encendido://programa/" + Uri.encode(id))).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or (if (crear) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE),
    )

    fun programar(c: Context, e: Equipo) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val cuando = siguiente(e.programa)
        if (cuando == null) { quitar(c, e.id); return }
        val p = aviso(c, e.id, true) ?: return
        // «AllowWhileIdle»: suena aunque el móvil esté en reposo y le deja usar la red unos segundos
        if (exactas(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cuando, p)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cuando, p)
    }

    fun quitar(c: Context, id: String) {
        val p = aviso(c, id, false) ?: return
        (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(p)
        p.cancel()
    }

    fun programarTodos(c: Context) = Equipos.lista(c).forEach { programar(c, it) }
}

/** Suena la alarma: manda la señal (red de casa y, si lo hay, puente) y deja puesta la siguiente. No se exporta. */
class Programado : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getStringExtra("id") ?: return
        val r = goAsync()
        thread {
            try {
                val e = Equipos.buscar(c, id)
                if (e != null) {
                    try { Equipos.encender(c, e) } catch (_: Exception) {}
                    Programador.programar(c, e)
                }
            } finally { r.finish() }
        }
    }
}

/** Al arrancar el móvil, al cambiar la hora, al actualizar la app o al dar el permiso de alarmas: se ponen otra vez todas. */
class Reprogramar : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val r = goAsync()
        thread { try { Programador.programarTodos(c) } finally { r.finish() } }
    }
}
