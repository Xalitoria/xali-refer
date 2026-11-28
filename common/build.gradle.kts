import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// What the Paper and Velocity plugins share. It uses no platform API, so both jars bundle it, and it targets Java 17
// because Velocity may run on an older JVM than Paper.
dependencies {
    // The signed message's envelope. Both jars bundle this module, and each downloads the library when it loads.
    compileOnly(libs.xalicraft.link)

    testImplementation(libs.xalicraft.link)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}
