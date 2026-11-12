package com.example.accesorfid.datos

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.accesorfid.seguridad.Credenciales

// Base de datos local (SQLite) de la app. La elegi porque viene en el propio
// Android, no necesito servidor ni internet, y los datos quedan solo en el
// almacenamiento privado de la app. Aqui van dos tablas: usuarios (solo la
// huella SHA-256 de la clave con sal, nunca la clave en claro) y eventos, la
// bitacora de accesos, comandos y sesiones. Al principio guardaba todo en una
// lista y se me borraba al cerrar la app, por eso lo pase a SQLite.
class BaseDatos(context: Context) : SQLiteOpenHelper(context, NOMBRE, null, VERSION) {

    companion object {
        private const val NOMBRE = "acceso_rfid.db"
        private const val VERSION = 1

        // Huella SHA-256 (con la sal de Credenciales) de la clave de fabrica.
        // En el codigo solo vive esta huella; lo del hasheo lo hice asi porque
        // la guia pide cumplir ISO 27400.
        private const val HUELLA_ADMIN =
            "95c062befaa3073b7c09a5ed027323e429bd0b4f233d235ba39594ae799b642a"

        /** Tipos de evento que reconoce la aplicacion. */
        const val TIPO_ACCESO = "ACCESO"
        const val TIPO_COMANDO = "COMANDO"
        const val TIPO_SESION = "SESION"
        const val TIPO_SISTEMA = "SISTEMA"
    }

    // Aqui se crean las tablas la primera vez que se abre la app.
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE usuarios (" +
                "usuario TEXT PRIMARY KEY, " +
                "huella TEXT NOT NULL, " +
                "creado TEXT NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE eventos (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "fecha TEXT NOT NULL, " +
                "hora TEXT NOT NULL, " +
                "tipo TEXT NOT NULL, " +
                "detalle TEXT NOT NULL)"
        )
        db.execSQL("CREATE INDEX idx_eventos_tipo ON eventos(tipo)")

        // Usuario de fabrica: admin, con su clave ya hasheada.
        // Si la tabla se vacia o se borra, vuelve a crearse al reabrir la app.
        val valores = ContentValues().apply {
            put("usuario", "admin")
            put("huella", HUELLA_ADMIN)
            put("creado", fechaActual())
        }
        db.insert("usuarios", null, valores)
    }

    override fun onUpgrade(db: SQLiteDatabase, vieja: Int, nueva: Int) {
        // Por ahora no hay versiones viejas que migrar.
        db.execSQL("DROP TABLE IF EXISTS usuarios")
        db.execSQL("DROP TABLE IF EXISTS eventos")
        onCreate(db)
    }

    // ------------------------------------------------------------------
    // Autenticacion
    // ------------------------------------------------------------------

    // Valido un login contra la tabla de usuarios. Primero busco la huella
    // del usuario; si no existe devuelvo false sin comparar nada. La clave
    // se hashea con la misma sal y ahi se compara.
    fun usuarioValido(usuario: String, clave: String): Boolean {
        val user = usuario.trim()
        if (user.isEmpty() || clave.isEmpty()) return false

        val huellaGuardada: String = readableDatabase.query(
            "usuarios",
            arrayOf("huella"),
            "usuario = ?",
            arrayOf(user),
            null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else return false
        }

        return Credenciales.coincide(clave, huellaGuardada)
    }

    /** Devuelve la lista de usuarios registrados (solo nombres). */
    fun usuarios(): List<String> {
        val salida = mutableListOf<String>()
        readableDatabase.rawQuery("SELECT usuario FROM usuarios ORDER BY usuario", null)
            .use { cursor ->
                while (cursor.moveToNext()) salida.add(cursor.getString(0))
            }
        return salida
    }

    // ------------------------------------------------------------------
    // Eventos (datos capturados)
    // ------------------------------------------------------------------

    // Guardo un evento en la bitacora persistente. Me llaman desde un hilo
    // aparte para no trabar la pantalla.
    fun guardarEvento(fecha: String, hora: String, tipo: String, detalle: String) {
        val valores = ContentValues().apply {
            put("fecha", fecha)
            put("hora", hora)
            put("tipo", tipo)
            put("detalle", detalle)
        }
        writableDatabase.insert("eventos", null, valores)
    }

    // Consulto los eventos guardados. texto busca en cualquier parte del
    // detalle (null para ver todo) y tipo filtra por ACCESO, COMANDO,
    // SESION o SISTEMA (null para todos).
    fun consultarEventos(
        texto: String? = null,
        tipo: String? = null,
        limite: Int = 100
    ): List<EventoGuardado> {
        val condiciones = mutableListOf<String>()
        val argumentos = mutableListOf<String>()

        if (!texto.isNullOrBlank()) {
            condiciones.add("detalle LIKE ?")
            argumentos.add("%$texto%")
        }
        if (!tipo.isNullOrBlank()) {
            condiciones.add("tipo = ?")
            argumentos.add(tipo)
        }

        val where = if (condiciones.isEmpty()) null else condiciones.joinToString(" AND ")
        val orden = "id DESC"
        val limit = limite.toString()

        val salida = mutableListOf<EventoGuardado>()
        readableDatabase.query(
            "eventos",
            arrayOf("fecha", "hora", "tipo", "detalle"),
            where,
            if (argumentos.isEmpty()) null else argumentos.toTypedArray(),
            null, null, orden, limit
        ).use { cursor ->
            while (cursor.moveToNext()) salida.add(leerEvento(cursor))
        }
        return salida
    }

    /** Cuantos eventos hay guardados en total. */
    fun contarEventos(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM eventos", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    // Leo una fila del cursor y la paso a EventoGuardado.
    private fun leerEvento(cursor: Cursor): EventoGuardado {
        return EventoGuardado(
            fecha = cursor.getString(0),
            hora = cursor.getString(1),
            tipo = cursor.getString(2),
            detalle = cursor.getString(3)
        )
    }

    private fun fechaActual(): String {
        val hoy = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
        return hoy.format(java.util.Date())
    }
}

/** Un evento tal como esta guardado en la base de datos. */
data class EventoGuardado(
    val fecha: String,
    val hora: String,
    val tipo: String,
    val detalle: String
) {
    /** Formato de muestra identico al de la bitacora en pantalla. */
    fun enPantalla(): String = "[$hora] $detalle"
}
