package com.example.accesorfid.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Log
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

// Servidor Bluetooth de la app principal. Dejo que un segundo celular,
// con la app VigiaRFID, se conecte a este telefono y reciba en tiempo real
// los eventos de acceso.
class ServidorBluetooth(
    private val contexto: Context,
    private val alRecibirLinea: (String) -> Unit,
    private val alCambiarEstado: (EstadoConexion) -> Unit
) {

    companion object {
        private const val TAG = "ServidorBluetooth"
        private const val NOMBRE_SERVICIO = "AccesoRFID_Escucha"

        // UUID propio de la app, distinto al del HC-05 para no confundirlos
        val UUID_APP: UUID = UUID.fromString("8ce255c0-200a-11e0-ac64-0800200c9a66")
    }

    // Lo que uso para escuchar y para responder al segundo celular.
    private var servidor: BluetoothServerSocket? = null
    private var socketCliente: BluetoothSocket? = null
    private var salida: OutputStream? = null
    private var hiloEscucha: Thread? = null

    // Bandera que dice si el servidor sigue escuchando.
    @Volatile
    private var corriendo = false

    /** Devuelve true si el servidor esta escuchando conexiones. */
    fun activo(): Boolean = corriendo

    // ---------------------------------------------------------------
    // Escucha de conexiones
    // ---------------------------------------------------------------
    /**
     * Empieza a escuchar conexiones entrantes de otros celulares.
     */
    @SuppressLint("MissingPermission")
    fun iniciar(adaptador: BluetoothAdapter?) {
        if (corriendo || adaptador == null) return

        try {
            servidor = adaptador.listenUsingRfcommWithServiceRecord(
                NOMBRE_SERVICIO,
                UUID_APP
            )
        } catch (e: IOException) {
            Log.e(TAG, "No se pudo abrir el servidor", e)
            alCambiarEstado(EstadoConexion.ERROR)
            return
        }

        corriendo = true
        alCambiarEstado(EstadoConexion.CONECTANDO)

        hiloEscucha = Thread {
            while (corriendo) {
                try {
                    val socket = servidor?.accept() ?: break
                    socketCliente = socket
                    salida = socket.outputStream
                    alCambiarEstado(EstadoConexion.CONECTADO)
                    Log.i(TAG, "Segundo celular conectado")

                    // Hilo para leer lo que llega del segundo celular
                    HiloLecturaServidor(socket.inputStream).start()

                    // Avisamos al segundo celular que ya esta dentro
                    enviar("SERVIDOR:LISTO")
                } catch (e: IOException) {
                    if (corriendo) {
                        Log.e(TAG, "Error en accept()", e)
                    }
                    break
                }
            }
        }.also { it.start() }
    }

    // Mando una linea al segundo celular. Lo hago en un hilo aparte para
    // no trabar la pantalla.
    @Synchronized
    fun enviar(linea: String) {
        Thread {
            try {
                salida?.write((linea + "\n").toByteArray())
                salida?.flush()
            } catch (e: IOException) {
                Log.e(TAG, "Error al enviar al segundo celular", e)
            }
        }.start()
    }

    // Detengo el servidor y cierro todo lo que quedo abierto.
    fun detener() {
        corriendo = false
        try {
            socketCliente?.close()
            servidor?.close()
        } catch (_: IOException) {
        }
        socketCliente = null
        servidor = null
        salida = null
        alCambiarEstado(EstadoConexion.DESCONECTADO)
    }

    // Leo lo que llega del segundo celular. Al principio lo hacia en el
    // hilo principal y se me congelaba la app, por eso va en su propio hilo.
    // Junta caracteres hasta encontrar el salto de linea, igual que el
    // hilo de lectura del HC-05.
    private inner class HiloLecturaServidor(private val entrada: InputStream) : Thread() {

        @Volatile
        private var corriendoHilo = true

        override fun run() {
            val buffer = ByteArray(1024)
            val lector = StringBuilder()

            while (corriendo && corriendoHilo) {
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
                    Log.i(TAG, "Segundo celular se desconecto")
                    corriendoHilo = false
                    break
                }
            }
        }
    }
}
