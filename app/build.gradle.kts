import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
    alias(libs.plugins.kover)
}

// Adresse du site public (accueil, confidentialité, conditions). Non versionnée :
// à définir dans local.properties ou ~/.gradle/gradle.properties (TRACK_WEBSITE_URL=https://…/).
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val placeholderWebsiteUrl = "https://example.invalid/"
val placeholderWebClientId = "VOTRE_CLIENT_ID.apps.googleusercontent.com"
val trackWebsiteUrl = (providers.gradleProperty("TRACK_WEBSITE_URL").orNull
    ?: localProperties.getProperty("TRACK_WEBSITE_URL")
    ?: placeholderWebsiteUrl).trimEnd('/') + "/"
// Client OAuth « Web » de Firebase Auth (Google Sign-In), même source que TRACK_WEBSITE_URL.
val googleWebClientId = providers.gradleProperty("GOOGLE_WEB_CLIENT_ID").orNull
    ?: localProperties.getProperty("GOOGLE_WEB_CLIENT_ID")
    ?: placeholderWebClientId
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
    // major*10000 + minor*100 + patch : minor et patch doivent rester sous 100,
    // sinon deux versions différentes produiraient le même versionCode.
    require(minor in 0..99 && patch in 0..99 && major >= 0) {
        "Version « $raw » : minor et patch doivent être compris entre 0 et 99 (app_version.json)."
    }
    return (major * 10_000) + (minor * 100) + patch
}

// Signature release avec la clé de Track (track-release.jks, alias « track »), gardée hors du dépôt.
// Ordre : variables TRACK_KEYSTORE_FILE / TRACK_KEYSTORE_PASSWORD / TRACK_KEY_ALIAS / TRACK_KEY_PASSWORD
// (CI, tools/TrackPublisher.ps1), puis keystore.properties à la racine (ignoré par git), sinon
// %USERPROFILE%\.track\release.properties (ou le chemin de TRACK_RELEASE_PROPERTIES).
//
// Dernière mise à jour de l'ancienne app com.example.gymtracker (installée par la 1.2) : -Ptrack.gymtrackerLegacy=true
// garde cet identifiant et signe avec l'ancienne clé (TrackApkKey.jks, alias key0), lue uniquement dans
// %USERPROFILE%\.track\gymtracker-release.properties (ou TRACK_GYMTRACKER_RELEASE_PROPERTIES). Ce mode ignore
// la clé de Track et ses variables ; l'outil admin de l'app et tools/TrackPublisher.ps1 refusent cette clé.
val gymtrackerLegacy = providers.gradleProperty("track.gymtrackerLegacy").map { it.toBoolean() }.getOrElse(false)
val keystoreProperties = Properties().apply {
    val home = System.getProperty("user.home")
    val file = if (gymtrackerLegacy) {
        File(System.getenv("TRACK_GYMTRACKER_RELEASE_PROPERTIES") ?: File(home, ".track/gymtracker-release.properties").path)
    } else {
        rootProject.file("keystore.properties").takeIf { it.isFile }
            ?: File(System.getenv("TRACK_RELEASE_PROPERTIES") ?: File(home, ".track/release.properties").path)
    }
    if (file.isFile) file.inputStream().use { load(it) }
}
fun signingValue(property: String, env: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() && !gymtrackerLegacy } ?: keystoreProperties.getProperty(property)?.takeIf { it.isNotBlank() }
val releaseStoreFile = signingValue("storeFile", "TRACK_KEYSTORE_FILE")

android {
    namespace = "com.example.gymtracker"
    compileSdk {
        // Compose 1.13 exige l'API 37.1 pour compiler (targetSdk inchangé).
        version = release(37) { minorApiLevel = 1 }
    }

    // La langue se choisit dans l'app (Paramètres > Langue) : un bundle doit garder toutes
    // les langues, sinon un appareil en français ne recevrait pas les ressources anglaises.
    bundle {
        language {
            enableSplit = false
        }
    }

    defaultConfig {
        applicationId = if (gymtrackerLegacy) "com.example.gymtracker" else "app.track.android"
        minSdk = 26
        // API 36 migration reviewed: system/IME insets adapted and Android 16 tests passed.
        //noinspection EditedTargetSdkVersion
        targetSdk = 36
        versionCode = versionCodeFromLabel(appVersionLabel)
        versionName = normalizeGradleVersionName(appVersionLabel)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "TRACK_WEBSITE_URL", "\"$trackWebsiteUrl\"")
        resValue("string", "google_web_client_id", googleWebClientId)
        buildConfigField("String", "UPDATE_GITHUB_REPO", "\"$updateGithubRepo\"")
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = signingValue("storePassword", "TRACK_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "TRACK_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "TRACK_KEY_PASSWORD")
                // v3 permettra une rotation de clé sans casser les mises à jour (comme LETEC+).
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            // Mapping R8 envoyé à Crashlytics seulement pour une vraie release (pas en CI
            // ni pour une release de contrôle avec -Ptrack.allowUnconfiguredRelease=true).
            configure<com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension> {
                mappingFileUploadEnabled = !providers.gradleProperty("track.allowUnconfiguredRelease").map { it.toBoolean() }.getOrElse(false)
            }
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("release")?.let { signingConfig = it }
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
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    testOptions {
        // android.util.Log et autres appels du SDK renvoient une valeur par défaut dans les tests JVM.
        unitTests.isReturnDefaultValues = true
    }
    sourceSets {
        // Schémas Room exportés, utilisés par MigrationTestHelper dans les tests instrumentés.
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
        // Liste de modération de la fonction Amis, partagée avec les Cloud Functions.
        getByName("main").assets.srcDir("$rootDir/functions/moderation")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Une release ne doit jamais partir avec les valeurs d'exemple (liens légaux cassés,
// connexion Google impossible) ni sans signature. -Ptrack.allowUnconfiguredRelease=true
// permet de compiler une release de contrôle (CI) sans configuration réelle.
val verifyReleaseConfiguration by tasks.registering {
    val allowUnconfigured = providers.gradleProperty("track.allowUnconfiguredRelease").map { it.toBoolean() }.orElse(false)
    val websiteUrl = trackWebsiteUrl
    val webClientId = googleWebClientId
    val signed = releaseStoreFile != null
    val hasPassword = signingValue("storePassword", "TRACK_KEYSTORE_PASSWORD") != null
    val signingSource = if (gymtrackerLegacy) "gymtracker-release.properties (ancienne clé)" else "keystore.properties, release.properties ou TRACK_KEYSTORE_FILE"
    doLast {
        if (allowUnconfigured.get()) return@doLast
        val problems = buildList {
            if (websiteUrl == placeholderWebsiteUrl) add("TRACK_WEBSITE_URL n'est pas défini")
            if (webClientId == placeholderWebClientId) add("GOOGLE_WEB_CLIENT_ID n'est pas défini")
            if (!signed) add("aucune clé de signature ($signingSource)")
            else if (!hasPassword) add("mot de passe de la clé absent (storePassword dans $signingSource)")
        }
        check(problems.isEmpty()) {
            "Release non configurée : ${problems.joinToString("; ")}. Voir README.md (Configuration)."
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(verifyReleaseConfiguration) }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)

    // Firebase (Auth + Firestore + Crashlytics). Analytics n'est pas inclus. Crashlytics est
    // désactivé par défaut et ne collecte rien sans l'accord de l'utilisateur (CrashReporting.kt).
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.auth)
    // Fonction Amis : toutes les écritures passent par des Cloud Functions (functions/social.js).
    implementation(libs.firebase.functions)
    // Connexion Google : Credential Manager (GoogleSignIn est déprécié). play-services-auth
    // reste pour l'autorisation Google Drive (Identity.getAuthorizationClient).
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.firebase.crashlytics)
    implementation(libs.play.services.auth)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.health.connect)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // Vrai org.json pour les tests JVM (le android.jar ne fournit que des bouchons).
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    // Vérifications d'accessibilité (Accessibility Test Framework) dans les tests UI.
    androidTestImplementation(libs.androidx.ui.test.junit4.accessibility)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

// Couverture des tests JVM : ./gradlew koverHtmlReportDebug (rapport dans app/build/reports/kover).
kover {
    reports {
        filters {
            excludes {
                // Écrans Compose et code généré : couverts par les tests instrumentés, pas par la JVM.
                annotatedBy("androidx.compose.runtime.Composable")
                classes("*.BuildConfig", "*_Impl", "*_Impl\$*", "*ComposableSingletons*")
            }
        }
    }
}

// ktlint (#24) : `./gradlew ktlintCheck` vérifie le style Kotlin, `./gradlew ktlintFormat`
// corrige ce qui peut l'être. Règles dans .editorconfig.
val ktlint: Configuration by configurations.creating
dependencies {
    ktlint(libs.ktlint.cli) {
        attributes { attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL)) }
    }
}
val ktlintSources = listOf("src/**/*.kt", "*.kts", "../*.kts")
tasks.register<JavaExec>("ktlintCheck") {
    group = "verification"
    description = "Vérifie le style Kotlin (ktlint)."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
    args(listOf("--relative") + ktlintSources)
}
tasks.register<JavaExec>("ktlintFormat") {
    group = "formatting"
    description = "Corrige le style Kotlin (ktlint -F)."
    classpath = ktlint
    mainClass.set("com.pinterest.ktlint.Main")
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED")
    args(listOf("-F", "--relative") + ktlintSources)
}
