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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SensorDoor
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
// Abajo queda la bitácora con lo guardado en la base de datos.
@Composable
fun PantallaMonitoreo(estado: EstadoAplicacion) {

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
        // Bitacora de eventos (en vivo + historial guardado en SQLite)
        // ---------------------------------------------------------
        // Encabezado de la bitácora: título y cuántos eventos quedaron
        // guardados en la base de datos.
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
            Text(
                text = "${estado.eventosGuardados} guardados",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Buscador sobre los eventos guardados en la base de datos. Busqué
        // cómo hacerlo y me salió filtrando la lista que devuelve la consulta.
        OutlinedTextField(
            value = estado.busquedaBitacora,
            onValueChange = {
                estado.busquedaBitacora = it
                estado.buscarEnHistorial()
            },
            label = { Text("Buscar en el historial") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (estado.busquedaBitacora.isNotEmpty() || estado.filtroBitacora != "Todos") {
                    IconButton(onClick = { estado.limpiarBusqueda() }) {
                        Icon(Icons.Default.Close, contentDescription = "Limpiar búsqueda")
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Chips para filtrar por tipo de evento. Al tocar uno guardo el
        // filtro y vuelvo a consultar la base.
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Todos", "Accesos", "Comandos", "Sistema").forEach { opcion ->
                FilterChip(
                    selected = estado.filtroBitacora == opcion,
                    onClick = {
                        estado.filtroBitacora = opcion
                        estado.buscarEnHistorial()
                    },
                    label = { Text(opcion, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Con esto decido si muestro la consulta a la base o la bitácora
        // en vivo.
        val enBusqueda = estado.busquedaBitacora.isNotBlank() || estado.filtroBitacora != "Todos"

        if (enBusqueda) {
            // Resultados de la consulta a SQLite
            Text(
                text = "Resultados guardados: ${estado.eventosHistorial.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
            // Le puse altura fija al LazyColumn porque si no crecía hasta
            // el infinito y me salía de la pantalla.
            Card(modifier = Modifier.fillMaxWidth()) {
                if (estado.eventosHistorial.isEmpty()) {
                    Text(
                        text = "No hay eventos guardados con esa búsqueda.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .padding(12.dp),
                        reverseLayout = true
                    ) {
                        items(estado.eventosHistorial) { evento ->
                            Text(
                                text = "[${evento.hora}] ${evento.detalle}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        } else {
            // Sin búsqueda muestro la bitácora en vivo, con lo más nuevo
            // abajo del todo gracias al reverseLayout.
            Card(modifier = Modifier.fillMaxWidth()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .padding(12.dp),
                    reverseLayout = true
                ) {
                    items(estado.bitacora) { evento ->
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
