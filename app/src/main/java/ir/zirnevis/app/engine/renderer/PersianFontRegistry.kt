package ir.zirnevis.app.engine.renderer

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import ir.zirnevis.app.domain.model.PersianFontFamily
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

data class CustomFontItem(
    val displayName: String,
    val filePath: String
)

/**
 * Loads and caches all 8 bundled open-source Persian TTF fonts plus any user-imported
 * custom `.ttf` / `.otf` fonts (such as IRANSans, Yekan Bakh, Peyda, Morabba, etc.).
 */
class PersianFontRegistry(private val context: Context) {

    private val builtInCache = ConcurrentHashMap<PersianFontFamily, Typeface>()
    private val customCache = ConcurrentHashMap<String, Typeface>()

    private val customFontsDir: File
        get() = File(context.filesDir, "custom_fonts").apply { mkdirs() }

    private val _customFonts = MutableStateFlow<List<CustomFontItem>>(emptyList())
    val customFonts: StateFlow<List<CustomFontItem>> = _customFonts.asStateFlow()

    init {
        refreshCustomFonts()
    }

    fun getTypeface(family: PersianFontFamily, customFontPath: String? = null): Typeface {
        if (!customFontPath.isNullOrBlank()) {
            val file = File(customFontPath)
            if (file.exists() && file.isFile) {
                return customCache.getOrPut(customFontPath) {
                    try {
                        Typeface.createFromFile(file)
                    } catch (_: Exception) {
                        getBuiltInTypeface(family)
                    }
                }
            }
        }
        return getBuiltInTypeface(family)
    }

    private fun getBuiltInTypeface(family: PersianFontFamily): Typeface {
        return builtInCache.getOrPut(family) {
            try {
                val assetPath = "fonts/${family.assetFileName}"
                val varWeight = family.variableWeight
                if (varWeight != null) {
                    Typeface.Builder(context.assets, assetPath)
                        .setFontVariationSettings("'wght' $varWeight")
                        .build()
                } else {
                    Typeface.createFromAsset(context.assets, assetPath)
                }
            } catch (_: Exception) {
                try {
                    Typeface.createFromAsset(context.assets, "fonts/${family.assetFileName}")
                } catch (_: Exception) {
                    Typeface.DEFAULT_BOLD
                }
            }
        }
    }

    fun refreshCustomFonts(): List<CustomFontItem> {
        val items = customFontsDir.listFiles { f ->
            f.isFile && (f.name.endsWith(".ttf", ignoreCase = true) || f.name.endsWith(".otf", ignoreCase = true))
        }?.sortedBy { it.name.lowercase() }?.map { f ->
            CustomFontItem(
                displayName = f.nameWithoutExtension.replace('_', ' '),
                filePath = f.absolutePath
            )
        }.orEmpty()
        _customFonts.value = items
        return items
    }

    fun importCustomFont(uri: Uri): Result<CustomFontItem> {
        return try {
            val origName = queryFileName(uri) ?: "CustomFont_${System.currentTimeMillis()}.ttf"
            val ext = when {
                origName.endsWith(".otf", ignoreCase = true) -> ".otf"
                origName.endsWith(".ttf", ignoreCase = true) -> ".ttf"
                else -> ".ttf"
            }
            val base = origName.substringBeforeLast('.')
                .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
                .trim()
                .ifBlank { "Font_${System.currentTimeMillis()}" }
            val dest = File(customFontsDir, "$base$ext")

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output, 64 * 1024) }
            } ?: return Result.failure(IllegalStateException("امکان خواندن فایل فونت وجود ندارد."))

            // Validate that Android Typeface actually parses it cleanly!
            val tf = Typeface.createFromFile(dest)
            if (tf == null || tf == Typeface.DEFAULT) {
                dest.delete()
                return Result.failure(IllegalStateException("فایل انتخاب‌شده یک فونت معتبر (.ttf یا .otf) نیست."))
            }
            customCache[dest.absolutePath] = tf
            refreshCustomFonts()
            Result.success(CustomFontItem(displayName = base.replace('_', ' '), filePath = dest.absolutePath))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("فونت معتبر نیست: ${e.localizedMessage ?: ""}"))
        }
    }

    fun deleteCustomFont(filePath: String) {
        customCache.remove(filePath)
        try {
            File(filePath).delete()
        } catch (_: Exception) {
        }
        refreshCustomFonts()
    }

    private fun queryFileName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        } catch (_: Exception) {
            null
        }
    }
}
