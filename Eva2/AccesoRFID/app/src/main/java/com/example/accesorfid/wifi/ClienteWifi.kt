package com.example.accesorfid.wifi

import android.content.Context
import android.util.Log
import com.example.accesorfid.bluetooth.EstadoConexion
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// Que tipo de conexion esta usando la app en este momento. Puede
// hablar con la puerta por Bluetooth (modulo HC-05) o por WiFi
// (ESP32), pero una sola vez: al cambiar de tipo se corta la
// anterior para no mezclar las dos vias.
enum class ModoConexion {
    BLUETOOTH,
    WIFI
}

// Conexion WiFi con el ESP32. Hablo con el por HTTP, porque el
// ESP32 hace de puente hacia el Arduino: le mando comandos con
// /enviar y le pido las lineas que manda el Arduino con /consola.
// Asi la app queda funcionando igual que por Bluetooth, con la
// misma bitacora y los mismos mensajes CLAVE:VALOR.
//
// Si el firmware del ESP32 es el viejo (no entiende /consola),
// me quedo en modo basico: abrir con /open, cerrar con /close y
// el estado leyendo la pagina web con /.
class ClienteWifi(
    private val contexto: Context,
    private val alRecibirLinea: (String) -> Unit,
    private val alCambiarEstado: (EstadoConexion) -> Unit,
    // Aviso de diagnostico (por ejemplo si el ESP32 no recibe al
    // Arduino): la app lo muestra en la bitacora como evento de sistema.
    private val alAviso: (String) -> Unit = {}
) {

    companion object {
        private const val TAG = "ClienteWifi"

        // Mismas preferencias que usa el Bluetooth, otra llave
        private const val PREFERENCIAS = "acceso_rf_id"
        private const val LLAVE_IP = "ultima_ip_wifi"
        private const val IP_POR_DEFECTO = "192.168.4.1"

        // Cada cuanto le pido las lineas nuevas al ESP32
        private const val SONDEO_MS = 2000L

        // Cada cuanto reintento si se corta la conexion a mitad
        private const val ESPERA_MS = 3000L

        // Tiempo maximo de espera de cada pedido HTTP
        private const val TIMEOUT_MS = 4000
    }

    // Con esto me acuerdo de la ultima IP usada aunque cierre la app
    private val preferencias =
        contexto.getSharedPreferences(PREFERENCIAS, Context.MODE_PRIVATE)

    /** Ultima IP usada con el ESP32 (queda guardada). */
    fun ipGuardada(): String =
        preferencias.getString(LLAVE_IP, IP_POR_DEFECTO) ?: IP_POR_DEFECTO

    /**
     * true si el ESP32 contesta /consola: significa que tiene el
     * firmware completo y pueden llegar UID, estado y bitacora.
     */
    @Volatile
    var firmwareCompleto = false
        private set

    /** Mientras sea true, el hilo de sondeo sigue trabajando. */
    @Volatile
    private var corriendo = false

    private var hilo: Thread? = null

    /** IP del ESP32 con el que esta hablando ahora. */
    private var ipActual = IP_POR_DEFECTO

    /** Ultimo numero de linea que ya mostre en pantalla. */
    private var cursor = 0L

    /** Estado que trae la pagina web, para avisar solo cuando cambia. */
    private var ultimoEstadoPagina: Boolean? = null

    // ------------------------------------------------------------
    // Conexion
    // ------------------------------------------------------------
    // Arranco la conexion en un hilo aparte para no trabar la
    // pantalla: primero pruebo que el ESP32 responda y despues me
    // pongo a consultar sus lineas cada 2 segundos.
    fun conectar(ip: String) {
        desconectar()   // por si quedaba un hilo anterior trabajando

        val limpia = ip.trim().ifEmpty { IP_POR_DEFECTO }
        ipActual = limpia
        preferencias.edit().putString(LLAVE_IP, limpia).apply()

        corriendo = true
        hilo = Thread { correr() }.also {
            it.name = "HiloWiFi"
            it.start()
        }
    }

    // Corto la conexion: el hilo se fija en la bandera "corriendo"
    // y sale en el proximo ciclo.
    fun desconectar() {
        corriendo = false
        hilo?.interrupt()
        hilo = null
        ultimoEstadoPagina = null
        alCambiarEstado(EstadoConexion.DESCONECTADO)
    }

    // ------------------------------------------------------------
    // Hilo principal
    // ------------------------------------------------------------
    private fun correr() {
        // Primer intento: si el ESP32 no responde (por ejemplo no
        // estoy en la red PuertaWiFi), quedo en error y el usuario
        // revisa la red y vuelve a tocar Conectar.
        try {
            alCambiarEstado(EstadoConexion.CONECTANDO)
            abrirSesion(sincronizarCursor = true)
        } catch (e: Exception) {
            Log.e(TAG, "No respondio $ipActual: ${e.message}")
            if (corriendo) {
                alCambiarEstado(EstadoConexion.ERROR)
            }
            corriendo = false
            return
        }

        alCambiarEstado(EstadoConexion.CONECTADO)

        // Ya conectado: consulto las lineas cada 2 segundos. Si el
        // WiFi se corta a mitad, me reconecto sola cada 3 segundos.
        while (corriendo) {
            try {
                Thread.sleep(SONDEO_MS)
                if (firmwareCompleto) {
                    sondearConsola()
                } else {
                    sondearPagina()
                }
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                if (!corriendo) break
                Log.e(TAG, "Se corto la WiFi con $ipActual, reintento: ${e.message}")
                alCambiarEstado(EstadoConexion.RECONECTANDO)
                if (reconectar()) {
                    alCambiarEstado(EstadoConexion.CONECTADO)
                } else {
                    break
                }
            }
        }
    }

    // Reintento conectar cada 3 segundos hasta que responda el
    // ESP32 o hasta que el usuario pida desconectar.
    private fun reconectar(): Boolean {
        while (corriendo) {
            try {
                Thread.sleep(ESPERA_MS)
            } catch (e: InterruptedException) {
                return false
            }
            try {
                // No sincronizo el cursor: si el ESP32 guardo lineas
                // mientras no hablamos, las recupero igual.
                abrirSesion(sincronizarCursor = false)
                return true
            } catch (e: Exception) {
                Log.d(TAG, "Reintento fallido, se seguira intentando")
            }
        }
        return false
    }

    // Pruebo que el ESP32 responda y fijo en que modo quedo: con
    // /consola responde (firmware completo) o sin el (viejo).
    private fun abrirSesion(sincronizarCursor: Boolean) {
        val pagina = pedir("/")                      // si no responde, tira excepcion
        val consola = pedir("/consola") // "" significa firmware viejo
        if (consola.isEmpty()) {
            firmwareCompleto = false
        } else {
            firmwareCompleto = true
            if (sincronizarCursor) {
                // Arranco desde el momento actual: las lineas
                // viejas que quedaron en el buffer no me interesan.
                cursor = extraerSiguiente(consola)
            }
        }

        // Sincronizo el estado de la puerta con lo que dice la pagina
        // web: asi, si ya estaba abierta antes de conectar, la app la
        // muestra abierta en vez de quedarse en "CERRADA" hasta el
        // proximo evento que mande el Arduino.
        val abierto = when {
            pagina.contains("PUERTA ABIERTA") -> true
            pagina.contains("PUERTA CERRADA") -> false
            else -> null   // la pagina dice "Conectando con el Arduino..."
        }
        if (abierto != null) {
            if (abierto != ultimoEstadoPagina) {
                alRecibirLinea(if (abierto) "PUERTA:ABIERTA" else "PUERTA:CERRADA")
            }
            ultimoEstadoPagina = abierto
        } else {
            ultimoEstadoPagina = null
            // El ESP32 contesta pero no le llega nada del Arduino:
            // casi siempre es el cableado D0/D1 o la velocidad serie.
            if (sincronizarCursor) {
                alAviso(
                    "El ESP32 contesta pero no recibe estado del Arduino; " +
                        "si sigue asi revisa los cables D0/D1"
                )
            }
        }
    }

    // ------------------------------------------------------------
    // Sondeo: lo que hace la app mientras esta conectada
    // ------------------------------------------------------------
    // Pido las lineas nuevas al ESP32. Su respuesta trae el
    // formato: 12:UID:A4964302 / 13:PUERTA:ABIERTA / SIGUIENTE:14
    private fun sondearConsola() {
        val respuesta = pedir("/consola?desde=$cursor")
        for (linea in respuesta.lineSequence()) {
            val limpia = linea.trim()
            if (limpia.isEmpty()) continue

            if (limpia.startsWith("SIGUIENTE:")) {
                // Este es el numero que tendra la proxima linea
                cursor = limpia.substringAfter(':').toLongOrNull() ?: cursor
                continue
            }

            // Formato: numero dos puntos contenido
            val separador = limpia.indexOf(':')
            if (separador <= 0) continue
            val numero = limpia.substring(0, separador).toLongOrNull() ?: continue
            val contenido = limpia.substring(separador + 1)
            if (numero > cursor) cursor = numero
            if (contenido.isNotEmpty()) {
                alRecibirLinea(contenido)
            }
        }
    }

    // Modo basico (firmware viejo): no hay /consola, asi que leo
    // la pagina web y aviso solo cuando cambia el estado.
    private fun sondearPagina() {
        val pagina = pedir("/")
        val abierta = when {
            pagina.contains("PUERTA ABIERTA") -> true
            pagina.contains("PUERTA CERRADA") -> false
            else -> null   // la pagina dice "Conectando con el Arduino..."
        }
        if (abierta != null && abierta != ultimoEstadoPagina) {
            ultimoEstadoPagina = abierta
            alRecibirLinea(if (abierta) "PUERTA:ABIERTA" else "PUERTA:CERRADA")
        }
    }

    /** Saca de la respuesta el numero SIGUIENTE: que manda el ESP32. */
    private fun extraerSiguiente(consola: String): Long {
        for (linea in consola.lineSequence()) {
            val limpia = linea.trim()
            if (limpia.startsWith("SIGUIENTE:")) {
                return limpia.substringAfter(':').toLongOrNull() ?: 0L
            }
        }
        return 0L
    }

    // ------------------------------------------------------------
    // Envio de comandos
    // ------------------------------------------------------------
    // Mando un comando al Arduino a traves del ESP32. Devuelvo
    // true si se pudo mandar. El pedido HTTP va en un hilo aparte:
    // no se puede hacer en el hilo de la pantalla.
    fun enviar(comando: String): Boolean {
        if (!corriendo) return false

        // En modo basico solo existen abrir y cerrar: si el
        // comando no se puede mandar, lo aviso de una.
        if (!firmwareCompleto) {
            val permitido = comando.uppercase() == "PUERTA:ABRIR" ||
                comando.uppercase() == "PUERTA:CERRAR"
            if (!permitido) return false
        }

        Thread {
            try {
                if (firmwareCompleto) {
                    // Firmware nuevo: el ESP32 me deja pasar cualquier
                    // comando CLAVE:VALOR (por ejemplo PUERTA:ABRIR)
                    val codificado = URLEncoder.encode(comando, "UTF-8")
                        .replace("+", "%20")
                    pedir("/enviar?c=$codificado")
                } else if (comando.uppercase() == "PUERTA:ABRIR") {
                    pedir("/open")
                } else {
                    pedir("/close")
                }
                Log.i(TAG, "Enviado por WiFi: $comando")
            } catch (e: Exception) {
                Log.e(TAG, "No se pudo enviar $comando: ${e.message}")
            }
        }.start()
        return true
    }

    // ------------------------------------------------------------
    // Pedido HTTP basico
    // ------------------------------------------------------------
    // Hago un GET al ESP32 y devuelvo el texto de la respuesta.
    // Tira excepcion si nadie contesta (por ejemplo si el celular
    // no esta en la red PuertaWiFi). Devuelvo vacio ante un 404:
    // eso significa que el endpoint no existe (firmware viejo).
    private fun pedir(ruta: String): String {
        val conexion = URL("http://$ipActual$ruta")
            .openConnection() as HttpURLConnection
        conexion.connectTimeout = TIMEOUT_MS
        conexion.readTimeout = TIMEOUT_MS
        // No sigo las redirecciones: /open y /close contestan 303
        // y con saber eso me alcanza para confirmar que llego.
        conexion.instanceFollowRedirects = false
        try {
            val codigo = conexion.responseCode
            if (codigo == HttpURLConnection.HTTP_NOT_FOUND) return ""
            if (codigo in 300..399) return ""
            if (codigo !in 200..299) {
                throw IOException("El ESP32 contesto HTTP $codigo")
            }
            return conexion.inputStream.bufferedReader().readText()
        } finally {
            conexion.disconnect()
        }
    }
}
