package com.example.accesorfid.datos

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.accesorfid.seguridad.Credenciales

// Base de datos local (SQLite) de la app. La elegi porque viene en el propio
// Android, no necesito servidor ni internet, y los datos quedan solo en el
// almacenamiento privado de la app. Aqui van dos tablas: usuarios (la huella
// SHA-256 de la clave con sal, nunca la clave en claro, mas su rol y su
// estado de bloqueo) y eventos, la bitacora de accesos, comandos y sesiones.
// Al principio guardaba todo en una lista y se me borraba al cerrar la app,
// por eso lo pase a SQLite.
class BaseDatos(context: Context) : SQLiteOpenHelper(context, NOMBRE, null, VERSION) {

    companion object {
        private const val NOMBRE = "acceso_rfid.db"
        private const val VERSION = 3

        // Huella SHA-256 (con la sal de Credenciales) de la clave de fabrica.
        // En el codigo solo vive esta huella; lo del hasheo lo hice asi porque
        // la guia pide cumplir ISO 27400.
        private const val HUELLA_ADMIN =
            "95c062befaa3073b7c09a5ed027323e429bd0b4f233d235ba39594ae799b642a"

        // Huella del usuario comun de prueba (rol comun), igual que el admin:
        // la clave en claro no vive en el codigo fuente.
        private const val HUELLA_INVITADO =
            "b0633f449a3d16c1d045403e0b040ddeb4e26143df4a42e20e9226cb825d332e"

        // Huella del codigo de recuperacion de fabrica. Con ese codigo el
        // login levanta un bloqueo permanente sin saber la clave de la
        // cuenta. El codigo en claro lo guardan los integrantes aparte,
        // nunca en el codigo fuente.
        private const val HUELLA_RECUPERACION =
            "ba60125e06c05aa7f1080e2e98187d5e1b2ae0c8120f752b325d5712081e306e"

        // Roles que reconoce la aplicacion: el admin administra los usuarios
        // comunes (crea, bloquea y desbloquea); el comun solo ingresa.
        const val ROL_ADMIN = "admin"
        const val ROL_COMUN = "comun"

        // Claves malas seguidas que aguanta una cuenta antes de bloquearse.
        const val MAX_INTENTOS = 3

        // Escalon del bloqueo por reincidencia: cada vez que se llega al
        // maximo de intentos se usa el siguiente tiempo (20 minutos la
        // primera vez, despues 1 h, 4 h, 12 h y 24 h). Despues del ultimo
        // nivel la cuenta queda bloqueada permanente, el admin tambien,
        // para que nadie pueda seguir probando claves contra el
        // administrador. Si eso pasa, el bloqueo se levanta con el codigo
        // de recuperacion (ver HUELLA_RECUPERACION).
        private val BLOQUEOS_MINUTOS = longArrayOf(20, 60, 240, 720, 1440)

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
                "creado TEXT NOT NULL, " +
                "rol TEXT NOT NULL DEFAULT 'comun', " +
                "intentos INTEGER NOT NULL DEFAULT 0, " +
                "bloqueos INTEGER NOT NULL DEFAULT 0, " +
                "bloqueado_hasta INTEGER NOT NULL DEFAULT 0, " +
                "permanente INTEGER NOT NULL DEFAULT 0)"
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

        // Usuarios de fabrica: el administrador y un usuario comun de
        // prueba, ambos con su clave ya hasheada. Si la tabla se vacia o
        // se borra, vuelven a crearse al reabrir la app.
        sembrarUsuario(db, "admin", HUELLA_ADMIN, ROL_ADMIN)
        sembrarUsuario(db, "invitado", HUELLA_INVITADO, ROL_COMUN)
    }

    // Crea una cuenta solo si todavia no existe (la uso para los usuarios
    // de fabrica). Si ya esta, no toca nada.
    private fun sembrarUsuario(db: SQLiteDatabase, nombre: String, huella: String, rol: String) {
        val existe = db.rawQuery(
            "SELECT 1 FROM usuarios WHERE usuario = ? COLLATE NOCASE",
            arrayOf(nombre)
        ).use { it.moveToFirst() }
        if (existe) return
        val valores = ContentValues().apply {
            put("usuario", nombre)
            put("huella", huella)
            put("creado", fechaActual())
            put("rol", rol)
        }
        db.insert("usuarios", null, valores)
    }

    override fun onUpgrade(db: SQLiteDatabase, vieja: Int, nueva: Int) {
        if (vieja < 2) {
            // Migracion a la version 2: agrego las columnas de rol y de
            // bloqueo con ALTER TABLE, sin borrar nada, asi se conservan
            // la bitacora y los usuarios que ya existian.
            db.execSQL("ALTER TABLE usuarios ADD COLUMN rol TEXT NOT NULL DEFAULT 'comun'")
            db.execSQL("ALTER TABLE usuarios ADD COLUMN intentos INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE usuarios ADD COLUMN bloqueos INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE usuarios ADD COLUMN bloqueado_hasta INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE usuarios ADD COLUMN permanente INTEGER NOT NULL DEFAULT 0")
            // El usuario de fabrica pasa a ser el administrador.
            db.execSQL("UPDATE usuarios SET rol = '$ROL_ADMIN' WHERE usuario = 'admin'")
        }
        if (vieja < 3) {
            // Version 3: agrego el usuario comun de prueba por si la app
            // se actualizo desde una version que no lo tenia.
            sembrarUsuario(db, "invitado", HUELLA_INVITADO, ROL_COMUN)
        }
    }

    // ------------------------------------------------------------------
    // Autenticacion y bloqueo por intentos fallidos
    // ------------------------------------------------------------------

    /**
     * Valido un login contra la tabla de usuarios. Primero busco la fila
     * del usuario; si no existe devuelvo false sin comparar nada, con el
     * mismo mensaje que una clave mala, para no revelar quien esta
     * registrado. La clave se hashea con la misma sal y ahi se compara.
     *
     * Si la clave esta mal, la base suma el intento: con MAX_INTENTOS
     * seguidos se bloquea la cuenta y cada reincidencia sube el tiempo
     * (ver BLOQUEOS_MINUTOS) hasta el bloqueo permanente. Todo queda
     * guardado en la base, asi el bloqueo sobrevive aunque se cierre la
     * app.
     */
    fun intentIngreso(usuario: String, clave: String): ResultadoIngreso {
        val user = usuario.trim()
        if (user.isEmpty() || clave.isEmpty()) return ResultadoIngreso(valido = false)

        val db = writableDatabase
        val fila = db.query(
            "usuarios",
            arrayOf("huella", "rol", "intentos", "bloqueos", "bloqueado_hasta", "permanente"),
            "usuario = ?",
            arrayOf(user),
            null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                FilaUsuario(
                    huella = cursor.getString(0),
                    rol = cursor.getString(1),
                    intentos = cursor.getInt(2),
                    bloqueos = cursor.getInt(3),
                    bloqueadoHasta = cursor.getLong(4),
                    permanente = cursor.getInt(5) > 0
                )
            } else null
        }
        if (fila == null) return ResultadoIngreso(valido = false)

        val ahora = System.currentTimeMillis()

        // Cuentas bloqueadas: ni se compara la clave.
        if (fila.permanente) {
            return ResultadoIngreso(valido = false, permanente = true, rol = fila.rol)
        }
        if (fila.bloqueadoHasta > ahora) {
            return ResultadoIngreso(
                valido = false,
                bloqueadoHasta = fila.bloqueadoHasta,
                rol = fila.rol,
                minutos = (fila.bloqueadoHasta - ahora + 59_999) / 60_000
            )
        }

        if (Credenciales.coincide(clave, fila.huella)) {
            // Clave correcta: los intentos fallidos vuelven a cero.
            db.execSQL(
                "UPDATE usuarios SET intentos = 0, bloqueado_hasta = 0 WHERE usuario = ?",
                arrayOf(user)
            )
            return ResultadoIngreso(valido = true, rol = fila.rol)
        }

        // Clave mala: sumo el intento y veo si ya toca bloquear.
        val nuevosIntentos = fila.intentos + 1
        if (nuevosIntentos < MAX_INTENTOS) {
            db.execSQL(
                "UPDATE usuarios SET intentos = ? WHERE usuario = ?",
                arrayOf(nuevosIntentos, user)
            )
            return ResultadoIngreso(valido = false, intentos = nuevosIntentos, rol = fila.rol)
        }

        // Llegue al maximo: aplico el bloqueo que corresponde a este nivel.
        // Tambien el admin llega al permanente, asi nadie puede seguir
        // probando claves contra el administrador; quien lo necesite lo
        // levanta con el codigo de recuperacion.
        val nivel = fila.bloqueos + 1
        val pasoElUltimoNivel = nivel > BLOQUEOS_MINUTOS.size
        val permanente = pasoElUltimoNivel
        if (permanente) {
            db.execSQL(
                "UPDATE usuarios SET intentos = 0, bloqueos = ?, permanente = 1, " +
                    "bloqueado_hasta = 0 WHERE usuario = ?",
                arrayOf(nivel, user)
            )
            return ResultadoIngreso(valido = false, permanente = true, rol = fila.rol)
        }
        val minutos = if (pasoElUltimoNivel) {
            BLOQUEOS_MINUTOS.last()
        } else {
            BLOQUEOS_MINUTOS[nivel - 1]
        }
        val hasta = ahora + minutos * 60_000L
        db.execSQL(
            "UPDATE usuarios SET intentos = 0, bloqueos = ?, bloqueado_hasta = ? " +
                "WHERE usuario = ?",
            arrayOf(nivel, hasta, user)
        )
        return ResultadoIngreso(
            valido = false,
            bloqueadoHasta = hasta,
            rol = fila.rol,
            minutos = minutos
        )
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
    // Administracion de usuarios (rol admin)
    // ------------------------------------------------------------------

    /** Todos los usuarios con su rol, sus intentos y su estado de bloqueo. */
    fun usuariosGestion(): List<UsuarioGestion> {
        val salida = mutableListOf<UsuarioGestion>()
        readableDatabase.rawQuery(
            "SELECT usuario, rol, intentos, bloqueos, bloqueado_hasta, permanente " +
                "FROM usuarios ORDER BY CASE WHEN rol = '$ROL_ADMIN' THEN 0 ELSE 1 END, usuario",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                salida.add(
                    UsuarioGestion(
                        usuario = cursor.getString(0),
                        rol = cursor.getString(1),
                        intentos = cursor.getInt(2),
                        bloqueos = cursor.getInt(3),
                        bloqueadoHasta = cursor.getLong(4),
                        permanente = cursor.getInt(5) > 0
                    )
                )
            }
        }
        return salida
    }

    /**
     * Crea una cuenta nueva con rol admin o comun. Devuelve un mensaje de
     * error, o null si salio bien. La clave se guarda hasheada con la misma
     * sal que las demas.
     */
    fun crearUsuario(usuario: String, clave: String, rol: String): String? {
        val user = usuario.trim()
        if (user.isEmpty()) return "Escriba el nombre del usuario"
        if (clave.length < 6) return "La clave debe tener al menos 6 caracteres"
        if (rol != ROL_ADMIN && rol != ROL_COMUN) return "Rol no valido"

        val db = writableDatabase
        val existe = db.rawQuery(
            "SELECT 1 FROM usuarios WHERE usuario = ? COLLATE NOCASE",
            arrayOf(user)
        ).use { it.moveToFirst() }
        if (existe) return "Ya existe un usuario con ese nombre"

        val valores = ContentValues().apply {
            put("usuario", user)
            put("huella", Credenciales.huella(clave))
            put("creado", fechaActual())
            put("rol", rol)
        }
        db.insert("usuarios", null, valores)
        return null
    }

    /** Bloqueo a mano desde el panel de administracion. */
    fun bloquearUsuario(usuario: String) {
        writableDatabase.execSQL(
            "UPDATE usuarios SET permanente = 1, bloqueado_hasta = 0 WHERE usuario = ?",
            arrayOf(usuario)
        )
    }

    /**
     * Desbloqueo desde el panel: ademas de levantar el bloqueo, limpio los
     * intentos y la escalera para que la cuenta vuelva a quedar como nueva.
     */
    fun desbloquearUsuario(usuario: String) {
        writableDatabase.execSQL(
            "UPDATE usuarios SET permanente = 0, bloqueado_hasta = 0, intentos = 0, " +
                "bloqueos = 0 WHERE usuario = ?",
            arrayOf(usuario)
        )
    }

    /**
     * Levanta el bloqueo de una cuenta con el codigo de recuperacion de
     * fabrica. El codigo se compara hasheado, igual que las claves, y solo
     * desbloquea: no entra a la app. Devuelve true si el codigo era valido
     * y la cuenta existia. Ademas le limpia los intentos y la escalera
     * para que quede como nueva.
     */
    fun recuperarAcceso(usuario: String, codigo: String): Boolean {
        val user = usuario.trim()
        if (user.isEmpty() || codigo.isEmpty()) return false
        if (!Credenciales.coincide(codigo, HUELLA_RECUPERACION)) return false

        val db = writableDatabase
        val existe = db.rawQuery(
            "SELECT 1 FROM usuarios WHERE usuario = ? COLLATE NOCASE",
            arrayOf(user)
        ).use { it.moveToFirst() }
        if (!existe) return false

        db.execSQL(
            "UPDATE usuarios SET permanente = 0, bloqueado_hasta = 0, intentos = 0, " +
                "bloqueos = 0 WHERE usuario = ? COLLATE NOCASE",
            arrayOf(user)
        )
        return true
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

/** Fila de la tabla usuarios, tal como la leo para validar el ingreso. */
private data class FilaUsuario(
    val huella: String,
    val rol: String,
    val intentos: Int,
    val bloqueos: Int,
    val bloqueadoHasta: Long,
    val permanente: Boolean
)

/**
 * Resultado de intentar ingresar. La pantalla de login usa estos datos
 * para armar el mensaje: clave mala (con cuantos intentos quedan), cuenta
 * bloqueada por un tiempo o cuenta bloqueada permanente.
 */
data class ResultadoIngreso(
    val valido: Boolean,
    val rol: String = BaseDatos.ROL_COMUN,
    val intentos: Int = 0,
    val bloqueadoHasta: Long = 0L,
    val permanente: Boolean = false,
    val minutos: Long = 0L
)

/** Usuario tal como lo muestra la pantalla de administracion. */
data class UsuarioGestion(
    val usuario: String,
    val rol: String,
    val intentos: Int,
    val bloqueos: Int,
    val bloqueadoHasta: Long,
    val permanente: Boolean
) {
    /** true si la cuenta no puede ingresar ahora mismo. */
    fun estaBloqueado(): Boolean =
        permanente || bloqueadoHasta > System.currentTimeMillis()

    /** Hora a la que se levanta el bloqueo temporal ("15:30"). */
    fun horaDeDesbloqueo(): String {
        val formato = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        return formato.format(java.util.Date(bloqueadoHasta))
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
