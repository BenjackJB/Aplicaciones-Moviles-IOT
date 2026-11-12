package com.example.vigiarfid.bluetooth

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

/**
 * Estados posibles de la conexión con el celular principal.
 */
enum class EstadoConexion {
    DESCONECTADO,
    CONECTANDO,
    CONECTADO,
    /** Intentando reconectar solo, sin intervención del usuario. */
    RECONECTANDO,
    ERROR
}

/**
 * Conexión con el celular principal. Uso un socket RFCOMM con el mismo
 * UUID que publica la app AccesoRFID, así el segundo celular ve los accesos
 * en tiempo real. Guardo la MAC que salió bien la última vez y, si la
 * reconexión automática está activada, reintento cada 3 segundos.
 */
class ClienteBluetooth(
    private val contexto: Context,
    private val alRecibirLinea: (String) -> Unit,
    private val alCambiarEstado: (EstadoConexion) -> Unit
) {

    companion object {
        private const val TAG = "ClienteBluetooth"

        // Mismo UUID que usa la app principal en su servidor
        val UUID_APP: UUID = UUID.fromString("8ce255c0-200a-11e0-ac64-0800200c9a66")

        // Preferencias para recordar el celular principal y la reconexion
        private const val PREFERENCIAS = "vigia_rf_id"
        private const val LLAVE_MAC = "ultima_mac"
        private const val LLAVE_RECONEXION = "reconexion_automatica"
        private const val ESPERA_MS = 3000L
    }

    private val preferencias =
        contexto.getSharedPreferences(PREFERENCIAS, Context.MODE_PRIVATE)

    private val adaptador: BluetoothAdapter? by lazy {
        val manager = contexto.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        manager.adapter
    }

    // El socket y la salida los guardo como variables de la clase para
    // poder cerrarlos desde cualquier método. Lo que se toca desde otros
    // hilos va marcado con @Volatile para que todos vean el mismo valor.
    private var socket: BluetoothSocket? = null
    private var salida: OutputStream? = null

    @Volatile
    private var dispositivoObjetivo: BluetoothDevice? = null

    @Volatile
    private var reconexionDeseada = false

    @Volatile
    private var hiloReconexionVivo = false

    private var hiloReconexion: Thread? = null

    /** MAC del celular principal con el que se habló por última vez. */
    val macRecordada: String?
        get() = preferencias.getString(LLAVE_MAC, null)

    /** Devuelve true si la reconexión automática está activada. */
    fun reconexionActivada(): Boolean =
        preferencias.getBoolean(LLAVE_RECONEXION, true)

    /** Activa o apaga la reconexión automática (queda guardada). */
    fun cambiarReconexionAutomatica(activa: Boolean) {
        preferencias.edit().putBoolean(LLAVE_RECONEXION, activa).apply()
        if (!activa) {
            hiloReconexionVivo = false
            hiloReconexion?.interrupt()
            if (socket?.isConnected != true) {
                alCambiarEstado(EstadoConexion.DESCONECTADO)
            }
        }
    }

    fun estaEncendido(): Boolean = adaptador?.isEnabled == true

    // Celulares que ya están emparejados con este teléfono.
    @SuppressLint("MissingPermission")
    fun dispositivosVinculados(): List<BluetoothDevice> {
        return try {
            adaptador?.bondedDevices?.toList() ?: emptyList()
        } catch (e: SecurityException) {
            Log.e(TAG, "Sin permiso BLUETOOTH_CONNECT", e)
            emptyList()
        }
    }

    /** Intenta conectarse al celular principal elegido por el usuario. */
    fun conectar(dispositivo: BluetoothDevice) {
        dispositivoObjetivo = dispositivo
        preferencias.edit().putString(LLAVE_MAC, dispositivo.address).apply()
        reconexionDeseada = true
        intentarConexion(dispositivo, automatica = false)
    }

    /** Se reconecta con el celular principal guardado, sin pedirselo al usuario. */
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

    // Todo el intento va en un hilo aparte para no congelar la pantalla,
    // porque connect() puede tardar varios segundos.
    @SuppressLint("MissingPermission")
    private fun intentarConexion(dispositivo: BluetoothDevice, automatica: Boolean) {
        alCambiarEstado(
            if (automatica) EstadoConexion.RECONECTANDO else EstadoConexion.CONECTANDO
        )

        Thread {
            try {
                try {
                    socket?.close()
                } catch (_: IOException) {
                }

                val nuevoSocket = dispositivo.createRfcommSocketToServiceRecord(UUID_APP)
                socket = nuevoSocket
                adaptador?.cancelDiscovery()

                nuevoSocket.connect()
                salida = nuevoSocket.outputStream

                HiloLectura(nuevoSocket.inputStream).start()

                alCambiarEstado(EstadoConexion.CONECTADO)
                // avisamos al celular principal quiénes somos
                enviar("HOLA:VigiaRFID")
                Log.i(TAG, "Conectado a ${dispositivo.name}")
            } catch (e: Exception) {
                Log.e(TAG, "Error al conectar", e)
                if (reconexionDeseada && reconexionActivada()) {
                    arrancarReconexion()
                } else {
                    alCambiarEstado(EstadoConexion.ERROR)
                }
            }
        }.start()
    }

    /**
     * Ciclo de reconexión: duerme 3 segundos y vuelve a intentar hasta que
     * conecte. Al principio intentaba conectarme en un while sin pausa y se
     * me congelaba la app, mejor lo dejé con este timer.
     */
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
                if (dispositivo == null || adaptador?.isEnabled != true) continue

                try {
                    Log.i(TAG, "Reintentando conexion con ${dispositivo.address}")
                    try {
                        socket?.close()
                    } catch (_: IOException) {
                    }

                    val nuevoSocket = dispositivo.createRfcommSocketToServiceRecord(UUID_APP)
                    adaptador?.cancelDiscovery()
                    nuevoSocket.connect()

                    socket = nuevoSocket
                    salida = nuevoSocket.outputStream
                    HiloLectura(nuevoSocket.inputStream).start()

                    alCambiarEstado(EstadoConexion.CONECTADO)
                    enviar("HOLA:VigiaRFID")
                    Log.i(TAG, "Reconexion automatica exitosa")
                    break
                } catch (e: Exception) {
                    Log.d(TAG, "Reintento fallido: ${e.message}")
                    alCambiarEstado(EstadoConexion.RECONECTANDO)
                }
            }
            hiloReconexionVivo = false
        }.also { it.start() }
    }

    /** Envia un comando al celular principal (también en hilo aparte). */
    fun enviar(linea: String) {
        Thread {
            try {
                salida?.write((linea + "\n").toByteArray())
                salida?.flush()
                Log.i(TAG, "Enviado: $linea")
            } catch (e: IOException) {
                Log.e(TAG, "Error al enviar", e)
                alCambiarEstado(EstadoConexion.ERROR)
            }
        }.start()
    }

    /** Desconexión manual: aquí NO se reconecta sola. */
    fun desconectar() {
        reconexionDeseada = false
        hiloReconexionVivo = false
        hiloReconexion?.interrupt()
        try {
            socket?.close()
        } catch (_: IOException) {
        }
        socket = null
        salida = null
        alCambiarEstado(EstadoConexion.DESCONECTADO)
    }

    // Hilo que va leyendo lo que llega del celular principal. Los mensajes
    // vienen separados por salto de línea, así que voy juntando hasta ver
    // uno completo y lo paso a procesarLinea.
    private inner class HiloLectura(private val entrada: InputStream) : Thread() {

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
                    val leidos = entrada.read(buffer)
                    if (leidos < 0) break

                    lector.append(String(buffer, 0, leidos, Charsets.UTF_8))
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
                    // Si se cortó la conexión y quiero reconexión, arranco
                    // el ciclo; si no, marco el error.
                    if (corriendo) {
                        if (reconexionDeseada && reconexionActivada()) {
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
