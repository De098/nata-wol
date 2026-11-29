package io.github.de098.encendido

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Un grupo de ordenadores (0.5): sirve para encender o apagar varios con un solo botón. */
data class Grupo(
    val id: String,
    val nombre: String,
    val equipos: List<String>,     // ids de los ordenadores, en orden
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("nombre", nombre).put("equipos", JSONArray(equipos))

    companion object {
        fun de(o: JSONObject): Grupo {
            val a = o.optJSONArray("equipos") ?: JSONArray()
            return Grupo(
                id = o.optString("id"),
                nombre = o.optString("nombre").trim(),
                equipos = (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }.distinct(),
            )
        }
    }
}

/** Los grupos se guardan en las mismas preferencias que los ordenadores, con la clave «grupos». */
object Grupos {
    private const val PREFS = "encendido"

    fun lista(c: Context): List<Grupo> {
        val t = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("grupos", "[]") ?: "[]"
        return try {
            val a = JSONArray(t)
            (0 until a.length()).map { Grupo.de(a.getJSONObject(it)) }.filter { it.id.isNotBlank() }
        } catch (_: Exception) { emptyList() }
    }

    private fun guardarLista(c: Context, l: List<Grupo>) {
        val a = JSONArray(); l.forEach { a.put(it.json()) }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("grupos", a.toString()).apply()
    }

    /** Añade o cambia (por id) un grupo. */
    fun guardar(c: Context, g: Grupo) {
        val l = lista(c).toMutableList()
        val i = l.indexOfFirst { it.id == g.id }
        if (i >= 0) l[i] = g else l.add(g)
        guardarLista(c, l)
    }

    fun borrar(c: Context, id: String) = guardarLista(c, lista(c).filter { it.id != id })

    /** Al borrar un ordenador se quita de todos los grupos; el que se queda vacío se borra. */
    fun quitarEquipo(c: Context, equipoId: String) {
        val l = lista(c)
        if (l.none { equipoId in it.equipos }) return
        guardarLista(c, l.map { it.copy(equipos = it.equipos - equipoId) }.filter { it.equipos.isNotEmpty() })
    }
}
