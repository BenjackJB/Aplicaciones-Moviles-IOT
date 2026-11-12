package com.example.vigiarfid

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.example.vigiarfid.bluetooth.ClienteBluetooth
import com.example.vigiarfid.bluetooth.EstadoConexion

/**
 * Estado de la app VigiaRFID. Aquí guardo todo lo que la pantalla necesita:
 * si estoy conectado, si la puerta está abierta y la bitácora de eventos.
 * Esta app no se conecta al Arduino, sino al otro celular.
 */
class EstadoVigia(app: Application) : AndroidViewModel(app) {

    var estadoConexion by mutableStateOf(EstadoConexion.DESCONECTADO)
        private set

    var nombrePrincipal by mutableStateOf("")
        private set

    var bluetoothEncendido by mutableStateOf(false)
        private set

    /** Último estado de la puerta que llegó del celular principal. */
    var puertaAbierta by mutableStateOf(false)
        private set

    /** Último evento recibido, para mostrarlo destacado. */
    var ultimoEvento by mutableStateOf("Esperando información...")

    /** Bitácora de eventos recibidos. */
    val bitacora = mutableStateListOf<String>()

    // Creo el cliente Bluetooth una sola vez. Cuando cambia el estado lo
    // anoto y, si fue una reconexión, lo registro en la bitácora para que
    // se pueda ver cuándo se cortó y cuándo volvió.
    private val cliente: ClienteBluetooth = ClienteBluetooth(
        contexto = getApplication(),
        alRecibirLinea = { linea -> procesarLinea(linea) },
        alCambiarEstado = { nuevo ->
            val anterior = estadoConexion
            estadoConexion = nuevo
            // Se anota en la bitacora cuando hay una reconexion automatica.
            when {
                nuevo == EstadoConexion.RECONECTANDO && anterior != EstadoConexion.RECONECTANDO ->
                    registrar("Reconectando con el celular principal...")
                nuevo == EstadoConexion.CONECTADO && anterior == EstadoConexion.RECONECTANDO ->
                    registrar("Conexión restablecida automáticamente")
            }
        }
    )

    /** Reconexión automática activada por el usuario. */
    var reconexionAutomatica by mutableStateOf(cliente.reconexionActivada())
        private set

    fun clienteBluetooth(): ClienteBluetooth = cliente

    init {
        bitacora.add("Aplicación vigía iniciada")
    }

    fun refrescarBluetooth() {
        bluetoothEncendido = cliente.estaEncendido()
        // Si ya habia un celular principal guardado, se reconecta sola.
        intentarReconexionAutomatica()
    }

    // Me conecto con el que eligió el usuario: de la lista o con la MAC a mano.
    fun conectarA(nombre: String, mac: String) {
        val manager = getApplication<Application>()
            .getSystemService(android.content.Context.BLUETOOTH_SERVICE)
                as android.bluetooth.BluetoothManager
        val disp = manager.adapter?.getRemoteDevice(mac) ?: return
        nombrePrincipal = nombre
        cliente.conectar(disp)
    }

    fun desconectar() {
        cliente.desconectar()
        nombrePrincipal = ""
    }

    /**
     * Intenta reconectarse solo con la MAC guardada. Devuelve true si de
     * verdad lanzó el intento; si no, la pantalla no hace nada más.
     */
    fun intentarReconexionAutomatica(): Boolean {
        if (!reconexionAutomatica) return false
        if (cliente.macRecordada == null) return false
        if (!cliente.estaEncendido()) return false
        val actual = estadoConexion
        if (actual == EstadoConexion.CONECTADO ||
            actual == EstadoConexion.CONECTANDO ||
            actual == EstadoConexion.RECONECTANDO
        ) return false
        return cliente.conectarRecordado()
    }

    /** Activa o apaga la reconexión automática (queda guardada). */
    fun cambiarReconexionAutomatica(activa: Boolean) {
        reconexionAutomatica = activa
        cliente.cambiarReconexionAutomatica(activa)
        registrar(
            if (activa) "Reconexion automatica activada" else "Reconexion automatica desactivada"
        )
    }

    // Estos dos son los que llaman los botones de la pantalla: mandan el
    // comando al celular principal y lo anotan en la bitácora.
    fun pedirAbrirPuerta() {
        cliente.enviar("COMANDO:PUERTA:ABRIR")
        registrar("Pedido enviado: abrir puerta")
    }

    fun pedirCerrarPuerta() {
        cliente.enviar("COMANDO:PUERTA:CERRAR")
        registrar("Pedido enviado: cerrar puerta")
    }

    /**
     * Formato que llega del celular principal: EVENTO:texto
     * También puede llegar SERVIDOR:LISTO cuando me conecto.
     * Si la línea no trae los dos puntos, la registro tal cual.
     */
    private fun procesarLinea(linea: String) {
        val partes = linea.split(":", limit = 2)
        if (partes.size < 2) {
            registrar(linea)
            return
        }

        val clave = partes[0].trim().uppercase()
        val valor = partes[1].trim()

        when (clave) {
            "SERVIDOR" -> registrar("Conectado al celular principal")
            "EVENTO" -> {
                ultimoEvento = valor
                registrar(valor)
                // si el evento dice que la puerta cambio, actualizamos el indicador
                val v = valor.lowercase()
                when {
                    v.contains("puerta abierta") -> puertaAbierta = true
                    v.contains("puerta cerrada") -> puertaAbierta = false
                }
            }
            else -> registrar(linea)
        }
    }

    // Agrega a la bitácora con la hora. Me quedo solo con los últimos 50
    // mensajes para que la lista no crezca sin límite.
    private fun registrar(texto: String) {
        val marca = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
            .format(java.util.Date())
        bitacora.add(0, "[$marca] $texto")
        while (bitacora.size > 50) {
            bitacora.removeAt(bitacora.size - 1)
        }
    }

    override fun onCleared() {
        cliente.desconectar()
        super.onCleared()
    }
}
