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
import androidx.lifecycle.viewModelScope
import com.example.accesorfid.bluetooth.EstadoConexion
import com.example.accesorfid.bluetooth.ServicioBluetooth
import com.example.accesorfid.bluetooth.ServidorBluetooth
import com.example.accesorfid.datos.BaseDatos
import com.example.accesorfid.datos.EventoGuardado
import com.example.accesorfid.wifi.ClienteWifi
import com.example.accesorfid.wifi.ModoConexion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

// Estado global de la app. Uso un ViewModel porque sobrevive a cuando el
// usuario gira el celular, asi no se pierde la conexion Bluetooth ni el
// historial. Lo importante queda en SQLite (clase BaseDatos).
class EstadoAplicacion(app: Application) : AndroidViewModel(app) {

    companion object {
        // Maximo de claves malas seguidas antes de bloquear el ingreso.
        private const val MAX_INTENTOS = 3

        // Cuanto dura el bloqueo cuando se llega al maximo: 30 segundos.
        private const val BLOQUEO_MS = 30_000L
    }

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

    // Texto que se muestra debajo de los campos del login: avisa si la
    // clave esta mal, cuantos intentos quedan y si la cuenta esta bloqueada.
    var mensajeErrorLogin by mutableStateOf("")
        private set

    // Cuantos intentos fallidos seguidos llevo; vuelve a cero al entrar bien.
    private var intentosFallidos = 0

    // Hasta que momento (en milisegundos) esta bloqueado el ingreso.
    private var bloqueoHasta = 0L

    // Para que no se lancen dos cuentas regresivas al mismo tiempo.
    private var bloqueoEnCurso = false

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

    /**
     * Que vias esta usando la app para hablar con la puerta:
     * Bluetooth (HC-05) o WiFi (ESP32). Solo una a la vez.
     */
    var modoConexion by mutableStateOf(ModoConexion.BLUETOOTH)
        private set

    // ---------------------------------------------------------------
    // Conexion WiFi (ESP32)
    // ---------------------------------------------------------------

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

    // Cliente WiFi hacia el ESP32. Mismo esquema que el servicio
    // Bluetooth: recibe las lineas con el mismo procesador y avisa
    // los cambios de estado, asi la app funciona igual este
    // conectada por Bluetooth o por WiFi.
    private val clienteWifi: ClienteWifi = ClienteWifi(
        contexto = getApplication(),
        alRecibirLinea = { linea -> procesarLineaRecibida(linea) },
        alCambiarEstado = { nuevo ->
            val anterior = estadoConexion
            estadoConexion = nuevo
            when {
                nuevo == EstadoConexion.RECONECTANDO && anterior != EstadoConexion.RECONECTANDO ->
                    registrarEvento("Reconectando con el ESP32...", BaseDatos.TIPO_SISTEMA)
                nuevo == EstadoConexion.CONECTADO && anterior == EstadoConexion.RECONECTANDO ->
                    registrarEvento("Conexion WiFi restablecida", BaseDatos.TIPO_SISTEMA)
                nuevo == EstadoConexion.CONECTADO && anterior == EstadoConexion.CONECTANDO ->
                    registrarEvento("Conexion WiFi establecida con el ESP32", BaseDatos.TIPO_SISTEMA)
            }
        }
    )

    /** Direccion IP del ESP32 (la red propia del ESP32 es 192.168.4.1). */
    var ipEsp32 by mutableStateOf(clienteWifi.ipGuardada())

    /** Reconexion automatica activada por el usuario (guardada en preferencias). */
    var reconexionAutomatica by mutableStateOf(servicio.reconexionActivada())
        private set

    fun servicioBluetooth(): ServicioBluetooth = servicio

    fun servidorBluetooth(): ServidorBluetooth = servidor

    fun servicioWifi(): ClienteWifi = clienteWifi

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
    // la que esta guardada en la base. Ademas llevo la cuenta de los intentos
    // fallidos: si son 3 seguidos bloqueo el ingreso 30 segundos, para que
    // nadie pueda estar probando claves sin parar.
    fun ingresar(usuario: String, clave: String) {
        // Mientras dure el bloqueo ni siquiera reviso la clave.
        if (System.currentTimeMillis() < bloqueoHasta) {
            errorLogin = true
            mensajeErrorLogin = "Cuenta bloqueada por intentos fallidos, espera " +
                "${segundosDeBloqueo()} segundos"
            registrarEvento("Ingreso bloqueado, la cuenta esta en espera", BaseDatos.TIPO_SESION)
            return
        }

        if (base.usuarioValido(usuario, clave)) {
            sesionIniciada = true
            this.usuario = usuario.trim()
            usuarioIngresado = ""
            claveIngresada = ""
            errorLogin = false
            mensajeErrorLogin = ""
            // Entró bien, así que dejo los intentos fallidos en cero.
            intentosFallidos = 0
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
            intentosFallidos++
            if (intentosFallidos >= MAX_INTENTOS) {
                // Llegue al maximo: bloqueo el ingreso y arranco la cuenta
                // regresiva que va actualizando el mensaje en pantalla.
                bloqueoHasta = System.currentTimeMillis() + BLOQUEO_MS
                mensajeErrorLogin = "Cuenta bloqueada, espera ${segundosDeBloqueo()} segundos"
                registrarEvento(
                    "Cuenta bloqueada tras $MAX_INTENTOS intentos fallidos",
                    BaseDatos.TIPO_SESION
                )
                arrancarCuentaBloqueo()
            } else {
                val faltan = MAX_INTENTOS - intentosFallidos
                mensajeErrorLogin = "Usuario o contraseña incorrectos, te quedan " +
                    "$faltan intentos"
            }
        }
    }

    // Segundos que faltan para que se levante el bloqueo. Le sumo 999 antes
    // de dividir para que el 30.0 se muestre como 30 y no como 29.
    private fun segundosDeBloqueo(): Int {
        val restante = bloqueoHasta - System.currentTimeMillis()
        return ((restante + 999) / 1000).toInt().coerceAtLeast(1)
    }

    // Cuenta regresiva del bloqueo: cada segundo refresco el mensaje con los
    // segundos que faltan y, cuando se acaba, dejo el login como estaba
    // para que se pueda volver a intentar. Uso viewModelScope para que corra
    // en un hilo aparte y no congele la pantalla.
    private fun arrancarCuentaBloqueo() {
        if (bloqueoEnCurso) return
        bloqueoEnCurso = true
        viewModelScope.launch {
            while (System.currentTimeMillis() < bloqueoHasta) {
                mensajeErrorLogin = "Cuenta bloqueada, espera ${segundosDeBloqueo()} segundos"
                delay(1000)
            }
            // Se termino el bloqueo: limpio todo y vuelvo a dejar intentar.
            bloqueoHasta = 0L
            intentosFallidos = 0
            errorLogin = false
            mensajeErrorLogin = ""
            bloqueoEnCurso = false
        }
    }

    fun salir() {
        servicio.desconectar()
        clienteWifi.desconectar()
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
        // Si estaba en modo WiFi, corto esa via y vuelvo a Bluetooth
        if (modoConexion != ModoConexion.BLUETOOTH) {
            clienteWifi.desconectar()
            modoConexion = ModoConexion.BLUETOOTH
        }
        val manager = getApplication<Application>()
            .getSystemService(android.content.Context.BLUETOOTH_SERVICE)
                as android.bluetooth.BluetoothManager
        val disp = manager.adapter?.getRemoteDevice(mac) ?: return
        nombreDispositivo = nombre
        servicio.conectar(disp)
        registrarEvento("Conectando a $nombre", BaseDatos.TIPO_SISTEMA)
    }

    fun desconectar() {
        // Se corta la via que este activa: Bluetooth o WiFi
        when (modoConexion) {
            ModoConexion.BLUETOOTH -> servicio.desconectar()
            ModoConexion.WIFI -> clienteWifi.desconectar()
        }
        nombreDispositivo = ""
        registrarEvento("Desconexion manual", BaseDatos.TIPO_SISTEMA)
    }

    // ---------------------------------------------------------------
    // Acciones de la conexion WiFi (ESP32)
    // ---------------------------------------------------------------
    // Conecto con el ESP32 por su red PuertaWiFi. Si había una
    // conexion Bluetooth activa, se corta primero: solo puede
    // estar funcionando una via a la vez.
    fun conectarWifi(ip: String) {
        if (modoConexion != ModoConexion.WIFI) {
            servicio.desconectar()
            modoConexion = ModoConexion.WIFI
        }
        val direccion = ip.trim().ifEmpty { "192.168.4.1" }
        ipEsp32 = direccion
        clienteWifi.conectar(direccion)
        registrarEvento("Conectando por WiFi a $direccion", BaseDatos.TIPO_SISTEMA)
    }

    // Cambio el tipo de conexion elegido en la pantalla. Si había
    // algo conectado, se corta para no mezclar las dos vias.
    fun cambiarModoConexion(modo: ModoConexion) {
        if (modo == modoConexion) return
        when (modoConexion) {
            ModoConexion.BLUETOOTH -> servicio.desconectar()
            ModoConexion.WIFI -> clienteWifi.desconectar()
        }
        modoConexion = modo
        registrarEvento(
            if (modo == ModoConexion.WIFI) {
                "Modo de conexion: WiFi (ESP32)"
            } else {
                "Modo de conexion: Bluetooth"
            },
            BaseDatos.TIPO_SISTEMA
        )
    }

    // Intento conectarme sola con el ultimo modulo usado; devuelvo true si
    // de verdad lance el intento. Lo probe unas veces y asi me funciono.
    fun intentarReconexionAutomatica(): Boolean {
        // La reconexion automatica del Bluetooth solo aplica en
        // modo Bluetooth; el WiFi se reconecta solo desde su cliente.
        if (modoConexion == ModoConexion.WIFI) return false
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
        // El comando sale por la via que este activa ahora mismo
        val mandado = when (modoConexion) {
            ModoConexion.BLUETOOTH -> {
                servicio.enviar(comando)
                true
            }
            ModoConexion.WIFI -> clienteWifi.enviar(comando)
        }
        if (mandado) {
            ultimoComandoEnviado = comando
            registrarEvento("Enviado: $comando", BaseDatos.TIPO_COMANDO)
        } else {
            registrarEvento(
                "Comando $comando no disponible por WiFi con el ESP32 actual",
                BaseDatos.TIPO_COMANDO
            )
        }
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
                    when (modoConexion) {
                        ModoConexion.BLUETOOTH -> servicio.enviar(valor)
                        ModoConexion.WIFI -> clienteWifi.enviar(valor)
                    }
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
        clienteWifi.desconectar()
        hiloBase.shutdown()
        super.onCleared()
    }
}
