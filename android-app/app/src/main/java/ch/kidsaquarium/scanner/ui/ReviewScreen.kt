package ch.kidsaquarium.scanner.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.kidsaquarium.scanner.AppViewModel
import ch.kidsaquarium.scanner.Nav
import ch.kidsaquarium.scanner.imaging.AnimalType

@Composable
fun ReviewScreen(vm: AppViewModel) {
    val scan = vm.pendingScan
    if (scan == null) {
        // nothing pending (e.g. process death) — bounce back
        vm.navigate(Nav.Scan)
        return
    }

    var selectedType by rememberSaveable { mutableStateOf(scan.detectedType ?: AnimalType.FISH) }
    var name by rememberSaveable { mutableStateOf("") }
    val imageBitmap = remember(scan.bitmap) { scan.bitmap.asImageBitmap() }

    OceanBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Sieht super aus! ✨",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = DeepBlue,
            )
            Spacer(Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .checkerboard()
                    .border(3.dp, LightBlue, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = "Dein Tier / your animal",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    contentScale = ContentScale.Fit,
                )
            }

            Spacer(Modifier.height(16.dp))
            Text(
                "Was für ein Tier ist das? / What animal is it?",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (scan.detectedType == null) {
                Text(
                    "(konnte nicht erkannt werden — bitte wählen / not detected, please pick)",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AnimalType.entries.forEach { type ->
                    val selected = type == selectedType
                    Button(
                        onClick = { selectedType = type },
                        modifier = Modifier
                            .weight(1f)
                            .height(76.dp),
                        shape = MaterialTheme.shapes.large,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (selected) OceanBlue else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (selected) androidx.compose.ui.graphics.Color.White else DeepBlue,
                        ),
                    ) {
                        Text(type.emoji, fontSize = 30.sp)
                    }
                }
            }
            Text(
                "${selectedType.emoji} ${selectedType.label} / ${selectedType.id}",
                modifier = Modifier.padding(top = 6.dp),
                fontWeight = FontWeight.Bold,
                color = DeepBlue,
            )

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 30) name = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Name (optional)") },
                singleLine = true,
            )

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { vm.saveScan(selectedType, name, sendToAquarium = true) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp),
                shape = MaterialTheme.shapes.extraLarge,
                enabled = !vm.busy,
            ) {
                Text("💾🐠  Speichern & ins Aquarium!", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { vm.saveScan(selectedType, name, sendToAquarium = false) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
                shape = MaterialTheme.shapes.large,
                colors = ButtonDefaults.buttonColors(containerColor = SeaGreen),
                enabled = !vm.busy,
            ) {
                Text("💾  Nur speichern / save to gallery", fontSize = 16.sp)
            }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = { vm.discardPendingScan() }, enabled = !vm.busy) {
                Text("🔄  Nochmal scannen / scan again")
            }
        }
    }
}
