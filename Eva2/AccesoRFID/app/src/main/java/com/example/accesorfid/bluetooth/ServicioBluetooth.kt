package com.example.accesorfid.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Log
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

// Estados posibles de la conexion con el modulo HC-05.
enum class EstadoConexion {
    DESCONECTADO,
    CONECTANDO,
    CONECTADO,
    /** Intentando reconectar solo, sin intervencion del usuario. */
    RECONECTANDO,
    ERROR
}

// Aqui esta la conexion Bluetooth Clasico (SPP) hacia el modulo HC-05. El
// HC-05 usa un UUID fijo del perfil SPP, asi que cualquier modulo de estos
// lo expone. Tambien guardo la ultima MAC usada y, si deje activada la
// reconexion, vuelvo a conectarme sola si la conexion se cae.
class ServicioBluetooth(
    private val contexto: Context,
    private val alRecibirLinea: (String) -> Unit,
    private val alCambiarEstado: (EstadoConexion) -> Unit
) {

    companion object {
        private const val TAG = "ServicioBluetooth"
        private const val NOMBRE_SERVICIO = "AccesoRFID_SPP"

        // UUID estandar del perfil SPP usado por los modulos HC-05
        val UUID_SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        // Nombre del archivo de preferencias y sus llaves
        private const val PREFERENCIAS = "acceso_rf_id"
        private const val LLAVE_MAC = "ultima_mac"
        private const val LLAVE_RECONEXION = "reconexion_automatica"

        // Cuanto espera entre intentos de reconexion
        private const val ESPERA_MS = 3000L
    }

    // Con esto me acuerdo de la MAC y de la reconexion aunque cierre la app.
    private val preferencias =
        contexto.getSharedPreferences(PREFERENCIAS, Context.MODE_PRIVATE)

    private val adaptador: BluetoothAdapter? by lazy {
        val manager = contexto.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        manager.adapter
    }

    // Lo que uso para hablar con el modulo: socket, hilos y salida de datos.
    private var socket: BluetoothSocket? = null
    private var hiloLectura: HiloLectura? = null
    private var hiloConexion: Thread? = null
    private var salida: OutputStream? = null

    /** Ultimo dispositivo al que se intento conectar (HC-05). */
    @Volatile
    private var dispositivoObjetivo: BluetoothDevice? = null

    /**
     * Si es true, la app quiere mantenerse conectada y debe reconectar sola.
     * Se pone en false cuando el usuario desconecta a mano.
     */
    @Volatile
    private var reconexionDeseada = false

    @Volatile
    private var hiloReconexionVivo = false

    private var hiloReconexion: Thread? = null

    /** Direccion MAC del ultimo modulo HC-05 usado (null si nunca se conecto). */
    val macRecordada: String?
        get() = preferencias.getString(LLAVE_MAC, null)

    /** Devuelve true si la reconexion automatica esta activada. */
    fun reconexionActivada(): Boolean =
        preferencias.getBoolean(LLAVE_RECONEXION, true)

    /** Activa o apaga la reconexion automatica (queda guardada). */
    fun cambiarReconexionAutomatica(activa: Boolean) {
        preferencias.edit().putBoolean(LLAVE_RECONEXION, activa).apply()
        if (!activa) {
            // Si estaba reintentando, se corta el ciclo de inmediato.
            hiloReconexionVivo = false
            hiloReconexion?.interrupt()
            if (socket?.isConnected != true) {
                alCambiarEstado(EstadoConexion.DESCONECTADO)
            }
        }
    }

    /** Devuelve true si el Bluetooth del celular esta encendido. */
    fun estaEncendido(): Boolean = adaptador?.isEnabled == true

    /** Devuelve el adaptador para mostrar la direccion MAC en pantalla. */
    fun direccionLocal(): String = adaptador?.address ?: "no disponible"

    /** Devuelve solo los dispositivos que ya estan vinculados (emparejados). */
    @SuppressLint("MissingPermission")
    fun dispositivosVinculados(): List<BluetoothDevice> {
        return try {
            adaptador?.bondedDevices?.toList() ?: emptyList()
        } catch (e: SecurityException) {
            Log.e(TAG, "Sin permiso BLUETOOTH_CONNECT", e)
            emptyList()
        }
    }

    // Me conecto al modulo HC-05 que eligio el usuario y guardo su MAC,
    // asi despues no tengo que volver a elegirlo.
    fun conectar(dispositivo: BluetoothDevice) {
        dispositivoObjetivo = dispositivo
        preferencias.edit().putString(LLAVE_MAC, dispositivo.address).apply()
        reconexionDeseada = true
        intentarConexion(dispositivo, automatica = false)
    }

    // Me reconecto con el ultimo modulo usado, sin que nadie lo pida.
    // Devuelvo false si no hay MAC guardada o si ya estoy conectado.
    fun conectarRecordado(): Boolean {
        val direccion = macRecordada ?: return false
        val dispositivo = try {
            adaptador?.getRemoteDevice(direccion)
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "La MAC guardada no es valida: $direccion", e)
            null
        } ?: return false

        dispositivoObjetivo = dispositivo
        reconexionDeseada = true
        intentarConexion(dispositivo, automatica = true)
        return true
    }

    // Lanzo el intento de conexion en un hilo aparte, si no me congela la
    // pantalla. Si es automatica muestro RECONECTANDO en vez de CONECTANDO.
    @SuppressLint("MissingPermission")
    private fun intentarConexion(dispositivo: BluetoothDevice, automatica: Boolean) {
        if (socket?.isConnected == true) return

        alCambiarEstado(
            if (automatica) EstadoConexion.RECONECTANDO else EstadoConexion.CONECTANDO
        )

        hiloConexion = Thread {
            try {
                // Cerramos el socket anterior si existia
                try {
                    socket?.close()
                } catch (_: IOException) {
                }

                val nuevoSocket = dispositivo.createRfcommSocketToServiceRecord(UUID_SPP)
                socket = nuevoSocket

                // Si el celular esta en modo descubrimiento el socket falla,
                // por eso lo apagamos antes de conectarnos.
                adaptador?.cancelDiscovery()

                nuevoSocket.connect()

                salida = nuevoSocket.outputStream
                hiloLectura = HiloLectura(nuevoSocket.inputStream).also { it.start() }

                alCambiarEstado(EstadoConexion.CONECTADO)
                Log.i(TAG, "Conectado a ${dispositivo.name}")
            } catch (e: Exception) {
                Log.e(TAG, "Error al conectar", e)
                if (reconexionDeseada && reconexionActivada()) {
                    // Se intentara sola de nuevo en unos segundos.
                    arrancarReconexion()
                } else {
                    alCambiarEstado(EstadoConexion.ERROR)
                }
            }
        }
        hiloConexion?.start()
    }

    // Reconexion automatica: reintento cada 3 segundos hasta conectarme,
    // hasta que el usuario desconecte o hasta que apague la reconexion.
    private fun arrancarReconexion() {
        if (hiloReconexionVivo) return
        hiloReconexionVivo = true
        alCambiarEstado(EstadoConexion.RECONECTANDO)

        hiloReconexion = Thread {
            Log.i(TAG, "Reconexion automatica iniciada")
            while (hiloReconexionVivo && reconexionDeseada && reconexionActivada()) {
                try {
                    Thread.sleep(ESPERA_MS)
                } catch (e: InterruptedException) {
                    break
                }

                val dispositivo = dispositivoObjetivo
                if (dispositivo == null || adaptador?.isEnabled != true) {
                    // Sin modulo o con el celular sin Bluetooth, se sigue esperando.
                    continue
                }

                try {
                    Log.i(TAG, "Reintentando conexion con ${dispositivo.address}")
                    try {
                        socket?.close()
                    } catch (_: IOException) {
                    }

                    val nuevoSocket = dispositivo.createRfcommSocketToServiceRecord(UUID_SPP)
                    adaptador?.cancelDiscovery()
                    nuevoSocket.connect()

                    socket = nuevoSocket
                    salida = nuevoSocket.outputStream
                    hiloLectura = HiloLectura(nuevoSocket.inputStream).also { it.start() }

                    alCambiarEstado(EstadoConexion.CONECTADO)
                    Log.i(TAG, "Reconexion automatica exitosa")
                    break
                } catch (e: Exception) {
                    Log.d(TAG, "Reintento fallido, se seguira intentando: ${e.message}")
                    alCambiarEstado(EstadoConexion.RECONECTANDO)
                }
            }
            hiloReconexionVivo = false
        }.also { it.start() }
    }

    // Envio el comando al Arduino con salto de linea al final, porque el
    // modulo me lo pide. Al principio no lo ponia y no me llegaba nada.
    fun enviar(comando: String) {
        Thread {
            try {
                salida?.write((comando + "\n").toByteArray())
                salida?.flush()
                Log.i(TAG, "Enviado: $comando")
            } catch (e: IOException) {
                Log.e(TAG, "Error al enviar", e)
                alCambiarEstado(EstadoConexion.ERROR)
            }
        }.start()
    }

    // Cierro el socket a mano: aqui no me reconecto sola, porque fue
    // decision del usuario.
    fun desconectar() {
        reconexionDeseada = false
        hiloReconexionVivo = false
        hiloReconexion?.interrupt()
        try {
            hiloLectura?.detener()
            socket?.close()
        } catch (_: IOException) {
        }
        socket = null
        salida = null
        hiloLectura = null
        alCambiarEstado(EstadoConexion.DESCONECTADO)
    }

    // Hilo que lee lo que llega del HC-05. Junta caracteres hasta encontrar
    // un salto de linea y entrega la linea completa.
    private inner class HiloLectura(private val entrada: InputStream) : Thread("HiloLecturaBT") {

        @Volatile
        private var corriendo = true

        fun detener() {
            corriendo = false
        }

        override fun run() {
            val buffer = ByteArray(1024)
            val lector = StringBuilder()

            while (corriendo) {
                try {
                    val bytesLeidos = entrada.read(buffer)
                    if (bytesLeidos < 0) break // el otro lado cerro la conexion

                    lector.append(String(buffer, 0, bytesLeidos, Charsets.UTF_8))

                    // Puede llegar mas de una linea en un solo paquete,
                    // por eso separamos por \n.
                    var indice = lector.indexOf("\n")
                    while (indice >= 0) {
                        val linea = lector.substring(0, indice).trim()
                        lector.delete(0, indice + 1)
                        if (linea.isNotEmpty()) {
                            alRecibirLinea(linea)
                        }
                        indice = lector.indexOf("\n")
                    }
                } catch (e: IOException) {
                    Log.e(TAG, "Conexion perdida", e)
                    if (corriendo) {
                        if (reconexionDeseada && reconexionActivada()) {
                            // Se corto la conexion: la app se reconecta sola.
                            arrancarReconexion()
                        } else {
                            alCambiarEstado(EstadoConexion.ERROR)
                        }
                    }
                    break
                }
            }
        }
    }
}
