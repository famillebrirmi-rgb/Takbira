// Dans un script Gradle, « java » désigne l'extension Java du projet : on importe donc la classe
// au lieu d'écrire java.security.SecureRandom (erreur « Unresolved reference: security »).
import java.security.SecureRandom

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.zak.iqra"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.zak.takbira"
        minSdk = 24
        targetSdk = 35
        // Le numéro augmente à chaque compilation GitHub (obligatoire pour le Play Store)
        versionCode = 28000 + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0)
        versionName = "V2 26.02.00"

        // --- V2 15 : scellé, bêtas qui expirent, marquage par testeur ---
        // Le sel du scellé est coupé en deux moitiés (S1 xor S2) pour ne pas apparaître tel quel dans l'APK.
        val salt = (System.getenv("IQRA_SALT") ?: "").filter { it.isLetterOrDigit() }.padEnd(64, '0').take(64)
        val mask = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val s1 = salt.chunked(2).mapIndexed { i, h -> "%02x".format(h.toInt(16) xor (mask[i].toInt() and 0xFF)) }.joinToString("")
        val s2 = mask.joinToString("") { "%02x".format(it) }
        buildConfigField("String", "S1", "\"$s1\"")
        buildConfigField("String", "S2", "\"$s2\"")
        val days = System.getenv("IQRA_BETA_DAYS")?.toLongOrNull() ?: 0L
        buildConfigField("long", "EXPIRES", if (days > 0) "${System.currentTimeMillis() + days * 86_400_000L}L" else "0L")
        val tester = (System.getenv("IQRA_TESTER") ?: "").replace(Regex("[^\\w .@-]"), "").take(40)
        buildConfigField("String", "TESTER", "\"$tester\"")
    }

    // Clé de publication fournie par GitHub (secrets) ; sinon clé de débogage pour les tests
    val ks = System.getenv("IQRA_KEYSTORE")
    signingConfigs {
        if (ks != null && file(ks).exists()) {
            create("upload") {
                storeFile = file(ks)
                storePassword = System.getenv("IQRA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("IQRA_KEY_ALIAS")
                keyPassword = System.getenv("IQRA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            isJniDebuggable = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    // Rien d'inutile dans l'APK : ni métadonnées Kotlin, ni infos de dépendances lisibles
    packaging { resources { excludes += setOf("META-INF/*.kotlin_module", "META-INF/*.version", "kotlin/**", "DebugProbesKt.bin") } }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    lint { abortOnError = false; checkReleaseBuilds = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.media:media:1.7.0")
}
