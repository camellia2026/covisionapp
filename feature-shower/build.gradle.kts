plugins {
    // AGP 9 is already on the root classpath via :app; applying it without a version
    // avoids "already on the classpath with an unknown version".
    id("com.android.library")
}

android {
    namespace = "cn.edu.sicnu.scnujw.feature.shower"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("proguard-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.gson)
    implementation(libs.androidx.security.crypto)

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
