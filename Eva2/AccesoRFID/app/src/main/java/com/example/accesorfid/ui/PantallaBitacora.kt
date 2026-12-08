package com.example.accesorfid.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accesorfid.EstadoAplicacion

// Pestaña de la bitácora en pantalla completa. Acá la lista ocupa todo el
// alto que queda, sin las tarjetas de estado de la pestaña Monitoreo que
// la achicaban. Tiene buscador, filtros por tipo de evento y el contador
// de lo que hay guardado en la base de datos.
@Composable
fun PantallaBitacora(estado: EstadoAplicacion) {

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {

        // Encabezado: título y cuántos eventos quedaron guardados.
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

        // Buscador sobre los eventos guardados en la base de datos.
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

        // Chips para filtrar por tipo de evento. Los puse en una fila con
        // scroll horizontal para que entren todos sin apretarse.
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Todos", "Accesos", "Comandos", "Sesiones", "Sistema").forEach { opcion ->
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
        // en vivo (lo que va pasando ahora mismo).
        val enBusqueda = estado.busquedaBitacora.isNotBlank() || estado.filtroBitacora != "Todos"

        if (enBusqueda) {
            Text(
                text = "Resultados guardados: ${estado.eventosHistorial.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        // La lista ocupa todo el alto que falta de la pantalla. Va con
        // reverseLayout para que lo más nuevo quede pegado abajo.
        Card(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val vacia = if (enBusqueda) {
                estado.eventosHistorial.isEmpty()
            } else {
                estado.bitacora.isEmpty()
            }

            if (vacia) {
                Text(
                    text = if (enBusqueda) {
                        "No hay eventos guardados con esa búsqueda."
                    } else {
                        "Todavía no hay eventos en la bitácora."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    reverseLayout = true
                ) {
                    if (enBusqueda) {
                        items(estado.eventosHistorial) { evento ->
                            Text(
                                text = "[${evento.fecha} ${evento.hora}] ${evento.detalle}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    } else {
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
}
