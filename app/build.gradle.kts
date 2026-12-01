import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.aura"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.aura"
        minSdk = 26
        targetSdk = 35
        // Cada compilación de la CI sube el número (el actualizador de Aura instala encima sin problemas).
        val run = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toIntOrNull() ?: 0
        versionCode = 100 + run
        versionName = "1.0.$run"
        // Identificador de la compilación (commit): el actualizador lo compara con el publicado en «aura-latest».
        val build = providers.environmentVariable("GITHUB_SHA").orNull?.take(12) ?: "dev"
        buildConfigField("String", "AURA_BUILD", "\"$build\"")
        val updateTag = when (providers.environmentVariable("GITHUB_REF_NAME").orNull) {
            "main" -> "aura-latest"
            "aura-signature-studio" -> "aura-signature-studio-test"
            else -> ""
        }
        buildConfigField("String", "AURA_UPDATE_TAG", "\"$updateTag\"")
        buildConfigField("boolean", "AURA_UPDATES", updateTag.isNotEmpty().toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Aura está en español: no se empaquetan las traducciones a otros idiomas que traen las librerías.
        @Suppress("DEPRECATION")
        resourceConfigurations += listOf("es")
    }

    // Clave fija de Aura, provista por CI desde secretos de GitHub (nunca se guarda en el repositorio).
    // Sin ella, el release se firma con la clave de depuración local (útil solo para probar).
    fun signingValue(name: String) = providers.gradleProperty("aura.$name")
        .orElse(providers.environmentVariable("AURA_" + name.replace(Regex("([A-Z])"), "_$1").uppercase()))
    val releaseStore = signingValue("storeFile").orNull?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseStore != null) {
            create("release") {
                storeFile = releaseStore
                storePassword = signingValue("storePassword").get()
                keyAlias = signingValue("keyAlias").getOrElse("aura")
                keyPassword = signingValue("keyPassword").orElse(signingValue("storePassword")).get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // Aura Studio: segmentación local del sujeto (gratuita, en el dispositivo, vía Play Services).
    implementation(libs.mlkit.subject.segmentation)
    implementation(libs.mlkit.image.labeling)
    implementation(libs.mlkit.face.detection)
    // Compartir diseños: escáner de QR de Play Services (sin permiso de cámara) y generador de QR.
    implementation(libs.code.scanner)
    implementation(libs.zxing.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
