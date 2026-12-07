plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization") version "1.9.20"
}

android {
    namespace = "com.example.asrbenchmark"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.asrbenchmark"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        
        ndk {
            abiFilters.add("arm64-v8a")
        }
        
        // Vector drawables for UI
        vectorDrawables.useSupportLibrary = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            ndk {
                debugSymbolLevel = "FULL"
            }
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isDebuggable = true
            isMinifyEnabled = false
            ndk {
                debugSymbolLevel = "FULL"
            }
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
        viewBinding = true
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            path("src/main/jni/CMakeLists.txt")
            version("3.22.1")
        }
    }

    packagingOptions {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += listOf("META-INF/*")
        }
    }
}

dependencies {
    val core_ktx = "1.12.0"
    val appcompat = "1.6.1"
    val material = "1.11.0"
    val constraintlayout = "2.1.4"
    val lifecycle_version = "2.7.0"
    val coroutines = "1.7.3"
    val serialization = "1.6.0"
    val exoplayer = "2.19.1"
    val junit = "4.13.2"
    val mockito = "5.8.0"
    val kotlinx_coroutines_test = "1.7.3"
    val espresso = "3.5.1"
    val runner = "1.5.2"
    val rules = "1.5.0"

    implementation("androidx.core:core-ktx:$core_ktx")
    implementation("androidx.appcompat:appcompat:$appcompat")
    implementation("com.google.android.material:material:$material")
    implementation("androidx.constraintlayout:constraintlayout:$constraintlayout")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:$lifecycle_version")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:$lifecycle_version")
    
    // sherpa-onnx AAR - place in app/libs/sherpa-onnx.aar
    implementation(files("libs/sherpa-onnx.aar"))
    
    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:$coroutines")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutines")
    
    // Serialization for checkpoints/results JSON
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:$serialization")
    
    // Audio processing (for loading test audio)
    implementation("com.google.android.exoplayer:exoplayer:$exoplayer")
    
    // Testing
    testImplementation("junit:junit:$junit")
    testImplementation("org.mockito:mockito-core:$mockito")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:$kotlinx_coroutines_test")
    androidTestImplementation("androidx.test:runner:$runner")
    androidTestImplementation("androidx.test:rules:$rules")
    androidTestImplementation("androidx.test.espresso:espresso-core:$espresso")
}

kotlin {
    serializable {
        compilerMode = "EXPLICIT"
    }
}