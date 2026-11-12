package com.example.accesorfid.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accesorfid.EstadoAplicacion
import com.example.accesorfid.bluetooth.EstadoConexion

// Pestaña del activador. Desde acá mando comandos al Arduino con botones,
// un slider, un switch, radio buttons y un campo de texto libre.
@Composable
fun PantallaActivador(estado: EstadoAplicacion) {

    // Lo guardo en una variable para habilitar o deshabilitar todos los
    // controles a la vez según si hay conexión.
    val conectado = estado.estadoConexion == EstadoConexion.CONECTADO

    // Column con scroll porque la pantalla se queda corta con todos los
    // controles uno abajo del otro.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {

        // ---------------------------------------------------------
        // Apertura y cierre de puerta
        // ---------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Control de puerta",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { estado.abrirPuerta() },
                        enabled = conectado,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Abrir puerta")
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    OutlinedButton(
                        onClick = { estado.cerrarPuerta() },
                        enabled = conectado,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Cerrar puerta")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---------------------------------------------------------
        // Slider del angulo del servomotor
        // ---------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Ángulo del servomotor",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${estado.anguloServo.toInt()}°",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                // Usé onValueChangeFinished para mandar el ángulo una sola
                // vez, cuando suelto el slider, y no en cada movidita.
                Slider(
                    value = estado.anguloServo,
                    onValueChange = { estado.anguloServo = it },
                    onValueChangeFinished = { estado.enviarAngulo() },
                    enabled = conectado,
                    valueRange = 0f..180f,
                    steps = 17,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---------------------------------------------------------
        // Switch de lampara
        // ---------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Lámpara de la puerta",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (estado.lamparaEncendida) "Encendida" else "Apagada",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // Al tocar el switch guardo el estado y mando el comando
                // al Arduino en el mismo momento.
                Switch(
                    checked = estado.lamparaEncendida,
                    onCheckedChange = {
                        estado.lamparaEncendida = it
                        estado.enviarLampara()
                    },
                    enabled = conectado
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---------------------------------------------------------
        // Radio buttons del modo de operacion
        // ---------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Modo de operación",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))

                // Los tres modos salen de una lista; al elegir uno guardo
                // la selección y la envío.
                val modos = listOf("Manual", "Semiautomático", "Automático")
                modos.forEach { modo ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        RadioButton(
                            selected = estado.modoOperacion == modo,
                            onClick = {
                                estado.modoOperacion = modo
                                estado.enviarModo()
                            },
                            enabled = conectado
                        )
                        Text(text = modo, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---------------------------------------------------------
        // Campo de texto libre
        // ---------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Enviar dato al dispositivo",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = estado.datoASender,
                    onValueChange = { estado.datoASender = it },
                    label = { Text("Escriba un dato") },
                    singleLine = true,
                    enabled = conectado,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                // El botón solo se activa si hay conexión y hay algo
                // escrito en el campo.
                Button(
                    onClick = { estado.enviarDatoLibre() },
                    enabled = conectado && estado.datoASender.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Enviar")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Dejo visible el último comando que mandé, me sirvió para
        // confirmar que llegó bien.
        Text(
            text = "Último comando enviado: ${estado.ultimoComandoEnviado}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
