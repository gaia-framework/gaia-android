plugins {
    id("gaia.android.library")
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.protobuf)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}
android {
    namespace = "com.gaiaframework.gaia.core.data"
    defaultConfig { consumerProguardFiles("consumer-rules.pro") }
}
protobuf {
    protoc { artifact = "com.google.protobuf:protoc:" + libs.versions.protobuf.get() }
    generateProtoTasks { all().configureEach { builtins { create("java") { option("lite") } } } }
}
dependencies {
    implementation(project(":core:auth"))
    implementation(project(":core:common"))
    implementation(project(":core:domain"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.webkit)
    implementation(libs.protobuf.javalite)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.hilt.android)
    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp.core)
    ksp(libs.hilt.compiler)
    testImplementation(libs.junit)
    testImplementation(project(":core:testing"))
    testImplementation(project(":core:realtime"))
    testImplementation(libs.mockk)
    testImplementation(platform(libs.okhttp.bom))
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.retrofit.kotlinx.serialization)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
