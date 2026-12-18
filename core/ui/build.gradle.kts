plugins {
    id("gaia.android.library")
    alias(libs.plugins.kotlin.compose)
}
android {
    namespace = "com.gaiaframework.gaia.core.ui"
    buildFeatures.compose = true
}
dependencies {
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(project(":core:auth"))
    implementation(project(":core:common"))
    implementation(project(":core:domain"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.core.ktx)
    api(project(":core:designsystem"))
    api(project(":core:model"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material.icons.extended)
    api(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive)
    api(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.runtime.retain)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp.core)
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    implementation(libs.androidx.lifecycle.runtime.compose)
    testImplementation(project(":core:testing"))
}
