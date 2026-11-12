package com.example.vigiarfid

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.vigiarfid.bluetooth.EstadoConexion
import com.example.vigiarfid.ui.TemaVigiaRFID

// Punto de entrada. Solo carga el tema y la pantalla principal,
// el resto del trabajo lo hace PantallaVigia.
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            TemaVigiaRFID {
                PantallaVigia()
            }
        }
    }
}

// Pantalla única de la app. Muestra el estado de la conexión con el celular
// principal, si la puerta está abierta o cerrada y los botones para pedir
// que se abra o cierre. También dejo elegir a qué celular conectarme.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaVigia(estado: EstadoVigia = viewModel()) {

    val contexto = LocalContext.current
    // Celulares ya emparejados con este, y la MAC que escribo a mano por si
    // el principal no aparece en esa lista.
    var vinculados by remember { mutableStateOf(listOf<Pair<String, String>>()) }
    var macManual by remember { mutableStateOf("") }

    // En Android 12 en adelante piden permisos de Bluetooth nuevos; en los
    // más viejos hay que dar permiso de ubicación para poder escanear.
    // Esto lo armé mirando la documentación y me funcionó.
    val permisosRequeridos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    } else {
        listOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    // Si el usuario acepta los permisos, recién ahí cargo la lista de
    // celulares vinculados.
    val lanzadorPermisos = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { resultado ->
        if (resultado.values.all { it }) {
            refrescarLista(estado) { vinculados = it }
        }
    }

    // Al abrir la app reviso si el Bluetooth está encendido y si ya tengo los
    // permisos. Si falta alguno lanzo el pedido; si no, cargo la lista.
    // Lo probé con dos celulares y así me funcionó.
    LaunchedEffect(Unit) {
        estado.refrescarBluetooth()
        val faltantes = permisosRequeridos.filter {
            ContextCompat.checkSelfPermission(contexto, it) != PackageManager.PERMISSION_GRANTED
        }
        if (faltantes.isEmpty()) {
            refrescarLista(estado) { vinculados = it }
        } else {
            lanzadorPermisos.launch(faltantes.toTypedArray())
        }
    }

    // Estructura general: barra arriba con el título y el botón de
    // desconectar, y abajo el contenido con todas las tarjetas.
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Vigía RFID",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    IconButton(onClick = { estado.desconectar() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Desconectar"
                        )
                    }
                }
            )
        }
    ) { relleno ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(relleno)
                .padding(16.dp)
        ) {

            // -----------------------------------------------------
            // Estado de la conexion con el celular principal
            // Muestra si el Bluetooth está encendido y en qué estado está
            // la conexión. El botón de actualizar vuelve a cargar la lista.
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
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Celular principal",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = when (estado.estadoConexion) {
                                EstadoConexion.CONECTADO ->
                                    "Conectado a ${estado.nombrePrincipal}"
                                EstadoConexion.CONECTANDO -> "Conectando..."
                                EstadoConexion.RECONECTANDO ->
                                    "Reconectando automáticamente..."
                                EstadoConexion.ERROR -> "Error de conexión"
                                EstadoConexion.DESCONECTADO -> "Sin conexión"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = {
                        estado.refrescarBluetooth()
                        refrescarLista(estado) { vinculados = it }
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Actualizar")
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // -----------------------------------------------------
            // Reconexion automatica
            // El switch guarda la preferencia, así no tengo que volver a
            // activarla cada vez que abro la app.
            // -----------------------------------------------------
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Reconexión automática",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Si se corta la conexión, esta app se reconecta sola cada 3 segundos.",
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
            }

            Spacer(modifier = Modifier.height(12.dp))

            // -----------------------------------------------------
            // Indicador de estado de la puerta
            // Cuando está abierta el card se pone verde, así se ve de un
            // vistazo sin tener que leer el texto.
            // -----------------------------------------------------
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (estado.puertaAbierta) {
                        Color(0xFF2E7D32)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (estado.puertaAbierta) {
                            Icons.Default.LockOpen
                        } else {
                            Icons.Default.Lock
                        },
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = if (estado.puertaAbierta) {
                            Color.White
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(
                            text = "Puerta",
                            color = if (estado.puertaAbierta) {
                                Color.White
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            text = if (estado.puertaAbierta) "ABIERTA" else "CERRADA",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (estado.puertaAbierta) {
                                Color.White
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // -----------------------------------------------------
            // Botones para pedir abrir o cerrar
            // Solo se habilitan cuando estoy conectado, si no el comando
            // no tendría a dónde llegar.
            // -----------------------------------------------------
            Row(modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { estado.pedirAbrirPuerta() },
                    enabled = estado.estadoConexion == EstadoConexion.CONECTADO,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text("Abrir puerta")
                }
                Spacer(modifier = Modifier.width(12.dp))
                OutlinedButton(
                    onClick = { estado.pedirCerrarPuerta() },
                    enabled = estado.estadoConexion == EstadoConexion.CONECTADO,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text("Cerrar puerta")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // -----------------------------------------------------
            // Lista de celulares vinculados para conectarse
            // Si ya estoy conectado, esta parte no se muestra y en su
            // lugar aparece la bitácora.
            // -----------------------------------------------------
            if (estado.estadoConexion != EstadoConexion.CONECTADO) {
                Text(
                    text = "Celulares vinculados",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(4.dp))

                if (vinculados.isEmpty()) {
                    Text(
                        text = "No hay celulares vinculados todavía.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(120.dp)) {
                        items(vinculados) { (nombre, mac) ->
                            Card(modifier = Modifier.padding(vertical = 4.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(nombre, fontWeight = FontWeight.Bold)
                                        Text(
                                            mac,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Button(
                                        onClick = { estado.conectarA(nombre, mac) },
                                        enabled = estado.estadoConexion !=
                                                EstadoConexion.CONECTANDO
                                    ) {
                                        Text("Conectar")
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = macManual,
                    onValueChange = { macManual = it },
                    label = { Text("Dirección MAC del celular principal") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = {
                        estado.conectarA("Celular principal", macManual.trim())
                    },
                    enabled = macManual.isNotBlank() &&
                            estado.estadoConexion != EstadoConexion.CONECTANDO,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Conectar por MAC")
                }
            } else {
                // Conectado: en vez de la lista muestro el último evento
                // y la bitácora con todo lo que fue pasando.
                HorizontalDivider()
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Último evento",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = estado.ultimoEvento,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Bitácora",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
                Card(modifier = Modifier.fillMaxWidth()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .padding(10.dp),
                        reverseLayout = true
                    ) {
                        items(estado.bitacora) { evento ->
                            Text(
                                text = evento,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                textAlign = TextAlign.Start,
                                modifier = Modifier.padding(vertical = 1.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Arma la lista de los celulares que ya están emparejados con este.
 * El nombre a veces falla si no tengo el permiso, así que lo intento con
 * try y si no sale pongo "Sin nombre".
 */
private fun refrescarLista(
    estado: EstadoVigia,
    alTerminar: (List<Pair<String, String>>) -> Unit
) {
    val lista = estado.clienteBluetooth().dispositivosVinculados().map { dispositivo ->
        val nombre = try {
            dispositivo.name ?: "Sin nombre"
        } catch (e: SecurityException) {
            "Sin nombre"
        }
        Pair(nombre, dispositivo.address)
    }
    alTerminar(lista)
}
