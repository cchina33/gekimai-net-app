# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Keep JavaScript interface bridge methods
-keepattributes JavascriptInterface
-keepclassmembers class com.miahina.ongekimai.WebAppInterface {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep Gson models (prevent field renaming/stripping under R8)
-keepattributes Signature
-keep class com.miahina.ongekimai.TallyResult { *; }
-keep class com.miahina.ongekimai.IntimacyResult { *; }
-keep class com.miahina.ongekimai.OverPrintData { *; }
-keep class com.miahina.ongekimai.UpdateManager$UpdateInfo { *; }