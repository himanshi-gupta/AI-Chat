plugins {
    alias(libs.plugins.ksp)
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.gms.google.services)
}

android {
    namespace = "com.example.vocabvault"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.vocabvault"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            // Private testing only. These two values are recoverable from a debug APK.
            val env = rootProject.file("voice-server/.env.local")
            fun setting(name: String): String = if (!env.isFile) "" else env.useLines { lines ->
                lines.lastOrNull { it.substringBefore('=').trim() == name }
                    ?.substringAfter('=')?.trim()?.removeSurrounding("'")?.removeSurrounding("\"").orEmpty()
            }
            val url = setting("PUBLIC_BASE_URL").takeIf {
                it.matches(Regex("https://[A-Za-z0-9.-]+(:[0-9]+)?(/[-A-Za-z0-9._/]*)?"))
            }.orEmpty()
            val key = setting("PHONE_KEY").takeIf { it.matches(Regex("[-A-Za-z0-9_]{24,}")) }.orEmpty()
            buildConfigField("String", "VOICE_URL", "\"$url\"")
            buildConfigField("String", "VOICE_KEY", "\"$key\"")
        }
        release {
            buildConfigField("String", "VOICE_URL", "\"\"")
            buildConfigField("String", "VOICE_KEY", "\"\"")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("io.agora.rtc:full-sdk:4.6.4")
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    testImplementation(libs.json)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.firebase.ai)
    implementation(libs.google.firebase.appcheck.debug)
    implementation(libs.google.firebase.appcheck.playintegrity)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(platform(libs.firebase.ai))
    implementation(libs.google.firebase.ai)
    implementation(libs.firebase.appcheck.debug)
    implementation(libs.genai.prompt)
    implementation(libs.litertlm.android)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.datastore.preferences)
}