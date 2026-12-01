package com.example.accesorfid.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.accesorfid.EstadoAplicacion
import com.example.accesorfid.bluetooth.EstadoConexion
import com.example.accesorfid.wifi.ModoConexion

// Pestaña de conexión. Acá se elige cómo hablar con la puerta:
// por Bluetooth (módulo HC-05) o por WiFi (ESP32). En Bluetooth
// se piden los permisos y se elige el módulo; en WiFi se entra
// a la red del ESP32 y se usa su dirección IP.
@Composable
fun PantallaConexion(estado: EstadoAplicacion) {

    val contexto = LocalContext.current
    var vinculados by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var permisoConcedido by remember { mutableStateOf(false) }

    // Permisos que cambian según la versión de Android: en el 12 en adelante
    // pido BLUETOOTH_CONNECT y BLUETOOTH_SCAN, antes tenía que pedir
    // ubicación.
    val permisosRequeridos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    } else {
        listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    // El lanzador me devuelve qué permisos aceptaron. Si están todos,
    // refresco la lista de vinculados en el acto.
    val lanzadorPermisos = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { resultado ->
        permisoConcedido = resultado.values.all { it }
        if (permisoConcedido) {
            refrescarLista(estado, vinculados) { vinculados = it }
        }
    }

    // Primero miro si ya los tengo concedidos; si falta alguno abro el
    // diálogo del sistema para pedirlos.
    fun pedirPermisos() {
        val faltantes = permisosRequeridos.filter {
            ContextCompat.checkSelfPermission(contexto, it) != PackageManager.PERMISSION_GRANTED
        }
        if (faltantes.isEmpty()) {
            permisoConcedido = true
            refrescarLista(estado, vinculados) { vinculados = it }
        } else {
            lanzadorPermisos.launch(faltantes.toTypedArray())
        }
    }

    // Esto corre apenas se dibuja la pantalla: actualizo el estado del
    // Bluetooth y pido los permisos. Lo tuve que poner acá porque si no,
    // la lista salía vacía la primera vez.
    LaunchedEffect(Unit) {
        estado.refrescarBluetooth()
        pedirPermisos()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // La pantalla crece para abajo: con el selector WiFi y el
            // teclado de la IP hace falta poder desplazarse.
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {

        // ---------------------------------------------------------
        // Tipo de conexión: Bluetooth o WiFi (ESP32)
        // ---------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Tipo de conexión",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "La app puede hablar con la puerta por Bluetooth (módulo HC-05) o por WiFi (ESP32). Solo se usa una a la vez.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = estado.modoConexion == ModoConexion.BLUETOOTH,
                        onClick = { estado.cambiarModoConexion(ModoConexion.BLUETOOTH) }
                    )
                    Icon(
                        imageVector = Icons.Default.Bluetooth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Bluetooth (HC-05)")
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = estado.modoConexion == ModoConexion.WIFI,
                        onClick = { estado.cambiarModoConexion(ModoConexion.WIFI) }
                    )
                    Icon(
                        imageVector = Icons.Default.Wifi,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "WiFi (ESP32)")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (estado.modoConexion == ModoConexion.WIFI) {
            // -----------------------------------------------------
            // Panel WiFi: conexión con el ESP32
            // -----------------------------------------------------
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Conexión con el ESP32",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Primero únase a la red PuertaWiFi del ESP32 desde los ajustes del celular (no necesita internet ni router).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedTextField(
                        value = estado.ipEsp32,
                        onValueChange = { estado.ipEsp32 = it },
                        label = { Text("Dirección IP del ESP32") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = { estado.conectarWifi(estado.ipEsp32) },
                        enabled = estado.estadoConexion != EstadoConexion.CONECTANDO,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Conectar por WiFi")
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                    // Abre la pantalla de WiFi del celular para unirse
                    // a la red PuertaWiFi sin salir de la app.
                    OutlinedButton(
                        onClick = {
                            try {
                                contexto.startActivity(
                                    Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                                )
                            } catch (e: Exception) {
                                // por si el celular no trae esa pantalla
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Abrir ajustes de WiFi")
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Estado de la conexión con el ESP32
                    val textoWifi = when (estado.estadoConexion) {
                        EstadoConexion.CONECTADO ->
                            "Conectado al ESP32 en ${estado.ipEsp32}"
                        EstadoConexion.CONECTANDO ->
                            "Conectando con el ESP32..."
                        EstadoConexion.RECONECTANDO ->
                            "Se cortó la WiFi, reconectando con el ESP32..."
                        EstadoConexion.ERROR ->
                            "No responde el ESP32. Revise que el celular esté en la red PuertaWiFi."
                        EstadoConexion.DESCONECTADO ->
                            "Sin conexión WiFi"
                    }
                    Text(
                        text = textoWifi,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (estado.estadoConexion == EstadoConexion.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    // Qué tanto puede hacer el puente: con el firmware
                    // nuevo llega todo (UID y bitácora), con el viejo
                    // solo abrir, cerrar y estado.
                    if (estado.estadoConexion == EstadoConexion.CONECTADO) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (estado.servicioWifi().firmwareCompleto) {
                                "Puente completo: llegan UID, estado y bitácora."
                            } else {
                                "Puente básico: solo abrir, cerrar y estado (firmware del ESP32 sin actualizar)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            // -----------------------------------------------------
            // Sección Bluetooth (la original)
            // -----------------------------------------------------

            // -----------------------------------------------------
            // Estado del Bluetooth del celular
            // -----------------------------------------------------
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (estado.bluetoothEncendido) {
                            Icons.Default.Bluetooth
                        } else {
                            Icons.Default.BluetoothDisabled
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Bluetooth del celular",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (estado.bluetoothEncendido) "Encendido" else "Apagado - enciéndalo para continuar",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = {
                        estado.refrescarBluetooth()
                        pedirPermisos()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Actualizar")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // -----------------------------------------------------
            // Dispositivos vinculados
            // -----------------------------------------------------
            Text(
                text = "Dispositivos vinculados",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Si no hay ninguno vinculado le explico cómo emparejarlo desde
            // los ajustes del celular.
            if (vinculados.isEmpty()) {
                Text(
                    text = "No hay dispositivos vinculados. Empareje el módulo HC-05 desde los ajustes del celular.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(modifier = Modifier.height(200.dp)) {
                    items(vinculados) { (nombre, mac) ->
                        Card(modifier = Modifier.padding(vertical = 4.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = nombre, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = mac,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                // El botón se deshabilita mientras está conectando
                                // para no mandar dos conexiones juntas.
                                Button(
                                    onClick = { estado.conectarA(nombre, mac) },
                                    enabled = estado.estadoConexion != EstadoConexion.CONECTANDO
                                ) {
                                    Text("Conectar")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // -----------------------------------------------------
            // Modo servidor: permite que un segundo celular se conecte
            // -----------------------------------------------------
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Compartir con otro celular",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (estado.estadoServidor == EstadoConexion.CONECTADO) {
                                    "Segundo celular conectado"
                                } else if (estado.estadoServidor == EstadoConexion.CONECTANDO) {
                                    "Esperando segundo celular..."
                                } else {
                                    "Apagado"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = estado.estadoServidor != EstadoConexion.DESCONECTADO,
                            onCheckedChange = { activo ->
                                if (activo) estado.iniciarServidor() else estado.detenerServidor()
                            },
                            enabled = estado.bluetoothEncendido
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Active esto en un celular y use la app VigiaRFID en otro para ver los accesos a distancia.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // -----------------------------------------------------
            // Reconexion automatica
            // -----------------------------------------------------
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Reconexión automática",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Si se corta la conexión, la app vuelve a conectarse sola cada 3 segundos con el último módulo usado.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = estado.reconexionAutomatica,
                            onCheckedChange = { estado.cambiarReconexionAutomatica(it) },
                            enabled = estado.bluetoothEncendido
                        )
                    }
                    val mac = estado.servicioBluetooth().macRecordada
                    if (mac != null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Último módulo: $mac",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        // ---------------------------------------------------------
        // Desconexion (compartida por las dos vias)
        // ---------------------------------------------------------
        if (estado.estadoConexion == EstadoConexion.CONECTADO ||
            estado.estadoConexion == EstadoConexion.RECONECTANDO
        ) {
            OutlinedButton(
                onClick = { estado.desconectar() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (estado.estadoConexion == EstadoConexion.RECONECTANDO) {
                        "Detener reconexión automática"
                    } else {
                        "Desconectar"
                    }
                )
            }
        }
    }
}

// Armo la lista de los dispositivos ya vinculados al celular. Lo separé
// en una función aparte porque al principio lo metí adentro del composable
// y se refrescaba en cada recomposición.
private fun refrescarLista(
    estado: EstadoAplicacion,
    actual: List<Pair<String, String>>,
    alTerminar: (List<Pair<String, String>>) -> Unit
) {
    val lista = estado.servicioBluetooth().dispositivosVinculados().map { dispositivo ->
        val nombre = try {
            dispositivo.name ?: "Sin nombre"
        } catch (e: SecurityException) {
            "Sin nombre"
        }
        Pair(nombre, dispositivo.address)
    }
    alTerminar(lista)
}
