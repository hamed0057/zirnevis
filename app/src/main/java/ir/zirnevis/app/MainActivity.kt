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
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SharedIncomingMedia(
    val uri: Uri,
    val mimeHint: String,
    val hasPersistableGrant: Boolean,
    val eventId: Long
)

class MainActivity : ComponentActivity() {

    private val shareEventSeq = AtomicLong(0L)
    private val _sharedMedia = MutableStateFlow<SharedIncomingMedia?>(null)
    val sharedMedia = _sharedMedia.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        // Never replay an old Share Intent when the user reopens the app from Android Recents!
        val launchedFromHistory = (intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (!launchedFromHistory) {
            handleIncomingShareIntent(intent)
        }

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
                        onConsumeSharedMedia = { consumedId ->
                            if (_sharedMedia.value?.eventId == consumedId) {
                                _sharedMedia.value = null
                            }
                        }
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
        val action = intent?.action ?: return
        if (action != Intent.ACTION_SEND &&
            action != Intent.ACTION_SEND_MULTIPLE &&
            action != Intent.ACTION_VIEW
        ) {
            return
        }

        val uri = extractIncomingUri(intent, action) ?: return
        val mime = (intent.type ?: try { contentResolver.getType(uri) } catch (_: Exception) { null })
            .orEmpty()
            .lowercase()

        // Allow video/*, audio/*, application/ogg, AND wildcard/unknown MIME ("*/*", "application/octet-stream", "")
        // which Samsung/Xiaomi/Telegram/File Managers often attach — ZirnevisNavGraph inspects real media tracks!
        val rejectedNonMedia = mime.isNotEmpty() &&
            mime != "*/*" &&
            mime != "application/octet-stream" &&
            !mime.startsWith("video/") &&
            !mime.startsWith("audio/") &&
            mime != "application/ogg"
        if (rejectedNonMedia) return

        val persistable = try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        } catch (_: Exception) {
            false
        }

        _sharedMedia.value = SharedIncomingMedia(
            uri = uri,
            mimeHint = mime,
            hasPersistableGrant = persistable,
            eventId = shareEventSeq.incrementAndGet()
        )
    }

    private fun extractIncomingUri(intent: Intent, action: String): Uri? {
        if (action == Intent.ACTION_VIEW) {
            intent.data?.let { return it }
        }
        if (action == Intent.ACTION_SEND) {
            val extra: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (extra != null) return extra
        }
        if (action == Intent.ACTION_SEND_MULTIPLE) {
            val list: ArrayList<Uri>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            list?.firstOrNull()?.let { return it }
        }
        // Fallback: many Android Galleries (Samsung, Xiaomi, Google Photos) put the shared URI in clipData or data!
        val clip = intent.clipData
        if (clip != null && clip.itemCount > 0) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { return it }
            }
        }
        return intent.data
    }
}
