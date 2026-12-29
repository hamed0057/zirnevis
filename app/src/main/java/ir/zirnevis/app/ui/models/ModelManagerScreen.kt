package ir.zirnevis.app.ui.models

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ir.zirnevis.app.domain.model.WhisperModelSpec
import ir.zirnevis.app.engine.whisper.ModelManager
import ir.zirnevis.app.ui.theme.ZirnevisPalette
import ir.zirnevis.app.ui.theme.toPersian

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelManagerScreen(
    modelManager: ModelManager,
    onBack: () -> Unit
) {
    val activeModel by modelManager.activeModel.collectAsState()

    LaunchedEffect(Unit) {
        try {
            modelManager.ensureBundledTinyAsrReady()
        } catch (_: Exception) {
        }
    }

    Scaffold(
        containerColor = ZirnevisPalette.Background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ZirnevisPalette.Background,
                    titleContentColor = ZirnevisPalette.TextPrimary
                ),
                title = {
                    Text(
                        text = "موتور آفلاین فارسی",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "بازگشت")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(WhisperModelSpec.ALL_MODELS, key = { it.id }) { spec ->
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = ZirnevisPalette.Surface,
                    border = BorderStroke(1.5.dp, ZirnevisPalette.SuccessGreen.copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = ZirnevisPalette.AccentGold.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "نسل جدید ★",
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ZirnevisPalette.AccentGold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Surface(
                                    color = ZirnevisPalette.AccentCyan.copy(alpha = 0.13f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "${spec.sizeMb.toPersian()} مگابایت",
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ZirnevisPalette.AccentCyan,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = "فعال",
                                    tint = ZirnevisPalette.SuccessGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "آماده و داخلی",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = ZirnevisPalette.SuccessGreen,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        Text(
                            text = spec.persianName,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = spec.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = ZirnevisPalette.TextSecondary
                        )

                        Text(
                            text = activeModel?.source?.persianLabel ?: "مدل داخلی برنامه • ۱۰۰٪ آفلاین و آماده",
                            style = MaterialTheme.typography.labelMedium,
                            color = ZirnevisPalette.SuccessGreen
                        )
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ZirnevisPalette.Surface.copy(alpha = 0.75f),
                    border = BorderStroke(1.dp, ZirnevisPalette.Divider)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = ZirnevisPalette.AccentGold,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "مزایای موتور جدید داخلی",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                        Text(
                            text = "• بدون نیاز به دانلود هیچ فایل اضافی یا اینترنت\n• سرعت چندبرابری و مصرف رم بسیار پایین (مناسب همه گوشی‌ها)\n• تشخیص دقیق فارسی محاوره‌ای، نیم‌فاصله‌ها و کلمات انگلیسی داخل صحبت\n• زمان‌بندی دقیق کلمه‌به‌کلمه بدون جا افتادن هیچ بخشی از ویدیوهای طولانی",
                            style = MaterialTheme.typography.bodySmall,
                            color = ZirnevisPalette.TextSecondary
                        )
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = ZirnevisPalette.Surface.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, ZirnevisPalette.Divider)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = ZirnevisPalette.AccentCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "تمامی پردازش‌های هوش مصنوعی ۱۰۰٪ روی دستگاه شما انجام می‌شود و هیچ ویدیو یا صدایی به سرور ارسال نمی‌شود.",
                            style = MaterialTheme.typography.labelMedium,
                            color = ZirnevisPalette.AccentCyan
                        )
                    }
                }
            }

            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(ZirnevisPalette.SuccessGreen, Color(0xFF059669))
                            )
                        )
                ) {
                    Button(
                        onClick = onBack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent)
                    ) {
                        Text(
                            text = "موتور آماده است — بازگشت به استودیو",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
