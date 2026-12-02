import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(envName: String, propName: String, fallback: String): String =
    System.getenv(envName)?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(propName)?.takeIf { it.isNotBlank() }
        ?: fallback

// Keystore fixa: prioriza segredo de ambiente/local.properties e cai para o arquivo base64 versionado
// para manter compatibilidade com o CI atual sem quebrar atualizações por cima do APK anterior.
val keystoreFile = layout.buildDirectory.file("keystore/geomaps.keystore").get().asFile
val keystoreB64Env = System.getenv("GEOMAPS_KEYSTORE_B64")?.takeIf { it.isNotBlank() }
    ?: localProps.getProperty("geomaps.keystore.b64")?.takeIf { it.isNotBlank() }
val keystoreB64File = file("geomaps.keystore.b64")
if (!keystoreFile.exists()) {
    val rawB64 = keystoreB64Env ?: keystoreB64File.takeIf { it.exists() }?.readText()
    if (!rawB64.isNullOrBlank()) {
        keystoreFile.parentFile.mkdirs()
        keystoreFile.writeBytes(Base64.getMimeDecoder().decode(rawB64))
    }
}

// Recursos binários (ícone) guardados como texto base64 em app/binres → gerados em build/generated/binres
val binresDir = file("binres")
val binresOut = layout.buildDirectory.dir("generated/binres").get().asFile
binresDir.walkTopDown().filter { it.isFile && it.name.endsWith(".b64") }.forEach { src ->
    val out = File(binresOut, src.relativeTo(binresDir).path.removeSuffix(".b64"))
    if (!out.exists() || out.lastModified() < src.lastModified()) {
        out.parentFile.mkdirs()
        out.writeBytes(Base64.getMimeDecoder().decode(src.readText()))
    }
}

val defaultGoogleKey = secret("GEOMAPS_GOOGLE_KEY", "geomaps.google.key", "AIzaSyDnHzUpFxFUo-JFzdEUy3S1VPruYY15ZpY")
val ksStorePass = secret("GEOMAPS_STORE_PASS", "geomaps.store.password", "geomaps123")
val ksAlias = secret("GEOMAPS_KEY_ALIAS", "geomaps.key.alias", "geomaps")
val ksKeyPass = secret("GEOMAPS_KEY_PASS", "geomaps.key.password", "geomaps123")

android {
    sourceSets["main"].res.srcDir(File(binresOut, "res"))
    namespace = "br.geomaps"
    compileSdk = 36

    defaultConfig {
        applicationId = "br.geomaps.app"
        minSdk = 26
        targetSdk = 36
        // Versão exibida ao usuário (Google Play). O número da compilação do GitHub Actions vira o
        // versionCode, que o Play exige sempre crescente.
        val appVersion = "1.1.1"
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        versionCode = run ?: 2
        versionName = if (run != null) appVersion else "$appVersion-local"
        buildConfigField("String", "DEFAULT_GOOGLE_KEY", "\"${defaultGoogleKey.replace("\"", "\\\"")}\"")
    }

    signingConfigs {
        create("geomaps") {
            storeFile = keystoreFile
            storePassword = ksStorePass
            keyAlias = ksAlias
            keyPassword = ksKeyPass
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("geomaps")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("geomaps")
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
    packaging {
        resources {
            excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/DEPENDENCIES")
        }
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation("org.maplibre.gl:android-sdk:11.8.8")
    // Login Google (autorização do Drive) e atualizações pelo Google Play
    implementation("com.google.android.gms:play-services-auth:21.2.0")
    implementation("com.google.android.play:app-update:2.1.0")
    implementation("org.locationtech.jts:jts-core:1.20.0")

    testImplementation("junit:junit:4.13.2")
}
