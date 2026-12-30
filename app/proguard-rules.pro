# Keep app classes and data models
-keep class com.khmer.dub.** { *; }

# Keep org.json classes used for API and update parsing
-keep class org.json.** { *; }

# Keep FileProvider for APK update installation
-keep class androidx.core.content.FileProvider { *; }

# Keep line numbers for crash diagnostics
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
