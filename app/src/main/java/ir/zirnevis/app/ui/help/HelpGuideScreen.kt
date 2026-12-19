package ir.zirnevis.app.ui.help

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pinch
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ir.zirnevis.app.ui.editor.components.StudioAccordionSection
import ir.zirnevis.app.ui.theme.ZirnevisPalette

private enum class HelpSection {
    BUTTON_MAP,
    QUICK_START,
    DIRECT_EDIT,
    ACCURACY_SYNC,
    FRAMING_TRIM,
    VOICE_AND_SRT,
    PRIVACY
}

/**
 * Clean Visual & Accordion Help Guide with interactive visual button map, gesture preview,
 * real step-by-step Persian examples, and store-neutral 100% offline privacy disclosure.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpGuideScreen(
    onBack: () -> Unit
) {
    var openSection by remember { mutableStateOf<HelpSection?>(HelpSection.BUTTON_MAP) }

    Scaffold(
        containerColor = Color(0xFF06070B),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF06070B),
                    titleContentColor = Color.White
                ),
                title = {
                    Text(
                        text = "راهنمای تصویری و مثال‌ها",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "بازگشت",
                            tint = Color.White
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Visual Interactive Gestures & Mini-Stage Diagram
            item {
                VisualStageGesturePreviewCard()
            }

            // 1. Visual Toolbar & Dock Button Map (default open)
            item {
                StudioAccordionSection(
                    title = "۱. راهنمای تصویری دکمه‌های صفحه ویرایش",
                    subtitle = "هر دکمه و آیکون در نوار بالا و پایین دقیقاً چه‌کاری انجام می‌دهد",
                    icon = Icons.Rounded.Widgets,
                    accentColor = ZirnevisPalette.AccentCyan,
                    expanded = openSection == HelpSection.BUTTON_MAP,
                    onToggle = {
                        openSection = if (openSection == HelpSection.BUTTON_MAP) null else HelpSection.BUTTON_MAP
                    }
                ) {
                    Text(
                        text = "نوار بالای صفحه ویرایشگر:",
                        style = MaterialTheme.typography.labelLarge,
                        color = ZirnevisPalette.AccentCyan
                    )
                    VisualButtonRow(
                        icon = Icons.Rounded.Edit,
                        badgeTint = ZirnevisPalette.AccentCyan,
                        label = "نام پروژه (با آیکون مداد)",
                        desc = "با لمس نام ویدیو در بالای صفحه می‌توانید اسم دلخواه (مثلاً «ویدیو آموزشی اینستاگرام») بگذارید."
                    )
                    VisualButtonRow(
                        icon = Icons.AutoMirrored.Rounded.Undo,
                        badgeTint = Color.White,
                        label = "برگشت (Undo) و جلو (Redo)",
                        desc = "هر تغییری را تا ۴۰ مرحله به عقب یا جلو برگردانید.",
                        secondIcon = Icons.AutoMirrored.Rounded.Redo
                    )
                    VisualButtonRow(
                        icon = Icons.Rounded.GridOn,
                        badgeTint = ZirnevisPalette.AccentCyan,
                        label = "منطقه امن ریلز و تیک‌تاک",
                        desc = "نواحی قرمز دکمه‌های لایک و کپشن را نشان می‌دهد تا زیرنویس زیر دکمه‌ها پنهان نشود."
                    )
                    VisualButtonRow(
                        icon = Icons.AutoMirrored.Rounded.HelpOutline,
                        badgeTint = ZirnevisPalette.AccentGold,
                        label = "دکمه راهنما (؟)",
                        desc = "باز کردن همین صفحه راهنمای تصویری و مثال‌ها در هر لحظه."
                    )
                    VisualButtonRow(
                        icon = Icons.Rounded.ZoomIn,
                        badgeTint = ZirnevisPalette.AccentCyan,
                        label = "دکمه ۱x / ۲x / ۴x کنار تایم‌لاین",
                        desc = "بزرگ‌نمایی روی موج صدای واقعی گوینده برای دیدن دقیق شروع و پایان هر جمله."
                    )

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                    Text(
                        text = "۵ دکمه نوار پایین (به‌صورت کشویی / پله‌ای باز و بسته می‌شوند):",
                        style = MaterialTheme.typography.labelLarge,
                        color = ZirnevisPalette.Primary
                    )
                    Text(
                        text = "برای داشتن تصویر بزرگ ویدیو، منوها به‌صورت پیش‌فرض بسته هستند؛ با لمس هر دکمه باز می‌شود و با زدن دکمه پخش ویدیو یا «بستن» دوباره بسته می‌شود.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ZirnevisPalette.TextSecondary
                    )
                    VisualButtonRow(
                        icon = Icons.Rounded.AutoAwesome,
                        badgeTint = ZirnevisPalette.Primary,
                        label = "طرح‌ها",
                        desc = "۱۸ طرح متحرک فارسی + ۶ پکیج آماده یک‌کلیکی + ذخیره طرح اختصاصی خودتان."
                    )
                    VisualButtonRow(
                        icon = Icons.Rounded.AspectRatio,
                        badgeTint = ZirnevisPalette.SuccessGreen,
                        label = "کادر و برش",
                        desc = "۸ قالب استاندارد (اصلی / ۹:۱۶ / ۴:۵ / ۳:۴ / ۱:۱ / ۴:۳ / ۱۶:۹ / ۲۱:۹)، پس‌زمینه تار، بزرگ‌نمایی، حالت آینه‌ای و برش ویدیو."
                    )
                    VisualButtonRow(
                        icon = Icons.Rounded.EditNote,
                        badgeTint = ZirnevisPalette.AccentCyan,
                        label = "متن",
                        desc = "لیست کامل جملات، همگام‌سازی ±۵۰ms، جایگزینی یکجا، رسمی/محاوره‌ای و ورود فایل SRT/VTT."
                    )
                    VisualButtonRow(
                        icon = Icons.Rounded.Palette,
                        badgeTint = ZirnevisPalette.AccentGold,
                        label = "ظاهر",
                        desc = "۱۹ فونت فارسی + فونت دلخواه (.ttf)، رنگ‌ها، سایه، انیمیشن، ایموجی، آیدی پیج و زاویه."
                    )
                    VisualButtonRow(
                        icon = Icons.Rounded.IosShare,
                        badgeTint = ZirnevisPalette.PrimaryMagenta,
                        label = "خروجی (و دکمه «ذخیره» بالا)",
                        desc = "ذخیره MP4 با کیفیت اصلی/۱۰۸۰p/۷۲۰p، خروجی پرده‌سبز (CapCut) و فایل SRT/VTT/TXT."
                    )
                }
            }

            // 2. Quick Start
            item {
                StudioAccordionSection(
                    title = "۲. شروع سریع در ۳ قدم + اشتراک از گالری",
                    subtitle = "سریع‌ترین روش ساخت زیرنویس برای هر ویدیو",
                    icon = Icons.Rounded.PlayCircleOutline,
                    accentColor = ZirnevisPalette.Primary,
                    expanded = openSection == HelpSection.QUICK_START,
                    onToggle = {
                        openSection = if (openSection == HelpSection.QUICK_START) null else HelpSection.QUICK_START
                    }
                ) {
                    GuideBullet("در صفحه اصلی روی «پروژه جدید ویدیو» (از گالری یا فایل منیجر گوشی) بزنید و فیلم یا فایل صوتی را انتخاب کنید.", ZirnevisPalette.Primary)
                    GuideBullet("روش میان‌بر: مستقیم داخل گالری گوشی یا تلگرام روی ویدیو بزنید «اشتراک‌گذاری (Share) ← زیرنویس خودکار».", ZirnevisPalette.Primary)
                    GuideBullet("کیفیت تشخیص (سریع/فوق‌دقیق) و لحن نوشتار فارسی (محاوره‌ای یا رسمی) را انتخاب و شروع را بزنید؛ پردازش حتی در پس‌زمینه ادامه دارد و پس از پایان اعلان می‌دهد (بدون پخش ناخواسته صدا).", ZirnevisPalette.Primary)
                    GuideExampleBox(
                        accent = ZirnevisPalette.Primary,
                        title = "مثال عملی:",
                        body = "یک ویدیوی ۳۰ ثانیه‌ای از گالری انتخاب می‌کنید ← روی «سریع و دقیق (پیشنهادی)» شروع را می‌زنید ← حدود ۱۵ ثانیه بعد زیرنویس کلمه‌به‌کلمه آماده ویرایش و ذخیره در گالری (Movies/Zirnevis) است."
                    )
                }
            }

            // 3. Direct On-Video Editing
            item {
                StudioAccordionSection(
                    title = "۳. ویرایش مستقیم متن روی خود ویدیو (با مثال)",
                    subtitle = "اصلاح کلمه، رنگ تک‌کلمه و جابه‌جایی فقط یک جمله خاص",
                    icon = Icons.Rounded.TouchApp,
                    accentColor = ZirnevisPalette.AccentCyan,
                    expanded = openSection == HelpSection.DIRECT_EDIT,
                    onToggle = {
                        openSection = if (openSection == HelpSection.DIRECT_EDIT) null else HelpSection.DIRECT_EDIT
                    }
                ) {
                    GuideBullet("کافیست مستقیم روی متن زیرنویس روی تصویر بزنید تا پنجره «ویرایش مستقیم زیرنویس» باز شود.", ZirnevisPalette.AccentCyan)
                    GuideBullet("می‌توانید کل جمله را اصلاح کنید، روی یک کلمه بزنید و رنگ/سایز اختصاصی بدهید، خط دوم انگلیسی بنویسید یا فقط همان یک جمله را بالا/وسط/پایین ببرید.", ZirnevisPalette.AccentCyan)
                    GuideExampleBox(
                        accent = ZirnevisPalette.AccentCyan,
                        title = "مثال واقعی (اصلاح متن و جابه‌جایی یک جمله):",
                        body = "فرض کنید نوشته «امروز ده ترفند یادت میدم» ولی گوینده گفته «سه ترفند» و متن روی صورت افتاده:\n۱) مستقیم روی متن روی ویدیو بزنید.\n۲) «ده» را به «سه» اصلاح کنید.\n۳) روی کلمه «سه» بزنید و رنگ قرمز + بزرگ‌تر (۱.۲۵x) را انتخاب کنید.\n۴) در بخش «موقعیت اختصاصی فقط برای این جمله» روی «بالا» بزنید و ذخیره را بزنید!"
                    )
                }
            }

            // 4. Accuracy, Dictionary & Sync
            item {
                StudioAccordionSection(
                    title = "۴. ترفندهای حداکثر دقت، واژه‌نامه پیج و همگام‌سازی",
                    subtitle = "چطور کلمات تخصصی درست نوشته شوند و هماهنگی دقیق شود",
                    icon = Icons.Rounded.Tune,
                    accentColor = ZirnevisPalette.AccentGold,
                    expanded = openSection == HelpSection.ACCURACY_SYNC,
                    onToggle = {
                        openSection = if (openSection == HelpSection.ACCURACY_SYNC) null else HelpSection.ACCURACY_SYNC
                    }
                ) {
                    GuideBullet("حالت «سریع و دقیق (پیشنهادی)» بهترین سرعت و دقت را دارد. حالت «فوق‌دقیق» فقط برای محیط‌های خیلی شلوغ است.", ZirnevisPalette.AccentGold)
                    GuideBullet("«حذف نویز» را فقط وقتی موسیقی بلند یا صدای باد هست روشن کنید (در صدای معمولی خاموش باشد تا کلمات آرام حفظ شوند).", ZirnevisPalette.AccentGold)
                    GuideBullet("در صفحه اصلی، بخش «واژه‌نامه پیج» اسم برند و کلمات خاص خود را ثبت کنید تا هوش مصنوعی همیشه درست بنویسد.", ZirnevisPalette.AccentGold)
                    GuideBullet("در تب «متن ← ابزارهای متن و همگام‌سازی» دکمه‌های «۵۰ms- زودتر / ۵۰ms+ دیرتر» کل زیرنویس را یکجا تنظیم می‌کنند.", ZirnevisPalette.AccentGold)
                    GuideExampleBox(
                        accent = ZirnevisPalette.AccentGold,
                        title = "مثال واژه‌نامه پیج:",
                        body = "اگر اسم برندتان «آرتمیس» است یا هوش مصنوعی «اینستاگرام» را اشتباه می‌نویسد، قانون «ایسنتا ← اینستاگرام» را یک‌بار در واژه‌نامه ثبت کنید تا در همه ویدیوها خودکار اصلاح شود."
                    )
                }
            }

            // 5. Framing, Trim & Green Screen
            item {
                StudioAccordionSection(
                    title = "۵. کادربندی ریلز، برش (Trim) و پرده‌سبز CapCut",
                    subtitle = "آماده‌سازی ویدیو برای اینستاگرام، یوتیوب و تدوین حرفه‌ای",
                    icon = Icons.Rounded.ContentCut,
                    accentColor = ZirnevisPalette.SuccessGreen,
                    expanded = openSection == HelpSection.FRAMING_TRIM,
                    onToggle = {
                        openSection = if (openSection == HelpSection.FRAMING_TRIM) null else HelpSection.FRAMING_TRIM
                    }
                ) {
                    GuideBullet("اگر ویدیویتان از قبل ادیت شده، حالت «اصلی ویدیو» هیچ برش یا تغییری در ابعادش نمی‌دهد.", ZirnevisPalette.SuccessGreen)
                    GuideBullet("۸ نسبت ابعاد کامل (اصلی، ۹:۱۶ ریلز، ۴:۵ پست، ۳:۴ پرتره، ۱:۱ مربع، ۴:۳ آموزشی، ۱۶:۹ یوتیوب، ۲۱:۹ سینمایی) + تنظیم شدت تاری پس‌زمینه، بزرگ‌نمایی (Zoom) و حالت آینه‌ای سلفی.", ZirnevisPalette.SuccessGreen)
                    GuideBullet("با اسلایدر «برش ابتدا و انتها (Trim)» ثانیه‌های اضافی اول و آخر ویدیو را حذف کنید؛ زیرنویس‌ها خودکار هماهنگ می‌مانند.", ZirnevisPalette.SuccessGreen)
                    GuideBullet("در تب «خروجی»، حالت «پرده‌سبز» فقط زیرنویس متحرک روی پس‌زمینه سبز خروجی می‌دهد تا در CapCut/Premiere با Chroma Key روی ویدیوی اصلی بیندازید.", ZirnevisPalette.SuccessGreen)
                    GuideExampleBox(
                        accent = ZirnevisPalette.SuccessGreen,
                        title = "مثال تبدیل ویدیوی افقی به ریلز:",
                        body = "تب «کادر و برش» ← «۹:۱۶ ریلز» ← «پس‌زمینه تار» ← بخش «برش ویدیو» برای حذف ۲ ثانیه اول اضافه ← ذخیره ۱۰۸۰p."
                    )
                }
            }

            // 6. Audio-to-Subtitle (Green/Black Overlay + SRT) & Voice-to-Reels & SRT Import
            item {
                StudioAccordionSection(
                    title = "۶. تبدیل فایل صدا/ویس به زیرنویس متحرک + ورود SRT",
                    subtitle = "خروجی پرده‌سبز، مشکی Overlay و SRT هماهنگ با فایل صدا",
                    icon = Icons.Rounded.GraphicEq,
                    accentColor = Color(0xFFFB923C),
                    expanded = openSection == HelpSection.VOICE_AND_SRT,
                    onToggle = {
                        openSection = if (openSection == HelpSection.VOICE_AND_SRT) null else HelpSection.VOICE_AND_SRT
                    }
                ) {
                    GuideBullet("صدا به زیرنویس مستقیم (سریع): در صفحه اصلی روی «صدا به زیرنویس» بزنید (یا ویس را مستقیم از تلگرام به برنامه Share کنید) و حالت «زیرنویس مستقیم (سریع)» را انتخاب کنید.", Color(0xFFFB923C))
                    GuideBullet("طرح متحرک و فونت دلخواهتان را انتخاب کنید و سپس با «پرده‌سبز (Chroma)» یا «مشکی (Overlay)» یا فایل «SRT / VTT / متن» خروجی بگیرید تا در CapCut، InShot، Premiere و یوتیوب روی هر ویدیویی استفاده کنید!", Color(0xFFFB923C))
                    GuideBullet("اگر هم می‌خواهید از ویس یک ویدیوی آماده برای اینستاگرام بسازید، حالت «ریلز با موج صدا و عکس» را انتخاب کنید.", Color(0xFFFB923C))
                    GuideBullet("ورود فایل SRT/VTT آماده: پس از انتخاب ویدیو روی «چسباندن فایل زیرنویس آماده» بزنید (یا داخل تب «متن ← ابزارهای متن ← ورود SRT/VTT») تا در ۱ ثانیه روی ویدیو بنشیند.", Color(0xFFFB923C))
                    GuideExampleBox(
                        accent = Color(0xFFFB923C),
                        title = "مثال استفاده از خروجی صدا در CapCut و Premiere:",
                        body = "فایل ویس نریشن خودتان را در «صدا به زیرنویس» می‌دهید ← طرح «هایلایت» یا «وایرال رنگی» را انتخاب می‌کنید ← در تب «خروجی» روی «پرده‌سبز» (یا «مشکی Overlay» برای طرح‌های نئونی) ذخیره می‌کنید ← داخل CapCut روی ویدیوی خودتان می‌اندازید و با یک لمس Chroma Key پس‌زمینه حذف می‌شود!"
                    )
                }
            }

            // 7. Privacy & Offline Policy (store-neutral!)
            item {
                StudioAccordionSection(
                    title = "۷. حریم خصوصی، امنیت و پردازش ۱۰۰٪ آفلاین",
                    subtitle = "اطلاعات و ویدیوهای شما هرگز از گوشی خارج نمی‌شوند",
                    icon = Icons.Rounded.Lock,
                    accentColor = ZirnevisPalette.SuccessGreen,
                    expanded = openSection == HelpSection.PRIVACY,
                    onToggle = {
                        openSection = if (openSection == HelpSection.PRIVACY) null else HelpSection.PRIVACY
                    }
                ) {
                    GuideBullet("تمام مراحل تشخیص گفتار، ساخت زیرنویس و رندر ویدیو ۱۰۰٪ به‌صورت محلی روی پردازنده گوشی شما انجام می‌شود.", ZirnevisPalette.SuccessGreen)
                    GuideBullet("هیچ ویدیو، صدا، متن یا اطلاعات شخصی به هیچ سروری ارسال، ذخیره یا با شخص ثالثی به اشتراک گذاشته نمی‌شود.", ZirnevisPalette.SuccessGreen)
                    GuideBullet("اینترنت فقط در صورتی مصرف می‌شود که خود کاربر بخواهد مدل ۵۷۴ مگابایتی را یک‌بار دانلود کند؛ پس از نصب مدل (یا همراه بسته دیتای آفلاین OBB)، برنامه کاملاً بدون اینترنت کار می‌کند.", ZirnevisPalette.SuccessGreen)
                    GuideBullet("دسترسی به ویدیوها فقط از طریق انتخابگر امن خود سیستم‌عامل اندروید انجام می‌شود.", ZirnevisPalette.SuccessGreen)
                }
            }

            item { Spacer(Modifier.height(18.dp)) }
        }
    }
}

@Composable
private fun VisualStageGesturePreviewCard() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF121623),
        border = BorderStroke(1.dp, ZirnevisPalette.AccentCyan.copy(alpha = 0.3f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "کنترل مستقیم زیرنویس روی صفحه ویدیو",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            // Miniature visual phone-stage illustration
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF1D2436), Color(0xFF0A0D16))))
                    .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color(0xD90E111B),
                        border = BorderStroke(1.dp, ZirnevisPalette.AccentCyan)
                    ) {
                        Text(
                            text = "✎ ویرایش متن",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.5.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("امروز", color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleSmall)
                            Text("یه", color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleSmall)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFFFF3B5C))
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text("ترفند", color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleSmall)
                            }
                            Text("خفن", color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }

            // 3 crisp visual gesture tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GestureBadgeTile(
                    icon = Icons.Rounded.TouchApp,
                    tint = ZirnevisPalette.AccentCyan,
                    title = "لمس روی متن",
                    subtitle = "ویرایش جمله",
                    modifier = Modifier.weight(1f)
                )
                GestureBadgeTile(
                    icon = Icons.Rounded.OpenWith,
                    tint = ZirnevisPalette.AccentGold,
                    title = "کشیدن ۱ انگشت",
                    subtitle = "جابه‌جایی",
                    modifier = Modifier.weight(1f)
                )
                GestureBadgeTile(
                    icon = Icons.Rounded.Pinch,
                    tint = ZirnevisPalette.Primary,
                    title = "۲ انگشت",
                    subtitle = "سایز و زاویه",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun GestureBadgeTile(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF0B0E18),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.30f))
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
            Text(title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = ZirnevisPalette.TextSecondary, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun VisualButtonRow(
    icon: ImageVector,
    badgeTint: Color,
    label: String,
    desc: String,
    secondIcon: ImageVector? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(9.dp),
            color = badgeTint.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, badgeTint.copy(alpha = 0.35f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = null, tint = badgeTint, modifier = Modifier.size(16.dp))
                if (secondIcon != null) {
                    Icon(secondIcon, contentDescription = null, tint = badgeTint, modifier = Modifier.size(16.dp))
                }
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = ZirnevisPalette.TextSecondary)
        }
    }
}

@Composable
private fun GuideBullet(text: String, accent: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.Top) {
        Text("•", color = accent, fontWeight = FontWeight.Bold)
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = ZirnevisPalette.TextPrimary)
    }
}

@Composable
private fun GuideExampleBox(accent: Color, title: String, body: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = accent)
            Text(body, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.92f))
        }
    }
}
