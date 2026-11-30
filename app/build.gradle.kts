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

// Launcher icons binary hain — repo mein base64 bundle (icon-src/res-icons-*.b64
// chunks) rakha hai; har build se pehle yahin se res/ mein install ho jate hain.
val installLauncherIcons by tasks.registering {
    doLast {
        val chunks = rootProject.fileTree(
            mapOf("dir" to "icon-src", "include" to listOf("res-icons-*.b64"))
        ).files.sortedBy { it.name }
        if (chunks.isNotEmpty()) {
            val zipBytes = java.util.Base64.getMimeDecoder()
                .decode(chunks.joinToString("") { it.readText() })
            val resDir = file("src/main/res")
            java.util.zip.ZipInputStream(zipBytes.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val out = File(resDir, entry.name)
                        out.parentFile?.mkdirs()
                        out.writeBytes(zis.readBytes())
                    }
                    entry = zis.nextEntry
                }
            }
        }
    }
}
tasks.named("preBuild") { dependsOn(installLauncherIcons) }
