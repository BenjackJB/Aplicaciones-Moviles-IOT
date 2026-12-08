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
import com.example.accesorfid.datos.UsuarioGestion
import com.example.accesorfid.wifi.ClienteWifi
import com.example.accesorfid.wifi.ModoConexion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

// Estado global de la app. Uso un ViewModel porque sobrevive a cuando el
// usuario gira el celular, asi no se pierde la conexion Bluetooth ni el
// historial. Lo importante queda en SQLite (clase BaseDatos).
class EstadoAplicacion(app: Application) : AndroidViewModel(app) {

    // Claves malas seguidas y escalonado del bloqueo: estan en BaseDatos,
    // porque el conteo y el bloqueo se guardan en la base para que
    // sobrevivan si se cierra la app. La pantalla de login solo muestra
    // lo que devuelve intentIngreso().

    // ---------------------------------------------------------------
    // Sesion
    // ---------------------------------------------------------------
    var sesionIniciada by mutableStateOf(false)
        private set

    var usuario by mutableStateOf("")
        private set

    /** Rol con el que entro la sesion: admin o comun. */
    var rolSesion by mutableStateOf(BaseDatos.ROL_COMUN)
        private set

    var claveIngresada by mutableStateOf("")

    var usuarioIngresado by mutableStateOf("")

    var errorLogin by mutableStateOf(false)

    // Texto que se muestra debajo de los campos del login: avisa si la
    // clave esta mal, cuantos intentos quedan y si la cuenta esta bloqueada.
    var mensajeErrorLogin by mutableStateOf("")
        private set

    // Hasta que momento (en milisegundos) esta bloqueado el ingreso de la
    // cuenta que se esta intentando; lo usa la cuenta regresiva del login.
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
        },
        alAviso = { aviso -> registrarEvento(aviso, BaseDatos.TIPO_SISTEMA) }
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
    // la que esta guardada en la base. Si la clave esta mal, la base suma el
    // intento: con 3 seguidos bloquea la cuenta 20 minutos y cada
    // reincidencia sube el tiempo (1 h, 4 h, 12 h, 24 h) hasta el bloqueo
    // permanente. El bloqueo queda guardado, asi que sobrevive si se cierra
    // la app.
    fun ingresar(usuario: String, clave: String) {
        val r = base.intentIngreso(usuario, clave)
        when {
            r.valido -> {
                sesionIniciada = true
                this.usuario = usuario.trim()
                rolSesion = r.rol
                usuarioIngresado = ""
                claveIngresada = ""
                errorLogin = false
                mensajeErrorLogin = ""
                // Corto la cuenta regresiva si estaba corriendo.
                bloqueoHasta = 0L
                // Primero registro la sesion y despues recargo el historial, asi
                // el inicio tambien aparece en la bitacora.
                registrarEvento(
                    "Sesion iniciada por ${usuario.trim()} (rol ${r.rol})",
                    BaseDatos.TIPO_SESION
                )
                cargarHistorial()
                // Si quedo guardado un modulo HC-05, la app se reconecta sola.
                intentarReconexionAutomatica()
            }
            r.permanente -> {
                errorLogin = true
                bloqueoHasta = 0L
                mensajeErrorLogin =
                    "Cuenta bloqueada permanentemente, pida al administrador que la desbloquee"
                registrarEvento(
                    "Ingreso bloqueado: la cuenta esta bloqueada permanentemente",
                    BaseDatos.TIPO_SESION
                )
            }
            r.bloqueadoHasta > 0L -> {
                errorLogin = true
                bloqueoHasta = r.bloqueadoHasta
                mensajeErrorLogin = "Cuenta bloqueada, espera ${textoEspera()}"
                registrarEvento(
                    "Ingreso bloqueado por intentos fallidos, espera ${r.minutos} minutos",
                    BaseDatos.TIPO_SESION
                )
                arrancarCuentaBloqueo()
            }
            else -> {
                errorLogin = true
                bloqueoHasta = 0L
                val faltan = (BaseDatos.MAX_INTENTOS - r.intentos).coerceAtLeast(0)
                mensajeErrorLogin = if (faltan > 0) {
                    "Usuario o contraseña incorrectos, te quedan $faltan intentos"
                } else {
                    "Usuario o contraseña incorrectos"
                }
                // Se registra el intento fallido (sin la clave) como auditoria.
                val quien = usuario.trim().ifEmpty { "(sin usuario)" }
                registrarEvento("Intento de sesion fallido para $quien", BaseDatos.TIPO_SESION)
            }
        }
    }

    // Segundos que faltan para que se levante el bloqueo. Le sumo 999 antes
    // de dividir para que el 30.0 se muestre como 30 y no como 29.
    private fun segundosDeBloqueo(): Int {
        val restante = bloqueoHasta - System.currentTimeMillis()
        return ((restante + 999) / 1000).toInt().coerceAtLeast(1)
    }

    // ---------------------------------------------------------------
    // Recuperacion de acceso (codigo de fabrica)
    // ---------------------------------------------------------------
    // Si una cuenta quedo bloqueada permanente (le puede pasar hasta al
    // admin), quien tenga el codigo de recuperacion de fabrica puede
    // levantar el bloqueo desde el login. El codigo no sirve para entrar:
    // solo desbloquea la cuenta que este escrita en el campo de usuario.
    fun recuperarAcceso(codigo: String): Boolean {
        val ok = base.recuperarAcceso(usuarioIngresado, codigo)
        registrarEvento(
            if (ok) {
                "Bloqueo levantado con el codigo de recuperacion para " +
                    usuarioIngresado.trim().ifEmpty { "(sin usuario)" }
            } else {
                "Intento fallido de recuperacion de acceso"
            },
            BaseDatos.TIPO_SESION
        )
        if (ok) {
            // Limpio el aviso de error y la cuenta regresiva para que el
            // login quede listo para intentar ingresar.
            errorLogin = false
            mensajeErrorLogin = ""
            bloqueoHasta = 0L
        }
        return ok
    }

    // Espera restante en un formato legible: segundos, minutos u horas,
    // porque el bloqueo puede llegar a durar 24 horas.
    private fun textoEspera(): String {
        val seg = segundosDeBloqueo()
        return when {
            seg < 90 -> "$seg segundos"
            seg < 5400 -> "${(seg + 59) / 60} minutos"
            else -> "${(seg + 3599) / 3600} horas"
        }
    }

    // Cuenta regresiva del bloqueo: cada segundo refresco el mensaje con lo
    // que falta y, cuando se acaba, dejo el login como estaba para que se
    // pueda volver a intentar. Uso viewModelScope para que corra en un hilo
    // aparte y no congele la pantalla.
    private fun arrancarCuentaBloqueo() {
        if (bloqueoEnCurso) return
        bloqueoEnCurso = true
        viewModelScope.launch {
            while (System.currentTimeMillis() < bloqueoHasta) {
                mensajeErrorLogin = "Cuenta bloqueada, espera ${textoEspera()}"
                delay(1000)
            }
            // Se termino el bloqueo: limpio todo y vuelvo a dejar intentar.
            bloqueoHasta = 0L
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
        rolSesion = BaseDatos.ROL_COMUN
        usuarioIngresado = ""
        claveIngresada = ""
        usuariosGestion.clear()
        mensajeGestion = ""
    }

    // ---------------------------------------------------------------
    // Administracion de usuarios (solo para el rol admin)
    // ---------------------------------------------------------------
    /** Lista de usuarios con su rol y su bloqueo, para el panel de admin. */
    val usuariosGestion = mutableStateListOf<UsuarioGestion>()

    /** Ultimo resultado de una accion sobre los usuarios (crear, bloquear...). */
    var mensajeGestion by mutableStateOf("")
        private set

    /** Vuelve a leer la lista de usuarios desde la base. */
    fun recargarUsuarios() {
        hiloBase.execute { refrescarListaUsuarios() }
    }

    /** Crea una cuenta nueva con rol admin o comun. */
    fun crearUsuario(nombre: String, clave: String, rol: String) {
        hiloBase.execute {
            val error = base.crearUsuario(nombre, clave, rol)
            mensajeGestion = error ?: "Usuario \"$nombre\" creado correctamente"
            if (error == null) {
                registrarEvento("Usuario $nombre creado con rol $rol", BaseDatos.TIPO_SESION)
            }
            refrescarListaUsuarios()
        }
    }

    /** Bloquea una cuenta comun desde el panel: ya no puede ingresar. */
    fun bloquearUsuario(nombre: String) {
        hiloBase.execute {
            base.bloquearUsuario(nombre)
            mensajeGestion = "Usuario $nombre bloqueado"
            registrarEvento("El administrador bloqueo a $nombre", BaseDatos.TIPO_SESION)
            refrescarListaUsuarios()
        }
    }

    /** Desbloquea una cuenta y le limpia los intentos fallidos. */
    fun desbloquearUsuario(nombre: String) {
        hiloBase.execute {
            base.desbloquearUsuario(nombre)
            mensajeGestion = "Usuario $nombre desbloqueado"
            registrarEvento("El administrador desbloqueo a $nombre", BaseDatos.TIPO_SESION)
            refrescarListaUsuarios()
        }
    }

    /** Borra el mensaje de resultado que quedo en pantalla. */
    fun limpiarMensajeGestion() {
        mensajeGestion = ""
    }

    // Leo la lista de usuarios; va siempre en el hilo de la base.
    private fun refrescarListaUsuarios() {
        val lista = base.usuariosGestion()
        usuariosGestion.clear()
        usuariosGestion.addAll(lista)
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
            "Sesiones" -> BaseDatos.TIPO_SESION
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
