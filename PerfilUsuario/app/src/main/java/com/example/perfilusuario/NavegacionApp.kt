package com.example.perfilusuario

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

@Composable
fun NavegacionApp() {

    val navController = rememberNavController()

    // estado de la app, guardado con rememberSaveable
    var nombre by rememberSaveable { mutableStateOf("Benjamin Jaque") }
    var tecnologia by rememberSaveable { mutableStateOf(true) }
    var musica by rememberSaveable { mutableStateOf(false) }
    var deportes by rememberSaveable { mutableStateOf(false) }
    var volumen by rememberSaveable { mutableFloatStateOf(50f) }
    var notificaciones by rememberSaveable { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            NavHost(
                navController = navController,
                startDestination = "perfil"
            ) {
                composable("perfil") {
                    PantallaPerfil(
                        nombre = nombre,
                        onNombreChange = { nombre = it },
                        tecnologia = tecnologia,
                        onTecnologiaChange = { tecnologia = it },
                        musica = musica,
                        onMusicaChange = { musica = it },
                        deportes = deportes,
                        onDeportesChange = { deportes = it },
                        onIrConfiguracion = {
                            navController.navigate("configuracion")
                        }
                    )
                }
                composable("configuracion") {
                    PantallaConfiguracion(
                        volumen = volumen,
                        onVolumenChange = { volumen = it },
                        notificaciones = notificaciones,
                        onNotificacionesChange = { notificaciones = it },
                        onVolverPerfil = {
                            navController.popBackStack()
                        }
                    )
                }
            }
        }
    }
}
