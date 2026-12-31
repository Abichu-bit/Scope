plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.scope.camera"
    compileSdk = 35
    defaultConfig { applicationId = "com.scope.camera"; minSdk = 26; targetSdk = 35; versionCode = 2; versionName = "0.2" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    val camera = "1.4.1"
    implementation("androidx.camera:camera-camera2:$camera")
    implementation("androidx.camera:camera-lifecycle:$camera")
    implementation("androidx.camera:camera-view:$camera")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.10.0")
    implementation("com.google.mlkit:object-detection:17.0.2")
}