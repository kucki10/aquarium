package ch.kidsaquarium.scanner.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ch.kidsaquarium.scanner.AppViewModel
import ch.kidsaquarium.scanner.Nav
import ch.kidsaquarium.scanner.data.GalleryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun GalleryScreen(vm: AppViewModel) {
    val items = vm.galleryItems

    OceanBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Text(
                "🖼  Galerie / Gallery",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp, start = 20.dp, end = 20.dp),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = DeepBlue,
                textAlign = TextAlign.Center,
            )
            WaveDivider(
                Modifier
                    .fillMaxWidth(0.5f)
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 6.dp, bottom = 10.dp)
            )

            if (items.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("🫧", fontSize = 56.sp)
                    Text(
                        "Noch keine Tiere!\nNo animals yet — scan one!",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = { vm.navigate(Nav.Scan) }, shape = MaterialTheme.shapes.large) {
                        Text("📷  Scannen / Scan", fontSize = 18.sp)
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(items, key = { it.id }) { item ->
                        GalleryCell(vm, item)
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryCell(vm: AppViewModel, item: GalleryItem) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = item.id) {
        value = withContext(Dispatchers.IO) { vm.repo.loadBitmap(item.id) }
    }

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xE9FBFEFF)) // watery translucent card
            .clickable { vm.navigate(Nav.Detail(item.id)) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .checkerboard(),
            contentAlignment = Alignment.Center,
        ) {
            bitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = item.name.ifBlank { item.type.label },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    contentScale = ContentScale.Fit,
                )
            }
            // type badge
            Text(
                item.type.emoji,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .background(Color(0xDDFFFFFF), RoundedCornerShape(50))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                fontSize = 18.sp,
            )
        }
        Text(
            item.name.ifBlank { item.type.label },
            modifier = Modifier.padding(8.dp),
            fontWeight = FontWeight.Bold,
            color = DeepBlue,
            fontSize = 15.sp,
            maxLines = 1,
        )
    }
}

@Composable
fun GalleryDetailScreen(vm: AppViewModel, itemId: String) {
    val item = vm.galleryItems.firstOrNull { it.id == itemId }
    if (item == null) {
        vm.navigate(Nav.Gallery)
        return
    }
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = itemId) {
        value = withContext(Dispatchers.IO) { vm.repo.loadBitmap(itemId) }
    }
    var confirmDelete by remember { mutableStateOf(false) }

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
                "${item.type.emoji}  ${item.name.ifBlank { item.type.label }}",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = DeepBlue,
            )
            Text(
                "${item.type.label} / ${item.type.id}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(14.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(20.dp))
                    .checkerboard(),
                contentAlignment = Alignment.Center,
            ) {
                bitmap?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = item.name,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp),
                        contentScale = ContentScale.Fit,
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { vm.sendItem(item) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp),
                shape = MaterialTheme.shapes.extraLarge,
                enabled = !vm.busy,
            ) {
                Text("🐠  Ins Aquarium schicken!", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))

            if (!confirmDelete) {
                Button(
                    onClick = { confirmDelete = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = MaterialTheme.shapes.large,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text("🗑  Löschen / Delete")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { vm.deleteItem(item.id) },
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp),
                        shape = MaterialTheme.shapes.large,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("Wirklich löschen!")
                    }
                    Button(
                        onClick = { confirmDelete = false },
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp),
                        shape = MaterialTheme.shapes.large,
                        colors = ButtonDefaults.buttonColors(containerColor = SeaGreen),
                    ) {
                        Text("Abbrechen")
                    }
                }
            }
        }
    }
}
