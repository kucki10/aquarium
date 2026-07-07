package ch.kidsaquarium.scanner

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ch.kidsaquarium.scanner.data.ApiClient
import ch.kidsaquarium.scanner.data.GalleryItem
import ch.kidsaquarium.scanner.data.GalleryRepository
import ch.kidsaquarium.scanner.data.KtResult
import ch.kidsaquarium.scanner.data.ServerPrefs
import ch.kidsaquarium.scanner.imaging.AnimalType
import ch.kidsaquarium.scanner.scan.ScanProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Simple in-app navigation destinations. */
sealed interface Nav {
    data object Home : Nav
    data object Connect : Nav
    data object Scan : Nav
    data object Review : Nav
    data object Gallery : Nav
    data class Detail(val itemId: String) : Nav
}

data class PendingScan(val bitmap: Bitmap, val detectedType: AnimalType?)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = ServerPrefs(application)
    val repo = GalleryRepository(application)
    private val api = ApiClient()
    private val processor = ScanProcessor(application)

    var nav by mutableStateOf<Nav>(Nav.Home)
        private set
    var serverUrl by mutableStateOf(prefs.serverUrl)
        private set
    var galleryItems by mutableStateOf(repo.list())
        private set
    var pendingScan by mutableStateOf<PendingScan?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    fun navigate(to: Nav) {
        nav = to
    }

    fun back() {
        nav = when (nav) {
            is Nav.Detail -> Nav.Gallery
            Nav.Review -> Nav.Scan
            else -> Nav.Home
        }
    }

    // ---------- scanning ----------

    /**
     * Run the full still-image pipeline. With [auto] = true (live auto-capture)
     * a failure doesn't shout a long error — live scanning simply resumes with a
     * short "trying again" note.
     */
    fun processPhoto(uri: Uri, auto: Boolean = false) {
        if (busy) return
        busy = true
        viewModelScope.launch(Dispatchers.Default) {
            val result = try {
                processor.process(uri)
            } catch (e: Exception) {
                ScanProcessor.Result.Failure("Oops: ${e.message ?: e.javaClass.simpleName}")
            }
            withContext(Dispatchers.Main) {
                busy = false
                when (result) {
                    is ScanProcessor.Result.Success -> {
                        pendingScan = PendingScan(result.bitmap, result.detectedType)
                        nav = Nav.Review
                    }
                    is ScanProcessor.Result.Failure -> {
                        android.util.Log.w(
                            ScanProcessor.TAG,
                            "still processing failed (auto=$auto): ${result.message.replace('\n', ' ')}"
                        )
                        toast(if (auto) "Nochmal… 🔍 / trying again" else result.message)
                    }
                }
            }
        }
    }

    fun discardPendingScan() {
        pendingScan = null
        nav = Nav.Scan
    }

    // ---------- gallery ----------

    fun saveScan(type: AnimalType, name: String, sendToAquarium: Boolean) {
        val scan = pendingScan ?: return
        if (busy) return
        busy = true
        viewModelScope.launch(Dispatchers.IO) {
            val item = repo.add(scan.bitmap, type, name.trim())
            val items = repo.list()
            withContext(Dispatchers.Main) {
                galleryItems = items
                pendingScan = null
                busy = false
                if (sendToAquarium) {
                    nav = Nav.Gallery
                    sendItem(item)
                } else {
                    toast("Gespeichert! / Saved!")
                    nav = Nav.Gallery
                }
            }
        }
    }

    fun sendItem(item: GalleryItem) {
        val url = serverUrl
        if (url == null) {
            toast("Zuerst verbinden! / Connect to an aquarium first!")
            nav = Nav.Connect
            return
        }
        if (busy) return
        busy = true
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) { repo.loadBitmap(item.id) }
            if (bitmap == null) {
                busy = false
                toast("Bild fehlt / image missing")
                return@launch
            }
            val result = api.sendAnimal(url, item.type, item.name, bitmap)
            busy = false
            when (result) {
                is KtResult.Ok -> toast("Schwimmt jetzt im Aquarium! 🐠")
                is KtResult.Err -> toast("Senden fehlgeschlagen / send failed: ${result.message}")
            }
        }
    }

    fun deleteItem(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repo.delete(id)
            val items = repo.list()
            withContext(Dispatchers.Main) {
                galleryItems = items
                if (nav is Nav.Detail) nav = Nav.Gallery
                toast("Gelöscht / deleted")
            }
        }
    }

    // ---------- server pairing ----------

    /** Verify a scanned/typed URL via GET /api/info and persist it on success. */
    fun connectToServer(rawUrl: String) {
        val url = ApiClient.normalize(rawUrl)
        if (url == null) {
            toast("Ungültige URL / invalid URL")
            return
        }
        if (busy) return
        busy = true
        viewModelScope.launch {
            val result = api.checkInfo(url)
            busy = false
            when (result) {
                is KtResult.Ok -> {
                    prefs.serverUrl = url
                    serverUrl = url
                    toast("Verbunden mit ${result.value}! 🌊")
                    nav = Nav.Home
                }
                is KtResult.Err -> toast("Keine Verbindung / can't connect: ${result.message}")
            }
        }
    }

    fun disconnect() {
        prefs.serverUrl = null
        serverUrl = null
        toast("Getrennt / disconnected")
    }

    private fun toast(message: String) {
        Toast.makeText(getApplication(), message, Toast.LENGTH_LONG).show()
    }
}
