<div align="center">

<img src="windows/resources/icon.png" alt="Zirnevis Studio" width="110" />

# زیرنویس خودکار استودیو (Zirnevis Studio)

**ساخت خودکار، ۱۰۰٪ رایگان و ۱۰۰٪ آفلاین زیرنویس متحرک فارسی و انگلیسی برای ویدیو، ریلز، یوتیوب و فایل‌های صوتی**

[![GitHub Release](https://img.shields.io/github/v/release/hamed0057/zirnevis?style=for-the-badge&color=ff5733&label=دانلود%20آخرین%20نسخه)](https://github.com/hamed0057/zirnevis/releases/latest)
[![Platform Windows](https://img.shields.io/badge/Windows-10%20%2F%2011%20(64--bit)-0078D6?style=for-the-badge&logo=windows)](https://github.com/hamed0057/zirnevis/releases/latest)
[![Platform Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/hamed0057/zirnevis/releases/latest)
[![Offline](https://img.shields.io/badge/100%25-Offline%20%26%20Free-22c55e?style=for-the-badge)](https://github.com/hamed0057/zirnevis/releases/latest)

</div>

---

## 📥 دانلود مستقیم (نسخه ۱.۰.۰)

برای دانلود مستقیم و بدون نیاز به نصب هیچ پیش‌نیازی (بدون نیاز به Python، WebView2 یا FFmpeg جداگانه)، وارد صفحه [**Releases**](https://github.com/hamed0057/zirnevis/releases/latest) شوید یا از لینک‌های مستقیم زیر استفاده کنید:

| نسخه | توضیح | لینک دانلود مستقیم |
| :--- | :--- | :--- |
| **💻 نسخه نصبی ویندوز (پیشنهادی)** | فایل نصبی کامل ویندوز ۱۰ و ۱۱ (۶۴ بیتی) با میانبر دسکتاپ و بدون نیاز به دسترسی ادمین | [**دانلود Zirnevis-Studio-Setup-1.0.0-win64.exe**](https://github.com/hamed0057/zirnevis/releases/download/v1.0.0/Zirnevis-Studio-Setup-1.0.0-win64.exe) |
| **📦 نسخه پرتابل ویندوز (بدون نصب)** | کافی است از حالت فشرده خارج کنید و `Zirnevis Studio.exe` را اجرا کنید | [**دانلود Zirnevis-Studio-Portable-1.0.0-win64.zip**](https://github.com/hamed0057/zirnevis/releases/download/v1.0.0/Zirnevis-Studio-Portable-1.0.0-win64.zip) |
| **🧠 مدل فارسی آفلاین (۵۷۴ مگابایت)** | داخل خود برنامه هم با یک کلیک دانلود می‌شود؛ در صورت تمایل مستقیم دانلود و وارد برنامه کنید | [**دانلود ggml-large-v3-turbo-persian-q5_0.bin**](https://github.com/hamed0057/zirnevis/releases/download/v1.0.0/ggml-large-v3-turbo-persian-q5_0.bin) |
| **📱 نسخه اندروید (APK)** | اپلیکیشن اندروید ۱۰۰٪ رایگان و آفلاین (اندروید ۸ به بالا) | [**دانلود zirnevis-khodkar-v1.0-release.apk**](https://github.com/hamed0057/zirnevis/releases/download/v1.0.0/zirnevis-khodkar-v1.0-release.apk) |

> **نکته:** تمام پیش‌نیازها شامل موتور بومی `whisper.cpp OpenBLAS`، `FFmpeg 9.1`، ۱۹ فونت فارسی و فایل‌های زمان‌اجرا (`VC++ / OpenMP`) داخل نسخه ویندوز بسته‌بندی شده‌اند و روی انواع ویندوز ۱۰ و ۱۱ (۶۴ بیتی) بلافاصله اجرا می‌شود.

---

## ✨ چرا نسخه ویندوز «زیرنویس خودکار استودیو» قدرتمندتر است؟

### 🎞️ ۱. خروجی‌های حرفه‌ای و ویدیوی شفاف واقعی (Alpha Channel)
- **ویدیوی شفاف واقعی `MOV (Apple ProRes 4444 — 12-bit Alpha)`**: مستقیم وارد **Adobe Premiere Pro**، **After Effects** و **DaVinci Resolve** کنید بدون نیاز به هیچ افکت پرده‌سبز!
- **ویدیوی شفاف سبک `WebM (VP9 Alpha)`**: عالی برای **CapCut Desktop** و **OBS Studio**.
- **خروجی `MP4` تا کیفیت `4K 60fps`**: با تشخیص خودکار شتاب‌دهنده گرافیکی **NVIDIA NVENC**، **Intel QuickSync** و **AMD AMF** + پشتیبان خودکار و بدون خطای `libx264`.
- **پرده‌سبز (`#00FF00`)**، **پس‌زمینه مشکی (`Overlay`)** و فایل‌های زیرنویس **`SRT`**، **`WebVTT (.vtt)`**، **`ASS` (استایل‌دار با رنگ و کارائوکه)**، **`JSON` کلمه‌به‌کلمه** و **`TXT`**.

### 🚀 ۲. موتور هوش مصنوعی آفلاین چند‌هسته‌ای (OpenBLAS) و چندمدله
- اجرای بومی `whisper.cpp` با شتاب‌دهنده **OpenBLAS SIMD** روی همه هسته‌های پردازنده کامپیوتر (تا ۱۰ برابر سریع‌تر از موبایل!).
- پشتیبانی از چندین مدل آفلاین با دانلودر هوشمند (ادامه‌دار + دو سرور پشتیبان GitHub و Hugging Face + تأیید SHA-256 + وارد کردن مستقیم فایل `.bin` یا `.obb`):
  - **مدل فارسی حرفه‌ای Large-v3-Turbo Q5 (۵۷۴ مگابایت — پیشنهادی)**
  - **مدل استودیویی چندزبانه Large-v3-Turbo Q8 (۸۷۴ مگابایت — ۹۹ زبان)**
  - **مدل سبک Medium Q5 (۵۳۹ مگابایت — برای سیستم‌های ضعیف‌تر)**
- **همگام‌سازی ۱۰ میلی‌ثانیه‌ای کلمات با موج صدا** + تقسیم هوشمند روی مکث‌های طبیعی + پشتیبانی از **فارسی محاوره‌ای/رسمی**، **انگلیسی**، **تشخیص خودکار زبان** و **ترجمه مستقیم به انگلیسی**.
- **واژه‌نامه اختصاصی پیج** برای ثبت نام برندها، آیدی و اصلاح خودکار دائمی کلمات + حذف تکیه‌کلام‌ها (`امم`، `اِاِ`) و فیلتر اختیاری نویز (`afftdn`).

### 📚 ۳. صف پردازش دسته‌ای (Batch Queue — اختصاصی ویندوز)
- ۵، ۱۰ یا ۳۰ ویدیو یا ویس را هم‌زمان داخل پنجره بکشید و رها کنید؛ برنامه همه را پشت سر هم آفلاین زیرنویس کرده و فایل‌های `SRT / VTT / TXT` را خودکار ذخیره می‌کند و هر پروژه را با یک کلیک در ویرایشگر باز می‌کند.

### 🎨 ۴. ویرایشگر استودیویی راست‌به‌چپ فارسی (۱۸ طرح + ۱۹ فونت + ۸ کادر)
- **۱۸ سبک زیرنویس وایرال** (اینستاگرامی، وایرال رنگی، کارائوکه، هایلایت، پاپ‌آپ، سه‌بعدی بولد، شیشه‌ای مدرن، گرادیان آتشین، زیرخط متحرک، باکس تیک‌تاکی، نئونی، گلیچ RGB، تایپی، تک‌کلمه‌ای، کلاسیک، سینمایی، پادکست و مینیمال) + **۶ پکیج یک‌لمسی** + ذخیره طرح اختصاصی.
- **۱۹ فونت فارسی استاندارد** + امکان وارد کردن فونت دلخواه (`.ttf` / `.otf`) + ایموجی هوشمند خودکار + خط دوم دوزبانه + واترمارک پیج.
- **ویرایش مستقیم روی ویدیو**: کلیک روی متن برای ویرایش کلمات و رنگ/تأکید هر کلمه، کشیدن با موس برای جابه‌جایی (با قفل مغناطیسی مرکز) و اسکرول موس برای تغییر اندازه فونت.
- **۸ کادر استاندارد** (`اصلی`، `۹:۱۶`، `۴:۵`، `۳:۴`، `۱:۱`، `۴:۳`، `۱۶:۹`، `۲۱:۹`) + پس‌زمینه محو (Blur) با شدت دلخواه، زوم ویدیو، حالت آینه‌ای سلفی و برش ابتدا و انتها (Trim).
- **تایم‌لاین حرفه‌ای با زوم تا ۸ برابر**، موج صدای واقعی و میانبرهای کیبورد (`Space`، `J/K/L`، `←/→`، `Ctrl+Z`، `Ctrl+Y`، `Ctrl+S`، `Ctrl+E`).

---

## 🛠️ اجرای سورس کد برای توسعه‌دهندگان

### نسخه ویندوز (`windows/`)
```powershell
cd windows
npm install
npm test        # اجرای کامل تست‌های واحد، FFmpeg Alpha/MP4، Whisper و Electron
npm start       # اجرای نسخه توسعه
npm run dist:win # ساخت Setup.exe و Portable.zip
```

### نسخه اندروید (ریشه مخزن)
```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease :app:bundleRelease
```

---

## 🔒 حریم خصوصی
تمام پردازش‌های هوش مصنوعی و رندر ویدیو **۱۰۰٪ آفلاین روی سیستم کاربر** انجام می‌شود. هیچ ویدیو، صدا یا متنی به هیچ سروری ارسال نمی‌گردد.
