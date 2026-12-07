# Le pont JavaScript ⇄ Android garde ses méthodes (appelées par nom depuis la page).
# Le nom des classes, lui, est brouillé.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface

# V2 15 : tout regrouper dans un seul paquet anonyme, supprimer les journaux et les noms de fichiers source
-repackageclasses ''
-allowaccessmodification
-renamesourcefileattribute ''
-assumenosideeffects class android.util.Log {
    public static *** v(...);
    public static *** d(...);
    public static *** i(...);
}
