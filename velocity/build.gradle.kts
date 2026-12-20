import mc.xalitoria.gradle.repo.mavenPaperMC
import mc.xalitoria.gradle.sibling

plugins {
    alias(libs.plugins.shadow)
}

repositories {
    mavenPaperMC()
}

// Declared with api, so the proxy downloads these libraries when the plugin loads (Velocity has none) and the
// plugin gets a loader class; nothing declared with api is shaded.
dependencies {
    implementation(sibling("common"))
    api("org.jetbrains.kotlin:kotlin-stdlib:${libs.versions.kotlin.get()}")
    api(libs.xali.util.velocity)
    api(libs.xali.util.link)
    compileOnly(libs.velocity.api)

    testImplementation(libs.velocity.api)
    testImplementation(libs.xali.util.velocity)
    testImplementation(libs.xali.util.link)
}

tasks {
    jar { enabled = false }
    test { useJUnitPlatform() }
    build {
        dependsOn(shadowJar)
    }
}
