# The module is deliberately not minified (see build.gradle). Keep everything if a
# downstream build enables R8, otherwise the Xposed entry classes would be renamed.
-keep class io.github.fuoins.reactionsorter.HookEntry { *; }
-keep class io.github.fuoins.reactionsorter.ModernHookEntry { *; }
-keep class io.github.fuoins.reactionsorter.** { *; }
-keepattributes *Annotation*
-dontwarn de.robv.android.xposed.**

# libxposed API 102 (vendored as classes.jar from the official AARs; annotations are
# compile-time only and may be absent from the classpath).
-dontwarn io.github.libxposed.annotation.**
-dontwarn androidx.annotation.**
-adaptresourcefilecontents META-INF/xposed/java_init.list
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}
