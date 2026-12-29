# Keep JNI native methods, callbacks, and @Serializable models for TinyASR (and legacy Whisper classes)
-keep,includedescriptorclasses class ir.zirnevis.app.engine.tinyasr.** { *; }
-keep class ir.zirnevis.app.engine.whisper.WhisperNative { *; }
-keep class ir.zirnevis.app.engine.whisper.NativeToken { *; }
-keep class ir.zirnevis.app.engine.whisper.NativeSegment { *; }
-keep class ir.zirnevis.app.engine.whisper.NativeWhisperCallback { *; }

# Keep Kotlinx Serialization models & serializers across all packages
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ir.zirnevis.app.domain.model.** { *; }
-keep,includedescriptorclasses class ir.zirnevis.app.data.repository.CustomVocabularyData** { *; }

# Keep Room entities & DAOs
-keep class ir.zirnevis.app.data.db.** { *; }

# Keep Media3 PlayerView inflated via XML (view_texture_player.xml)
-keep class androidx.media3.ui.PlayerView { *; }
-keep class androidx.media3.effect.** { *; }
