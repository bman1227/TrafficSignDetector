plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {

    namespace = "com.example.trafficsigndetector"

    compileSdk = 35

    defaultConfig {

        applicationId = "com.example.trafficsigndetector"

        minSdk = 26
        targetSdk = 35

        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner =
            "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {

        release {

            isMinifyEnabled = false

            proguardFiles(
                getDefaultProguardFile(
                    "proguard-android-optimize.txt"
                ),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {

        sourceCompatibility =
            JavaVersion.VERSION_17

        targetCompatibility =
            JavaVersion.VERSION_17
    }

    kotlinOptions {

        jvmTarget = "17"
    }

    buildFeatures {

        viewBinding = true
    }

    androidResources {
        noCompress += "tflite"
    }

    packaging {

        resources {

            excludes +=
                "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {

    // Core Android

    implementation(
        "androidx.core:core-ktx:1.13.1"
    )

    implementation(
        "androidx.appcompat:appcompat:1.7.0"
    )

    implementation(
        "com.google.android.material:material:1.12.0"
    )

    implementation(
        "androidx.constraintlayout:constraintlayout:2.2.0"
    )

    // Lifecycle

    implementation(
        "androidx.lifecycle:lifecycle-runtime-ktx:2.8.7"
    )

    implementation(
        "androidx.activity:activity-ktx:1.10.0"
    )

    // CameraX

    // CameraX

    val cameraXVersion = "1.4.1"

    implementation(
        "androidx.camera:camera-core:$cameraXVersion"
    )

    implementation(
        "androidx.camera:camera-camera2:$cameraXVersion"
    )

    implementation(
        "androidx.camera:camera-lifecycle:$cameraXVersion"
    )

    implementation(
        "androidx.camera:camera-view:$cameraXVersion"
    )

    implementation(
        "androidx.camera:camera-video:$cameraXVersion"
    )

    implementation(
        "androidx.camera:camera-extensions:$cameraXVersion"
    )

    implementation(
        "androidx.camera:camera-effects:$cameraXVersion"
    )
    // TensorFlow Lite

    implementation(
        "org.tensorflow:tensorflow-lite:2.16.1"
    )

    implementation(
        "org.tensorflow:tensorflow-lite-support:0.4.4"
    )

    implementation(
        "org.tensorflow:tensorflow-lite-metadata:0.4.4"
    )

    implementation(
        "org.tensorflow:tensorflow-lite-select-tf-ops:2.16.1"
    )

    // GPU Delegate

    implementation(
        "org.tensorflow:tensorflow-lite-gpu:2.16.1"
    )

    // Coroutines

    implementation(
        "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1"
    )

    // Testing

    testImplementation(
        "junit:junit:4.13.2"
    )

    androidTestImplementation(
        "androidx.test.ext:junit:1.2.1"
    )

    androidTestImplementation(
        "androidx.test.espresso:espresso-core:3.6.1"
    )
}