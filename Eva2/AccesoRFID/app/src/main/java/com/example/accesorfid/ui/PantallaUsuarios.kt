package com.example.accesorfid.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.accesorfid.EstadoAplicacion
import com.example.accesorfid.datos.BaseDatos
import com.example.accesorfid.datos.UsuarioGestion

// Pestaña de administración de usuarios. Solo la ve el rol admin: desde
// acá se crean cuentas (admin o común) y se bloquean o desbloquean los
// usuarios comunes. El bloqueo manual es el que usa el administrador
// cuando alguien tiene la clave bloqueada por intentos fallidos.
@Composable
fun PantallaUsuarios(estado: EstadoAplicacion) {

    // Cargo la lista cada vez que se abre la pestaña.
    LaunchedEffect(Unit) { estado.recargarUsuarios() }

    // Campos del formulario de alta de usuario.
    var nombreNuevo by remember { mutableStateOf("") }
    var claveNueva by remember { mutableStateOf("") }
    var claveRepetida by remember { mutableStateOf("") }
    var rolNuevo by remember { mutableStateOf(BaseDatos.ROL_COMUN) }

    // Errores que reviso antes de mandar a la base, para no depender
    // de una respuesta asíncrona en el formulario.
    val errorFormulario = when {
        nombreNuevo.isBlank() -> "Escriba el nombre del usuario"
        estado.usuariosGestion.any {
            it.usuario.equals(nombreNuevo.trim(), ignoreCase = true)
        } -> "Ya existe un usuario con ese nombre"
        claveNueva.length < 6 -> "La clave debe tener al menos 6 caracteres"
        claveNueva != claveRepetida -> "Las claves no coinciden"
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {

        // ---------------------------------------------------------
        // Formulario para crear un usuario
        // ---------------------------------------------------------
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.PersonAdd,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Crear usuario",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = nombreNuevo,
                    onValueChange = { nombreNuevo = it },
                    label = { Text("Nombre de usuario") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = claveNueva,
                    onValueChange = { claveNueva = it },
                    label = { Text("Clave (mínimo 6 caracteres)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = claveRepetida,
                    onValueChange = { claveRepetida = it },
                    label = { Text("Repita la clave") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))

                // Rol de la cuenta nueva.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = rolNuevo == BaseDatos.ROL_COMUN,
                        onClick = { rolNuevo = BaseDatos.ROL_COMUN }
                    )
                    Text("Común", style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.width(16.dp))
                    RadioButton(
                        selected = rolNuevo == BaseDatos.ROL_ADMIN,
                        onClick = { rolNuevo = BaseDatos.ROL_ADMIN }
                    )
                    Text("Administrador", style = MaterialTheme.typography.bodyMedium)
                }

                // Aviso de lo que falta corregir en el formulario.
                val mostrarError = nombreNuevo.isNotBlank() && errorFormulario != null
                if (mostrarError) {
                    Text(
                        text = errorFormulario ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                Button(
                    onClick = {
                        estado.crearUsuario(nombreNuevo.trim(), claveNueva, rolNuevo)
                        nombreNuevo = ""
                        claveNueva = ""
                        claveRepetida = ""
                        rolNuevo = BaseDatos.ROL_COMUN
                    },
                    enabled = errorFormulario == null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Crear usuario")
                }
            }
        }

        // ---------------------------------------------------------
        // Resultado de la ultima accion (crear, bloquear, desbloquear)
        // ---------------------------------------------------------
        if (estado.mensajeGestion.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = estado.mensajeGestion,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "OK",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clickable { estado.limpiarMensajeGestion() }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ---------------------------------------------------------
        // Lista de usuarios registrados
        // ---------------------------------------------------------
        Text(
            text = "Usuarios registrados (${estado.usuariosGestion.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (estado.usuariosGestion.isEmpty()) {
            Text(
                text = "Cargando usuarios...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        estado.usuariosGestion.forEach { u ->
            TarjetaUsuario(estado, u)
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

// Fila de un usuario: nombre, rol, estado del bloqueo y los botones de
// bloquear o desbloquear. Solo se puede tocar a los usuarios comunes y
// nunca a la cuenta con la que se esta entrando.
@Composable
private fun TarjetaUsuario(estado: EstadoAplicacion, u: UsuarioGestion) {

    val bloqueado = u.estaBloqueado()
    val esSesionActual = u.usuario == estado.usuario
    val puedeGestionar = u.rol == BaseDatos.ROL_COMUN && !esSesionActual

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (u.rol == BaseDatos.ROL_ADMIN) {
                        Icons.Default.People
                    } else {
                        Icons.Default.PersonAdd
                    },
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (u.rol == BaseDatos.ROL_ADMIN) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = u.usuario,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (u.rol == BaseDatos.ROL_ADMIN) "Admin" else "Común",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (u.rol == BaseDatos.ROL_ADMIN) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }

                    // Estado de la cuenta y, si hubo intentos fallidos,
                    // cuanto falta para el proximo bloqueo.
                    Text(
                        text = when {
                            u.permanente -> "Bloqueada permanentemente"
                            bloqueado -> "Bloqueada hasta las ${u.horaDeDesbloqueo()}"
                            else -> "Activa"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (bloqueado) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    if (!bloqueado && (u.intentos > 0 || u.bloqueos > 0)) {
                        Text(
                            text = "Intentos fallidos: ${u.intentos}/${BaseDatos.MAX_INTENTOS}" +
                                if (u.bloqueos > 0) " · Bloqueos: ${u.bloqueos}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (esSesionActual) {
                    Text(
                        text = "Tu cuenta",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Botones de gestion solo para usuarios comunes ajenos.
            if (puedeGestionar) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    if (bloqueado) {
                        Button(
                            onClick = { estado.desbloquearUsuario(u.usuario) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LockOpen,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Desbloquear")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { estado.bloquearUsuario(u.usuario) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Block,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Bloquear", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
