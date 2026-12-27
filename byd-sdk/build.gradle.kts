// CarLink's one way to the BYD SDK (android.hardware.bydauto, in DiLink's framework), from the app's own process.
// Both engines and CarLink call it; nothing here reaches the car over ADB. See design/RESEARCH_2026-11_BYD_CAR_DATA.md
// Part 5.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.carlink.byd"
    // The lowest of its users' (DiAuto compiles against 36), so every module may depend on it.
    compileSdk = 36

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    testImplementation(libs.junit)
    testImplementation("org.robolectric:robolectric:4.17")
}
