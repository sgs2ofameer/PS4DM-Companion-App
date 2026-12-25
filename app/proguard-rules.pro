# Methods called from page JavaScript must keep their names
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface

# Keep line numbers so crash reports point to the right place
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
