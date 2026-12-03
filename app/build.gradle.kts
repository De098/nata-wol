plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.de098.encendido"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.de098.encendido"
        minSdk = 29
        targetSdk = 36
        versionCode = 3
        versionName = "0.3"
    }

    // F-Droid firma con su propia clave: aquí no hay firma ni nada personal
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }

    // sin bloques de metadatos de dependencias en el APK (compilación reproducible)
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // JSch es un .jar multiversión: lo de META-INF/versions es para Java 9+ de escritorio y en Android sobra
    packaging {
        resources.excludes += setOf("META-INF/versions/**", "META-INF/*.md", "OSGI-INF/**")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // única dependencia: JSch (BSD), cliente SSH en Java puro, para la orden de apagado
    implementation("com.github.mwiede:jsch:2.28.8")
}
