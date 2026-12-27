# TodFiles R8 / ProGuard rules
-keepattributes SourceFile,LineNumberTable
-keep class com.example.service.TodFilesAudioService { *; }
-keep class com.example.service.TodFilesDocumentsProvider { *; }
-keep class com.example.ExternalPickerActivity { *; }
-dontwarn java.lang.management.**
-dontwarn javax.naming.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.**
