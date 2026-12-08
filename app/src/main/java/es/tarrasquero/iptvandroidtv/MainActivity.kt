package es.tarrasquero.iptvandroidtv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                IptvHome()
            }
        }
    }
}

@Composable
private fun IptvHome() {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().padding(PaddingValues(32.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("IPTV Android TV", style = MaterialTheme.typography.headlineLarge)
            Text("Gestor de listas IPTV", modifier = Modifier.padding(top = 12.dp))
            Text("Primera versión en construcción", modifier = Modifier.padding(top = 8.dp))
            Button(onClick = { /* La gestión de fuentes se añadirá en el siguiente módulo. */ },
                modifier = Modifier.padding(top = 24.dp)) {
                Text("Mis listas")
            }
        }
    }
}
