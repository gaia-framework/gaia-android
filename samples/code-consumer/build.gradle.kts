plugins {
    kotlin("jvm") version "2.4.21"
    application
}

repositories {
    exclusiveContent {
        forRepository { maven { url = uri(providers.gradleProperty("pilotRepo").get()) } }
        filter { includeModule("com.gaiaframework", "gaia-code-sdk") }
    }
    mavenCentral()
}

dependencies {
    implementation("com.gaiaframework:gaia-code-sdk:0.1.0-local")
}

application { mainClass.set("ConsumerKt") }
