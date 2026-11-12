package com.example.accesorfid.ui

import android.Manifest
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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

// Pestaña de conexión. Acá se ve si el Bluetooth del celular está encendido,
// se piden los permisos y se elige el módulo HC-05 con el que queremos hablar.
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
            .padding(16.dp)
    ) {

        // ---------------------------------------------------------
        // Estado del Bluetooth del celular
        // ---------------------------------------------------------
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

        // ---------------------------------------------------------
        // Dispositivos vinculados
        // ---------------------------------------------------------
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

        // ---------------------------------------------------------
        // Modo servidor: permite que un segundo celular se conecte
        // ---------------------------------------------------------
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

        // ---------------------------------------------------------
        // Reconexion automatica
        // ---------------------------------------------------------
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

        // ---------------------------------------------------------
        // Desconexion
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
