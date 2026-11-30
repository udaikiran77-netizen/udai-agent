plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.udai.agent"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.udai.agent"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "2.0.0"
    }

    signingConfigs {
        create("stable") {
            val ksPath = System.getenv("UDAI_KEYSTORE_FILE")
            if (ksPath != null) {
                storeFile = file(ksPath)
                storePassword = System.getenv("UDAI_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("UDAI_KEY_ALIAS") ?: "udai"
                keyPassword = System.getenv("UDAI_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("stable")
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
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

// Launcher icons binary hain — repo mein base64 chunks (icon-src/res-icons-*.b64)
// rakhe hain; configuration ke samay hi yahan se res/ mein install ho jate hain.
try {
    val iconChunks = rootProject.file("icon-src").listFiles { f ->
        f.name.matches(Regex("res-icons-\\d+\\.b64"))
    }?.sortedBy { it.name } ?: emptyList()
    if (iconChunks.isNotEmpty()) {
        val iconZipBytes = java.util.Base64.getMimeDecoder()
            .decode(iconChunks.joinToString("") { it.readText() })
        var iconCount = 0
        java.util.zip.ZipInputStream(iconZipBytes.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val out = File(file("src/main/res"), entry.name)
                    out.parentFile?.mkdirs()
                    out.writeBytes(zis.readBytes())
                    iconCount++
                }
                entry = zis.nextEntry
            }
        }
        println("PHONE-AGENT-ICONS: $iconCount files installed")
    } else {
        println("PHONE-AGENT-ICONS: chunks nahi mile, purane icons rahenge")
    }
} catch (e: Exception) {
    println("PHONE-AGENT-ICONS: install fail (${e.message}), purane icons rahenge")
}
