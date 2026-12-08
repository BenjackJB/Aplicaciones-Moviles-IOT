package com.example.accesorfid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.accesorfid.datos.BaseDatos
import com.example.accesorfid.ui.PantallaActivador
import com.example.accesorfid.ui.PantallaBitacora
import com.example.accesorfid.ui.PantallaConexion
import com.example.accesorfid.ui.PantallaLogin
import com.example.accesorfid.ui.PantallaMonitoreo
import com.example.accesorfid.ui.PantallaUsuarios
import com.example.accesorfid.ui.TemaAccesoRFID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Primero cargo el tema y después mi composable principal.
        // enableEdgeToEdge() lo dejé para que el contenido llegue hasta
        // los bordes de la pantalla.
        setContent {
            TemaAccesoRFID {
                AplicacionAcceso()
            }
        }
    }
}

// Primera pantalla que se dibuja: si no hay sesión iniciada muestro el
// login, y si ya entró le paso el estado para que cargue las pestañas.
@Composable
fun AplicacionAcceso(estado: EstadoAplicacion = viewModel()) {

    // El ViewModel me dice si la sesión sigue abierta o si hay que volver
    // a ingresar.
    if (!estado.sesionIniciada) {
        PantallaLogin(
            usuario = estado.usuarioIngresado,
            clave = estado.claveIngresada,
            error = estado.errorLogin,
            mensajeError = estado.mensajeErrorLogin,
            onUsuarioChange = { estado.usuarioIngresado = it },
            onClaveChange = { estado.claveIngresada = it },
            onIngresar = {
                estado.ingresar(estado.usuarioIngresado, estado.claveIngresada)
            },
            onRecuperar = { codigo -> estado.recuperarAcceso(codigo) }
        )
        return
    }

    ContenidoConNavegacion(estado)
}

// Contenido de la app ya logueada: barra arriba con el usuario y el estado
// del Bluetooth, y abajo las pestañas.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContenidoConNavegacion(estado: EstadoAplicacion) {

    // Usé rememberSaveable para que la pestaña elegida no se pierda si
    // giro la pantalla. La bitácora es un registro de auditoría: la ve
    // solo el rol admin, igual que la de Usuarios.
    var pestana by rememberSaveable { mutableIntStateOf(0) }
    val esAdmin = estado.rolSesion == BaseDatos.ROL_ADMIN
    val nombres = if (esAdmin) {
        listOf("Conexión", "Monitoreo", "Activador", "Bitácora", "Usuarios")
    } else {
        listOf("Conexión", "Monitoreo", "Activador")
    }
    // Salto a la pestaña de la bitácora (indice 3). Si la sesion no es
    // admin la pestaña no existe, y paso null para que Monitoreo ni
    // muestre el boton.
    val irABitacora: (() -> Unit)? = if (esAdmin) ({ pestana = 3 }) else null
    // Si la sesion cambio de rol y la pestaña guardada ya no existe,
    // vuelvo a la primera para no quedar en una pantalla vacia.
    val pestanaEfectiva = if (pestana < nombres.size) pestana else 0

    // El Scaffold me da la barra de arriba, la de abajo y el espacio
    // de contenido en el medio.
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "Control de Acceso RFID",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    // Botón de salir: cierra la sesión y me vuelve al login.
                    IconButton(onClick = { estado.salir() }) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Cerrar sesión")
                    }
                }
            )
        },
        bottomBar = {
            // Recorro la lista de nombres para armar cada pestaña con su
            // icono y su etiqueta.
            NavigationBar {
                nombres.forEachIndexed { indice, nombre ->
                    NavigationBarItem(
                        selected = pestanaEfectiva == indice,
                        onClick = { pestana = indice },
                        icon = {
                            Icon(
                                imageVector = when (indice) {
                                    0 -> Icons.Default.SettingsRemote
                                    1 -> Icons.Default.Sensors
                                    2 -> Icons.Default.PlayArrow
                                    3 -> Icons.Default.History
                                    else -> Icons.Default.People
                                },
                                contentDescription = nombre
                            )
                        },
                        label = { Text(nombre) }
                    )
                }
            }
        }
    ) { relleno ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(relleno)
        ) {
            // Fila chiquita con el usuario que entró y el estado de la
            // conexión (Bluetooth o WiFi), así se ve de un vistazo en
            // cualquier pestaña.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Usuario: ${estado.usuario} (${estado.rolSesion})",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = run {
                        // La vía que está usando la app ahora mismo
                        val via = if (estado.modoConexion ==
                            com.example.accesorfid.wifi.ModoConexion.WIFI
                        ) {
                            "WiFi"
                        } else {
                            "Bluetooth"
                        }
                        when (estado.estadoConexion) {
                            com.example.accesorfid.bluetooth.EstadoConexion.CONECTADO -> "$via: conectado"
                            com.example.accesorfid.bluetooth.EstadoConexion.CONECTANDO -> "$via: conectando"
                            com.example.accesorfid.bluetooth.EstadoConexion.RECONECTANDO -> "$via: reconectando"
                            com.example.accesorfid.bluetooth.EstadoConexion.ERROR -> "$via: error"
                            else -> "$via: sin conexión"
                        }
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            }

            HorizontalDivider()

            Spacer(modifier = Modifier.width(4.dp))

            // Acá cambio de pantalla según la pestaña elegida abajo.
            // El boton "Ver completa" de Monitoreo salta a la pestaña de
            // la bitácora (indice 3), que solo existe para el admin.
            when (pestanaEfectiva) {
                0 -> PantallaConexion(estado)
                1 -> PantallaMonitoreo(estado, irABitacora)
                2 -> PantallaActivador(estado)
                3 -> PantallaBitacora(estado)
                else -> PantallaUsuarios(estado)
            }
        }
    }
}
