package ir.zirnevis.app.ui.transcribe

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import ir.zirnevis.app.engine.service.BackgroundJobCoordinator
import ir.zirnevis.app.engine.service.BackgroundTranscriptionState
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.formatElapsedPersian
import ir.zirnevis.app.ui.theme.formatPersianPercent

@Composable
fun TranscribeScreen(
    jobCoordinator: BackgroundJobCoordinator,
    onCompleted: (projectId: String) -> Unit,
    onMinimizeToBackground: () -> Unit,
    onCancelAndBack: () -> Unit,
    onOpenModelManager: () -> Unit
) {
    val state by jobCoordinator.transcriptionState.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    // Single-shot guard so cancelling NEVER invokes popBackStack() twice (which popped HOME -> black screen!)
    var hasNavigatedAway by remember { mutableStateOf(false) }

    fun navigateBackOnce() {
        if (!hasNavigatedAway) {
            hasNavigatedAway = true
            onCancelAndBack()
        }
    }

    fun minimizeOnce() {
        if (!hasNavigatedAway) {
            hasNavigatedAway = true
            onMinimizeToBackground()
        }
    }

    BackHandler {
        if (state is BackgroundTranscriptionState.Running) {
            minimizeOnce()
        } else {
            jobCoordinator.clearTranscriptionError()
            navigateBackOnce()
        }
    }

    // Wait until Activity is RESUMED (in foreground) before opening Editor so finished videos
    // NEVER start playing audio in the background when the user has minimized the app!
    LaunchedEffect(state, lifecycleOwner) {
        if (hasNavigatedAway) return@LaunchedEffect
        when (val s = state) {
            is BackgroundTranscriptionState.Completed -> {
                lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    if (!hasNavigatedAway) {
                        hasNavigatedAway = true
                        jobCoordinator.consumeTranscriptionCompletion()
                        onCompleted(s.projectId)
                    }
                }
            }
            BackgroundTranscriptionState.Idle -> {
                navigateBackOnce()
            }
            else -> Unit
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(950, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Scaffold(containerColor = Color(0xFF06070B)) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(22.dp),
            contentAlignment = Alignment.Center
        ) {
            when (val s = state) {
                is BackgroundTranscriptionState.Error -> {
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = ZirnevisPalette.Surface,
                        border = BorderStroke(1.dp, ZirnevisPalette.DangerRed.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = ZirnevisPalette.DangerRed,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = "پردازش فایل متوقف شد",
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White
                            )
                            Text(
                                text = s.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = ZirnevisPalette.TextSecondary,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = { jobCoordinator.retryTranscription(s) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.Primary)
                            ) {
                                Text("تلاش مجدد")
                            }
                            OutlinedButton(
                                onClick = onOpenModelManager,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("مدیریت مدل آفلاین")
                            }
                            OutlinedButton(
                                onClick = {
                                    jobCoordinator.clearTranscriptionError()
                                    navigateBackOnce()
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("بازگشت")
                            }
                        }
                    }
                }

                is BackgroundTranscriptionState.Running -> {
                    val animatedProgress by animateFloatAsState(
                        targetValue = s.progress.overallProgress.coerceIn(0.04f, 1f),
                        animationSpec = tween(durationMillis = 360),
                        label = "bg_transcribe_progress"
                    )

                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = ZirnevisPalette.Surface,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(15.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier
                                        .size(92.dp)
                                        .scale(pulseScale)
                                        .clip(CircleShape)
                                        .background(ZirnevisPalette.Primary.copy(alpha = 0.14f))
                                )
                                if (s.progress.isIndeterminateEncoder) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(84.dp),
                                        strokeWidth = 5.dp,
                                        color = ZirnevisPalette.Primary,
                                        trackColor = ZirnevisPalette.SurfaceHighlight
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        progress = { animatedProgress },
                                        modifier = Modifier.size(84.dp),
                                        strokeWidth = 5.dp,
                                        color = ZirnevisPalette.Primary,
                                        trackColor = ZirnevisPalette.SurfaceHighlight
                                    )
                                }
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = ZirnevisPalette.AccentGold,
                                    modifier = Modifier.size(30.dp)
                                )
                            }

                            Text(
                                text = formatPersianPercent((animatedProgress * 100).toInt()),
                                style = MaterialTheme.typography.headlineLarge,
                                color = Color.White
                            )

                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = ZirnevisPalette.SurfaceElevated
                            ) {
                                Text(
                                    text = "زمان: ${formatElapsedPersian(s.elapsedSeconds)}",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ZirnevisPalette.AccentCyan
                                )
                            }

                            Text(
                                text = s.progress.stage.persianTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = ZirnevisPalette.AccentGold,
                                textAlign = TextAlign.Center
                            )

                            Text(
                                text = s.progress.detailText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = ZirnevisPalette.TextSecondary,
                                textAlign = TextAlign.Center
                            )

                            if (s.progress.isIndeterminateEncoder) {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(7.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = ZirnevisPalette.Primary,
                                    trackColor = ZirnevisPalette.SurfaceHighlight
                                )
                            } else {
                                LinearProgressIndicator(
                                    progress = { animatedProgress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(7.dp)
                                        .clip(RoundedCornerShape(4.dp)),
                                    color = ZirnevisPalette.Primary,
                                    trackColor = ZirnevisPalette.SurfaceHighlight
                                )
                            }

                            if (s.progress.liveRecognizedText.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = ZirnevisPalette.SurfaceElevated,
                                    border = BorderStroke(1.dp, ZirnevisPalette.Divider),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "«${s.progress.liveRecognizedText}»",
                                        modifier = Modifier.padding(12.dp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            // Background execution reassurance badge
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ZirnevisPalette.AccentCyan.copy(alpha = 0.10f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        Icons.Rounded.NotificationsActive,
                                        contentDescription = null,
                                        tint = ZirnevisPalette.AccentCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "می‌توانید از برنامه خارج شوید؛ پردازش در پس‌زمینه ادامه دارد",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ZirnevisPalette.AccentCyan,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { minimizeOnce() },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = ZirnevisPalette.SurfaceHighlight)
                                ) {
                                    Text("ادامه در پس‌زمینه", color = Color.White)
                                }
                                OutlinedButton(
                                    onClick = {
                                        hasNavigatedAway = true
                                        jobCoordinator.cancelTranscription()
                                        onCancelAndBack()
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, ZirnevisPalette.Divider)
                                ) {
                                    Text("لغو", color = ZirnevisPalette.DangerRed)
                                }
                            }
                        }
                    }
                }

                else -> {
                    CircularProgressIndicator(color = ZirnevisPalette.Primary)
                }
            }
        }
    }
}
