package com.example.accesorfid

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.example.accesorfid.bluetooth.EstadoConexion
import com.example.accesorfid.bluetooth.ServicioBluetooth
import com.example.accesorfid.bluetooth.ServidorBluetooth
import com.example.accesorfid.datos.BaseDatos
import com.example.accesorfid.datos.EventoGuardado
import java.util.concurrent.Executors

// Estado global de la app. Uso un ViewModel porque sobrevive a cuando el
// usuario gira el celular, asi no se pierde la conexion Bluetooth ni el
// historial. Lo importante queda en SQLite (clase BaseDatos).
class EstadoAplicacion(app: Application) : AndroidViewModel(app) {

    // ---------------------------------------------------------------
    // Sesion
    // ---------------------------------------------------------------
    var sesionIniciada by mutableStateOf(false)
        private set

    var usuario by mutableStateOf("")
        private set

    var claveIngresada by mutableStateOf("")

    var usuarioIngresado by mutableStateOf("")

    var errorLogin by mutableStateOf(false)

    // ---------------------------------------------------------------
    // Conexion Bluetooth
    // ---------------------------------------------------------------
    var estadoConexion by mutableStateOf(EstadoConexion.DESCONECTADO)
        private set

    /** Estado del servidor Bluetooth (para el segundo celular). */
    var estadoServidor by mutableStateOf(EstadoConexion.DESCONECTADO)
        private set

    var nombreDispositivo by mutableStateOf("")
        private set

    var bluetoothEncendido by mutableStateOf(false)
        private set

    // ---------------------------------------------------------------
    // Datos recibidos del Arduino (RFID)
    // ---------------------------------------------------------------
    /** Ultimo UID de tarjeta leido. */
    var ultimoUid by mutableStateOf("---")
        private set

    /** Ultimo estado de la puerta reportado por el Arduino. */
    var puertaAbierta by mutableStateOf(false)
        private set

    /** Ultimo resultado de validacion de tarjeta. */
    var ultimoResultado by mutableStateOf("Esperando lectura...")
        private set

    /** Bitacora en vivo que se muestra en pantalla (lo mas reciente arriba). */
    val bitacora = mutableStateListOf<String>()

    // ---------------------------------------------------------------
    // Historial guardado en SQLite (consulta de datos)
    // ---------------------------------------------------------------
    /** Cuantos eventos hay guardados en la base. */
    var eventosGuardados by mutableStateOf(0)
        private set

    /** Texto escrito en el buscador de historial. */
    var busquedaBitacora by mutableStateOf("")

    /** Filtro por tipo elegido con los chips: Todos, Acceso, Comando, Sistema. */
    var filtroBitacora by mutableStateOf("Todos")

    /** Resultados de la ultima consulta al historial. */
    val eventosHistorial = mutableStateListOf<EventoGuardado>()

    // ---------------------------------------------------------------
    // Comandos que la app envia al Arduino
    // ---------------------------------------------------------------
    /** Angulo seleccionado con el slider para el servomotor. */
    var anguloServo by mutableStateOf(90f)

    /** Interruptor de la lampara de la puerta. */
    var lamparaEncendida by mutableStateOf(false)

    /** Modo de operacion elegido con los radio buttons. */
    var modoOperacion by mutableStateOf("Manual")

    /** Dato escrito por el usuario para enviarlo al Arduino. */
    var datoASender by mutableStateOf("")

    /** Ultimo comando efectivamente enviado (para confirmar en pantalla). */
    var ultimoComandoEnviado by mutableStateOf("ninguno")
        private set

    // ---------------------------------------------------------------
    // Base de datos local (SQLite)
    // ---------------------------------------------------------------
    private val base = BaseDatos(getApplication())

    // Un solo hilo para leer y escribir la base, asi no se pisan y la
    // pantalla nunca se traba esperando el disco.
    private val hiloBase = Executors.newSingleThreadExecutor()

    // ---------------------------------------------------------------
    // Servicio Bluetooth
    // ---------------------------------------------------------------
    private val servicio: ServicioBluetooth = ServicioBluetooth(
        contexto = getApplication(),
        alRecibirLinea = { linea -> procesarLineaRecibida(linea) },
        alCambiarEstado = { nuevo ->
            val anterior = estadoConexion
            estadoConexion = nuevo
            // Apunto la reconexion automatica para que se note en la bitacora.
            when {
                nuevo == EstadoConexion.RECONECTANDO && anterior != EstadoConexion.RECONECTANDO ->
                    registrarEvento("Reconectando con el modulo HC-05...", BaseDatos.TIPO_SISTEMA)
                nuevo == EstadoConexion.CONECTADO && anterior == EstadoConexion.RECONECTANDO ->
                    registrarEvento("Conexion restablecida automaticamente", BaseDatos.TIPO_SISTEMA)
            }
        }
    )

    // Servidor que deja que un segundo celular se conecte a este
    private val servidor: ServidorBluetooth = ServidorBluetooth(
        contexto = getApplication(),
        alRecibirLinea = { linea -> procesarLineaDelSegundoCelular(linea) },
        alCambiarEstado = { nuevo -> estadoServidor = nuevo }
    )

    /** Reconexion automatica activada por el usuario (guardada en preferencias). */
    var reconexionAutomatica by mutableStateOf(servicio.reconexionActivada())
        private set

    fun servicioBluetooth(): ServicioBluetooth = servicio

    fun servidorBluetooth(): ServidorBluetooth = servidor

    init {
        // Apenas se crea la app cuento los eventos guardados para el contador.
        hiloBase.execute {
            eventosGuardados = base.contarEventos()
        }
        registrarEvento("Aplicacion iniciada", BaseDatos.TIPO_SISTEMA)
    }

    // ---------------------------------------------------------------
    // Acciones de sesion
    // ---------------------------------------------------------------
    // Valido el login contra la tabla de usuarios de SQLite. La clave no se
    // compara tal cual: primero la paso a huella SHA-256 y comparo esa contra
    // la que esta guardada en la base.
    fun ingresar(usuario: String, clave: String) {
        if (base.usuarioValido(usuario, clave)) {
            sesionIniciada = true
            this.usuario = usuario.trim()
            usuarioIngresado = ""
            claveIngresada = ""
            errorLogin = false
            // Primero registro la sesion y despues recargo el historial, asi
            // el inicio tambien aparece en la bitacora.
            registrarEvento("Sesion iniciada por ${usuario.trim()}", BaseDatos.TIPO_SESION)
            cargarHistorial()
            // Si quedo guardado un modulo HC-05, la app se reconecta sola.
            intentarReconexionAutomatica()
        } else {
            errorLogin = true
            // Se registra el intento fallido (sin la clave) como auditoria.
            val quién = usuario.trim().ifEmpty { "(sin usuario)" }
            registrarEvento("Intento de sesion fallido para $quién", BaseDatos.TIPO_SESION)
        }
    }

    fun salir() {
        servicio.desconectar()
        sesionIniciada = false
        usuario = ""
        usuarioIngresado = ""
        claveIngresada = ""
    }

    // ---------------------------------------------------------------
    // Historial guardado (consulta de datos en SQLite)
    // ---------------------------------------------------------------
    // Cargo lo ultimo del historial al iniciar sesion, para que la bitacora
    // muestre tambien lo de sesiones anteriores.
    private fun cargarHistorial() {
        hiloBase.execute {
            val guardados = base.consultarEventos(limite = 50)
            val contados = base.contarEventos()
            // Se agrega lo mas reciente primero, igual que la bitacora en vivo.
            bitacora.clear()
            guardados.forEach { bitacora.add(it.enPantalla()) }
            eventosGuardados = contados
        }
    }

    // Busco en los eventos segun el texto y el filtro elegidos. Va en el
    // hilo de la base para no trabar la pantalla.
    fun buscarEnHistorial() {
        val texto = busquedaBitacora.trim()
        val tipo = when (filtroBitacora) {
            "Accesos" -> BaseDatos.TIPO_ACCESO
            "Comandos" -> BaseDatos.TIPO_COMANDO
            "Sistema" -> BaseDatos.TIPO_SISTEMA
            else -> null
        }
        hiloBase.execute {
            val encontrados = base.consultarEventos(
                texto = texto.ifEmpty { null },
                tipo = tipo,
                limite = 100
            )
            eventosHistorial.clear()
            eventosHistorial.addAll(encontrados)
        }
    }

    /** Vuelve a mostrar la bitacora en vivo (sale del modo busqueda). */
    fun limpiarBusqueda() {
        busquedaBitacora = ""
        filtroBitacora = "Todos"
        eventosHistorial.clear()
    }

    // ---------------------------------------------------------------
    // Acciones Bluetooth
    // ---------------------------------------------------------------
    fun refrescarBluetooth() {
        bluetoothEncendido = servicio.estaEncendido()
        // Si ya habia un modulo y la reconexion esta activada, se reconecta.
        intentarReconexionAutomatica()
    }

    fun conectarA(nombre: String, mac: String) {
        val manager = getApplication<Application>()
            .getSystemService(android.content.Context.BLUETOOTH_SERVICE)
                as android.bluetooth.BluetoothManager
        val disp = manager.adapter?.getRemoteDevice(mac) ?: return
        nombreDispositivo = nombre
        servicio.conectar(disp)
        registrarEvento("Conectando a $nombre", BaseDatos.TIPO_SISTEMA)
    }

    fun desconectar() {
        servicio.desconectar()
        nombreDispositivo = ""
        registrarEvento("Desconexion manual", BaseDatos.TIPO_SISTEMA)
    }

    // Intento conectarme sola con el ultimo modulo usado; devuelvo true si
    // de verdad lance el intento. Lo probe unas veces y asi me funciono.
    fun intentarReconexionAutomatica(): Boolean {
        if (!reconexionAutomatica) return false
        if (servicio.macRecordada == null) return false
        if (!servicio.estaEncendido()) return false
        if (!permisoBluetoothConcedido()) return false
        val actual = estadoConexion
        if (actual == EstadoConexion.CONECTADO ||
            actual == EstadoConexion.CONECTANDO ||
            actual == EstadoConexion.RECONECTANDO
        ) return false
        return servicio.conectarRecordado()
    }

    /** Activa o apaga la reconexion automatica (se guarda para la proxima vez). */
    fun cambiarReconexionAutomatica(activa: Boolean) {
        reconexionAutomatica = activa
        servicio.cambiarReconexionAutomatica(activa)
        registrarEvento(
            if (activa) "Reconexion automatica activada" else "Reconexion automatica desactivada",
            BaseDatos.TIPO_SISTEMA
        )
    }

    private fun permisoBluetoothConcedido(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
    }

    // Activo el modo servidor para que un segundo celular con la app
    // VigiaRFID pueda conectarse a este telefono.
    fun iniciarServidor() {
        val manager = getApplication<Application>()
            .getSystemService(android.content.Context.BLUETOOTH_SERVICE)
                as android.bluetooth.BluetoothManager
        servidor.iniciar(manager.adapter)
        registrarEvento("Servidor Bluetooth activado", BaseDatos.TIPO_SISTEMA)
    }

    fun detenerServidor() {
        servidor.detener()
        registrarEvento("Servidor Bluetooth detenido", BaseDatos.TIPO_SISTEMA)
    }

    // ---------------------------------------------------------------
    // Acciones de comandos
    // ---------------------------------------------------------------
    fun enviarAngulo() {
        enviarComando("ANGULO:${anguloServo.toInt()}")
    }

    fun enviarLampara() {
        enviarComando(if (lamparaEncendida) "LAMPARA:ON" else "LAMPARA:OFF")
    }

    fun enviarModo() {
        enviarComando("MODO:$modoOperacion")
    }

    fun enviarDatoLibre() {
        val texto = datoASender.trim()
        if (texto.isEmpty()) return
        enviarComando("DATO:$texto")
        datoASender = ""
    }

    fun abrirPuerta() {
        enviarComando("PUERTA:ABRIR")
    }

    fun cerrarPuerta() {
        enviarComando("PUERTA:CERRAR")
    }

    private fun enviarComando(comando: String) {
        if (estadoConexion != EstadoConexion.CONECTADO) {
            registrarEvento("No se pudo enviar, sin conexion", BaseDatos.TIPO_COMANDO)
            return
        }
        servicio.enviar(comando)
        ultimoComandoEnviado = comando
        registrarEvento("Enviado: $comando", BaseDatos.TIPO_COMANDO)
    }

    // ---------------------------------------------------------------
    // Procesamiento de lo que llega del Arduino
    // ---------------------------------------------------------------
    // El Arduino envia lineas con formato CLAVE:VALOR, por ejemplo
    // UID:A4964302 o PUERTA:ABIERTA. Aqui las leo y actualizo la pantalla.
    private fun procesarLineaRecibida(linea: String) {
        val partes = linea.split(":", limit = 2)
        if (partes.size < 2) {
            registrarEvento(linea, BaseDatos.TIPO_SISTEMA)
            return
        }

        val clave = partes[0].trim().uppercase()
        val valor = partes[1].trim()

        when (clave) {
            "UID" -> {
                ultimoUid = valor
                registrarEvento("Tarjeta leida: $valor", BaseDatos.TIPO_ACCESO)
            }
            "PUERTA" -> {
                puertaAbierta = valor.equals("ABIERTA", ignoreCase = true)
                registrarEvento("Puerta $valor", BaseDatos.TIPO_ACCESO)
            }
            "RESULTADO" -> {
                ultimoResultado = if (valor.equals("OK", ignoreCase = true)) {
                    "Acceso concedido"
                } else {
                    "Tarjeta no autorizada"
                }
                registrarEvento("Validacion: $valor", BaseDatos.TIPO_ACCESO)
            }
            else -> registrarEvento(linea, BaseDatos.TIPO_SISTEMA)
        }
    }

    // Lo que llega del segundo celular. Solo lo muestro en la bitacora y no
    // lo reenvio, para que no se devuelvan el mismo mensaje sin parar.
    private fun procesarLineaDelSegundoCelular(linea: String) {
        val partes = linea.split(":", limit = 2)
        if (partes.size < 2) {
            agregarABitacora("Segundo celular: $linea", BaseDatos.TIPO_SISTEMA, false)
            return
        }
        val clave = partes[0].trim().uppercase()
        val valor = partes[1].trim()

        when (clave) {
            "COMANDO" -> {
                agregarABitacora("Segundo celular envio: $valor", BaseDatos.TIPO_COMANDO, false)
                // el segundo celular puede pedirnos abrir o cerrar la puerta
                if (estadoConexion == EstadoConexion.CONECTADO) {
                    servicio.enviar(valor)
                    ultimoComandoEnviado = valor
                }
            }
            "HOLA" -> agregarABitacora("Segundo celular conectado: $valor", BaseDatos.TIPO_SISTEMA, false)
            else -> agregarABitacora("Segundo celular: $linea", BaseDatos.TIPO_SISTEMA, false)
        }
    }

    fun registrarEvento(texto: String, tipo: String = BaseDatos.TIPO_SISTEMA) {
        agregarABitacora(texto, tipo, true)
    }

    // Agrego el evento a la bitacora de pantalla y lo guardo en SQLite. Si
    // reenviar es true y hay un segundo celular conectado, tambien se lo
    // mando para que lo vea en su pantalla.
    private fun agregarABitacora(texto: String, tipo: String, reenviar: Boolean) {
        val ahora = java.util.Date()
        val marca = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
            .format(ahora)
        val fecha = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(ahora)

        bitacora.add(0, "[$marca] $texto")
        // la bitacora en pantalla no debe crecer sin limite
        while (bitacora.size > 50) {
            bitacora.removeAt(bitacora.size - 1)
        }

        // Guardo en la base en un hilo aparte, si no me traba la pantalla.
        hiloBase.execute {
            try {
                base.guardarEvento(fecha, marca, tipo, texto)
                eventosGuardados = base.contarEventos()
            } catch (e: Exception) {
                android.util.Log.e("EstadoAplicacion", "No se pudo guardar el evento", e)
            }
        }

        if (reenviar && estadoServidor == EstadoConexion.CONECTADO) {
            servidor.enviar("EVENTO:$texto")
        }
    }

    override fun onCleared() {
        servidor.detener()
        servicio.desconectar()
        hiloBase.shutdown()
        super.onCleared()
    }
}
