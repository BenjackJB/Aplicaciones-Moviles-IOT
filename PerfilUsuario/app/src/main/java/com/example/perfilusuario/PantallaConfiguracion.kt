package com.example.perfilusuario

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun PantallaConfiguracion(
    volumen: Float,
    onVolumenChange: (Float) -> Unit,
    notificaciones: Boolean,
    onNotificacionesChange: (Boolean) -> Unit,
    onVolverPerfil: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(
            text = "Configuración",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Volumen",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        Slider(
            value = volumen,
            onValueChange = onVolumenChange,
            valueRange = 0f..100f,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = notificaciones,
                onCheckedChange = onNotificacionesChange
            )
            Text(text = "Activar notificaciones")
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Volumen: ${volumen.toInt()}",
            style = MaterialTheme.typography.bodyLarge
        )

        Text(
            text = if (notificaciones) {
                "Notificaciones: activadas"
            } else {
                "Notificaciones: desactivadas"
            },
            style = MaterialTheme.typography.bodyLarge
        )

        Spacer(modifier = Modifier.height(32.dp))

        Button(onClick = onVolverPerfil) {
            Text(text = "Volver al Perfil")
        }
    }
}
