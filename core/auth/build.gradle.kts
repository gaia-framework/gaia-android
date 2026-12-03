plugins {
    id("gaia.android.library")
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}
android { namespace = "com.gaiaframework.gaia.core.auth" }
dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:domain"))
    implementation(project(":core:model"))
    implementation(libs.androidx.browser)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.androidx.core.ktx)
    implementation(libs.googleid)
    implementation(libs.hilt.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.tink) {
        // Nimbus compiles its optional JOSE algorithms against Tink. Keep the exact crypto runtime
        // without replacing Android's protobuf-lite or adding Nimbus's optional Gson graph.
        exclude(group = "com.google.protobuf")
        exclude(group = "com.google.code.gson")
    }
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
