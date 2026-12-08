package com.example.accesorfid.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.SensorDoor
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accesorfid.EstadoAplicacion
import com.example.accesorfid.bluetooth.EstadoConexion
import com.example.accesorfid.wifi.ModoConexion

// Pestaña de monitoreo. Muestra en vivo lo que manda el Arduino: el estado
// de la conexión, si la puerta está abierta o cerrada y el último UID leído.
// Abajo queda un resumen de la bitácora, pero solo si la sesión es admin:
// en ese caso onVerBitacora lleva a la pestaña Bitácora; si es null la
// sección no se dibuja y el usuario común no ve el registro.
@Composable
fun PantallaMonitoreo(estado: EstadoAplicacion, onVerBitacora: (() -> Unit)?) {

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {

        // ---------------------------------------------------------
        // Tarjeta de conexion
        // ---------------------------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Estado de conexión",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))

                // Armo el texto del estado según lo que tenga la conexión.
                // Si es WiFi, muestro la IP del ESP32; si es Bluetooth,
                // el nombre del módulo HC-05.
                val textoEstado = when (estado.estadoConexion) {
                    EstadoConexion.CONECTADO ->
                        if (estado.modoConexion == ModoConexion.WIFI) {
                            "Conectado al ESP32 (${estado.ipEsp32})"
                        } else {
                            "Conectado a ${estado.nombreDispositivo}"
                        }
                    EstadoConexion.CONECTANDO -> "Conectando..."
                    EstadoConexion.RECONECTANDO -> "Reconectando automáticamente..."
                    EstadoConexion.DESCONECTADO -> "Sin conexión"
                    EstadoConexion.ERROR -> "Error de conexión"
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.SensorDoor,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = textoEstado, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---------------------------------------------------------
        // Tarjeta con el estado de la puerta
        // ---------------------------------------------------------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (estado.puertaAbierta) {
                    Color(0xFF2E7D32) // verde cuando esta abierta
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
                    imageVector = if (estado.puertaAbierta) Icons.Default.LockOpen else Icons.Default.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = if (estado.puertaAbierta) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(
                        text = "Estado de la puerta",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (estado.puertaAbierta) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (estado.puertaAbierta) "ABIERTA" else "CERRADA",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (estado.puertaAbierta) Color.White else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---------------------------------------------------------
        // Ultimo UID leido
        // ---------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Nfc,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(
                        text = "Último código leído",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = estado.ultimoUid,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = estado.ultimoResultado,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---------------------------------------------------------
        // Bitacora: solo un resumen aca y solo para el admin. La vista
        // completa, con buscador y filtros, esta en la pestaña Bitacora.
        // ---------------------------------------------------------
        if (onVerBitacora != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Bitácora de eventos",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${estado.eventosGuardados} guardados",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    TextButton(onClick = onVerBitacora) {
                        Text("Ver completa")
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Los últimos eventos, de los más nuevos arriba. La lista
            // entera (con búsqueda y filtros) está en la pestaña Bitácora.
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    val recientes = estado.bitacora.take(5)
                    if (recientes.isEmpty()) {
                        Text(
                            text = "Todavía no hay eventos en la bitácora.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        recientes.forEach { evento ->
                            Text(
                                text = evento,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
