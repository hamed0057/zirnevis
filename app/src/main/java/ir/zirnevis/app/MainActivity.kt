package ir.zirnevis.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import ir.zirnevis.app.ui.navigation.ZirnevisNavGraph
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.ZirnevisTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SharedIncomingMedia(
    val uri: Uri,
    val isAudio: Boolean,
    val eventId: Long = System.currentTimeMillis()
)

class MainActivity : ComponentActivity() {

    private val _sharedMedia = MutableStateFlow<SharedIncomingMedia?>(null)
    val sharedMedia = _sharedMedia.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleIncomingShareIntent(intent)

        val app = application as ZirnevisApp
        setContent {
            ZirnevisTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = ZirnevisPalette.Background
                ) {
                    ZirnevisNavGraph(
                        app = app,
                        sharedMediaFlow = sharedMedia,
                        onConsumeSharedMedia = { _sharedMedia.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val mime = intent.type.orEmpty().lowercase()
        val isVideo = mime.startsWith("video/")
        val isAudio = mime.startsWith("audio/") || mime == "application/ogg"
        if (!isVideo && !isAudio) return

        val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (streamUri != null) {
            try {
                contentResolver.takePersistableUriPermission(streamUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            _sharedMedia.value = SharedIncomingMedia(uri = streamUri, isAudio = isAudio)
        }
    }
}
