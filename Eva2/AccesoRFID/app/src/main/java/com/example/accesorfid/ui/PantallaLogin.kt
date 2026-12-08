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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

// Pantalla de login. Antes de usar la app hay que poner usuario y clave,
// así controlamos quién puede operar la puerta del recinto.
@Composable
fun PantallaLogin(
    usuario: String,
    clave: String,
    error: Boolean = false,
    mensajeError: String = "",
    onUsuarioChange: (String) -> Unit,
    onClaveChange: (String) -> Unit,
    onIngresar: () -> Unit,
    // Intenta levantar un bloqueo permanente con el codigo de fabrica.
    // Devuelve true si el codigo era valido.
    onRecuperar: (String) -> Boolean = { false }
) {
    // verClave cambia la transformación del campo para mostrar u ocultar
    // lo que se escribe, y cargando evita mandar dos ingresos seguidos.
    var verClave by remember { mutableStateOf(false) }
    var cargando by remember { mutableStateOf(false) }

    // Estado de la seccion de recuperacion de acceso.
    var mostrarRecuperacion by remember { mutableStateOf(false) }
    var codigoRecuperacion by remember { mutableStateOf("") }
    var mensajeRecuperacion by remember { mutableStateOf<String?>(null) }
    var recuperacionOk by remember { mutableStateOf(false) }

    // Column centrada y con scroll, porque en pantallas chicas o con el
    // teclado abierto los campos de abajo quedarían tapados.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Icono de candado arriba del título, para que se vea como una
        // pantalla de acceso.
        Icon(
            imageVector = Icons.Default.Lock,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Control de Acceso RFID",
            style = MaterialTheme.typography.headlineSmall
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Ingrese sus credenciales para continuar",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(32.dp))

        // Campo de usuario. Lo dejo sin tocar mientras está cargando para
        // que no cambie el valor a mitad del ingreso.
        OutlinedTextField(
            value = usuario,
            onValueChange = onUsuarioChange,
            label = { Text("Usuario") },
            singleLine = true,
            enabled = !cargando,
            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Campo de contraseña: sale oculto y el icono del costado deja
        // verla. Busqué cómo forzar el teclado en modo Password y así me
        // funcionó.
        OutlinedTextField(
            value = clave,
            onValueChange = onClaveChange,
            label = { Text("Contraseña") },
            singleLine = true,
            enabled = !cargando,
            visualTransformation = if (verClave) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = { verClave = !verClave }) {
                    Icon(
                        imageVector = if (verClave) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (verClave) "Ocultar contraseña" else "Mostrar contraseña"
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        // Si el login salió mal, muestro el aviso justo debajo de los campos.
        // El texto lo manda el estado: puede ser clave mala, cuantos intentos
        // quedan o la cuenta regresiva si está bloqueada.
        if (error) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = mensajeError.ifEmpty { "Usuario o contraseña incorrectos" },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Botón de ingresar: lo dejé deshabilitado mientras carga y adentro
        // muestro un indicador chico en vez del texto.
        Button(
            onClick = {
                cargando = true
                onIngresar()
                cargando = false
            },
            enabled = !cargando,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            if (cargando) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
            } else {
                Text("Ingresar")
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // ---------------------------------------------------------
        // Recuperacion de acceso: si una cuenta quedo bloqueada
        // permanentemente, con el codigo de fabrica se levanta el
        // bloqueo sin saber la clave. El codigo solo desbloquea,
        // no entra a la app.
        // ---------------------------------------------------------
        if (!mostrarRecuperacion) {
            TextButton(onClick = { mostrarRecuperacion = true }) {
                Text("¿Cuenta bloqueada? Recuperar acceso")
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = codigoRecuperacion,
                    onValueChange = {
                        codigoRecuperacion = it
                        mensajeRecuperacion = null
                    },
                    label = { Text("Código de recuperación") },
                    singleLine = true,
                    enabled = !cargando,
                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            mostrarRecuperacion = false
                            codigoRecuperacion = ""
                            mensajeRecuperacion = null
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancelar")
                    }
                    Button(
                        onClick = {
                            val ok = onRecuperar(codigoRecuperacion)
                            recuperacionOk = ok
                            mensajeRecuperacion = if (ok) {
                                "Bloqueo levantado, ya puede ingresar"
                            } else {
                                "Código incorrecto o usuario no encontrado"
                            }
                            if (ok) codigoRecuperacion = ""
                        },
                        enabled = codigoRecuperacion.isNotBlank() && !cargando,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Desbloquear")
                    }
                }

                if (mensajeRecuperacion != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = mensajeRecuperacion ?: "",
                        color = if (recuperacionOk) {
                            Color(0xFF2E7D32)
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Pie con la identificación del prototipo.
        Text(
            text = "Prototipo académico - Unidad 2",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
