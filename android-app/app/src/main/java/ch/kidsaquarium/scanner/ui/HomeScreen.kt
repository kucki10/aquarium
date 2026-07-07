package ch.kidsaquarium.scanner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.kidsaquarium.scanner.AppViewModel
import ch.kidsaquarium.scanner.Nav

@Composable
fun HomeScreen(vm: AppViewModel) {
    OceanBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("🐠", fontSize = 72.sp)
            Text(
                "Kids Aquarium",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = DeepBlue,
                textAlign = TextAlign.Center,
            )
            WaveDivider(Modifier.fillMaxWidth(0.6f).padding(top = 8.dp))
            Spacer(Modifier.height(8.dp))
            Text("🐟  🐬  ⭐  🐙", fontSize = 26.sp)
            Spacer(Modifier.height(36.dp))

            Button(
                onClick = { vm.navigate(Nav.Scan) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp),
                shape = MaterialTheme.shapes.extraLarge,
            ) {
                Text("📸  Scannen / Scan", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(20.dp))

            Button(
                onClick = { vm.navigate(Nav.Gallery) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp),
                shape = MaterialTheme.shapes.extraLarge,
                colors = ButtonDefaults.buttonColors(containerColor = SeaGreen),
            ) {
                Text("🖼  Galerie / Gallery", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(40.dp))

            val url = vm.serverUrl
            AssistChip(
                onClick = { vm.navigate(Nav.Connect) },
                label = {
                    Text(
                        if (url != null) "🌊 $url" else "⚪ Nicht verbunden / not connected",
                        fontSize = 16.sp,
                    )
                },
                colors = AssistChipDefaults.assistChipColors(
                    containerColor = if (url != null) LightBlue else Color(0xE6FFFFFF),
                    labelColor = DeepBlue,
                ),
            )
        }
    }
}
