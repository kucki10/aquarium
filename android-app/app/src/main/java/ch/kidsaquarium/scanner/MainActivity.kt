package ch.kidsaquarium.scanner

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import ch.kidsaquarium.scanner.ui.ConnectScreen
import ch.kidsaquarium.scanner.ui.GalleryDetailScreen
import ch.kidsaquarium.scanner.ui.GalleryScreen
import ch.kidsaquarium.scanner.ui.HomeScreen
import ch.kidsaquarium.scanner.ui.KidsAquariumTheme
import ch.kidsaquarium.scanner.ui.ReviewScreen
import ch.kidsaquarium.scanner.ui.ScanScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge on all API levels; the app theme is always light, so force
        // dark system-bar icons (legible over the pale ocean background).
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        setContent {
            KidsAquariumTheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AppRoot()
                }
            }
        }
    }
}

@Composable
private fun AppRoot(vm: AppViewModel = viewModel()) {
    BackHandler(enabled = vm.nav != Nav.Home) { vm.back() }
    when (val nav = vm.nav) {
        Nav.Home -> HomeScreen(vm)
        Nav.Connect -> ConnectScreen(vm)
        Nav.Scan -> ScanScreen(vm)
        Nav.Review -> ReviewScreen(vm)
        Nav.Gallery -> GalleryScreen(vm)
        is Nav.Detail -> GalleryDetailScreen(vm, nav.itemId)
    }
}
