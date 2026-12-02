import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    // NOUVEAU : Obligatoire pour Kotlin 2.0+
    id("org.jetbrains.kotlin.plugin.compose")
    // KSP pour la base de données Room
    id("com.google.devtools.ksp")
    id("com.google.gms.google-services")
}

// Adresse du site public (accueil, confidentialité, conditions). Non versionnée :
// à définir dans local.properties ou ~/.gradle/gradle.properties (TRACK_WEBSITE_URL=https://…/).
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val trackWebsiteUrl = (providers.gradleProperty("TRACK_WEBSITE_URL").orNull
    ?: localProperties.getProperty("TRACK_WEBSITE_URL")
    ?: "https://example.invalid/").trimEnd('/') + "/"
// Client OAuth « Web » de Firebase Auth (Google Sign-In), même source que TRACK_WEBSITE_URL.
val googleWebClientId = providers.gradleProperty("GOOGLE_WEB_CLIENT_ID").orNull
    ?: localProperties.getProperty("GOOGLE_WEB_CLIENT_ID")
    ?: "VOTRE_CLIENT_ID.apps.googleusercontent.com"
// Dépôt GitHub (owner/repo) dont les releases publiées servent de mises à jour automatiques.
// Il doit être public : l'app lit ses releases sans jeton.
val updateGithubRepo = providers.gradleProperty("UPDATE_GITHUB_REPO").orNull
    ?: localProperties.getProperty("UPDATE_GITHUB_REPO")
    ?: "vidgame/Track"

val appVersionFile = file("src/main/assets/app_version.json")
val appVersionLabel = appVersionFile
    .takeIf { it.exists() }
    ?.readText()
    ?.let { content ->
        Regex("\"version\"\\s*:\\s*\"([^\"]+)\"")
            .find(content)
            ?.groupValues
            ?.getOrNull(1)
    }
    ?.trim()
    ?.ifBlank { null }
    ?: "v0"

fun normalizeGradleVersionName(raw: String): String {
    val normalized = raw.trim().removePrefix("v").removePrefix("V").trim()
    return normalized.ifBlank { "0" }
}

fun versionCodeFromLabel(raw: String): Int {
    val parts = normalizeGradleVersionName(raw)
        .split('.')
        .map { it.toIntOrNull() ?: 0 }
    val major = parts.getOrElse(0) { 0 }
    val minor = parts.getOrElse(1) { 0 }
    val patch = parts.getOrElse(2) { 0 }
    return (major * 10_000) + (minor * 100) + patch
}

android {
    namespace = "com.example.gymtracker"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.gymtracker"
        minSdk = 26
        // API 36 migration reviewed: system/IME insets adapted and Android 16 tests passed.
        //noinspection EditedTargetSdkVersion
        targetSdk = 36
        versionCode = versionCodeFromLabel(appVersionLabel)
        versionName = normalizeGradleVersionName(appVersionLabel)
        multiDexEnabled = true
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
        buildConfigField("String", "TRACK_WEBSITE_URL", "\"$trackWebsiteUrl\"")
        resValue("string", "google_web_client_id", googleWebClientId)
        buildConfigField("String", "UPDATE_GITHUB_REPO", "\"$updateGithubRepo\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // NOTE : On ne met plus 'kotlinCompilerExtensionVersion' ici avec Kotlin 2.0
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // --- Dépendances Android & Compose (Versions explicites pour éviter les bugs) ---
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-auth")
    implementation("androidx.compose.material3:material3")
    implementation("com.google.android.gms:play-services-auth:21.0.0")
    implementation("androidx.health.connect:connect-client:1.1.0")
    // Import the Firebase BoM
    implementation(platform("com.google.firebase:firebase-bom:34.10.0"))


    // TODO: Add the dependencies for Firebase products you want to use
    // When using the BoM, don't specify versions in Firebase dependencies
    implementation("com.google.firebase:firebase-analytics")


    // Add the dependencies for any other desired Firebase products
    // https://firebase.google.com/docs/android/setup#available-libraries

    // --- AJOUTS SPECIFIQUES GYM TRACKER ---

    // 1. ViewModel pour l'architecture
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")

    // 2. Icônes étendues (pour les icônes de sport, graphiques, etc.)
    implementation("androidx.compose.material:material-icons-extended")


    // 3. Room Database (Stockage local)
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion") // Utilisation de KSP


    // --- Tests ---
    testImplementation("junit:junit:4.13.2")
    // Vrai org.json pour les tests JVM (le android.jar ne fournit que des bouchons).
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.09.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
