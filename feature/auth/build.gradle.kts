plugins {
    id("gaia.android.library")
    alias(libs.plugins.kotlin.compose)
}
android {
    namespace = "com.gaiaframework.gaia.feature.auth"
    buildFeatures.compose = true
}
dependencies {
    implementation(project(":core:auth"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:domain"))
    implementation(project(":core:model"))
    implementation(project(":core:ui"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
}
