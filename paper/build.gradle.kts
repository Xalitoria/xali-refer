import mc.xalitoria.gradle.sibling

plugins {
    kotlin("plugin.serialization")
    alias(libs.plugins.shadow)
}

dependencies {
    implementation(sibling("common"))
    // Other plugins use the API's classes and Bukkit events from this jar at run time.
    implementation(sibling("api"))

    // Libraries the server downloads when the plugin loads (see loader.json); nothing declared here is shaded.
    api(libs.xalicraft.util.paper)
    api(libs.xalicraft.link)
    api(libs.xalicraft.database)
    api(libs.xalicraft.redis)
    api(libs.bundles.exposed)

    // Folia's API is Paper's plus the regionized scheduler, so it covers both platforms.
    compileOnly(libs.folia.api)
    compileOnly(libs.placeholderapi)
    compileOnly(libs.vanish.api)
    // XaliPlaytime provides this at run time (its jar carries the API); it is a required plugin.
    compileOnly(libs.xali.playtime.api)
    // XaliMenu provides this at run time (its jar carries the API), when it is installed and `menu.enabled` is on.
    compileOnly(libs.xali.menu.api)

    testImplementation(libs.xalicraft.util.paper)
    testImplementation(libs.xalicraft.redis)
    testImplementation(libs.folia.api)
    testImplementation(libs.placeholderapi)
    testImplementation(libs.xali.playtime.api)
    testImplementation(libs.xali.menu.api)
    testImplementation(libs.xalicraft.database)
    testImplementation(libs.bundles.exposed)
}

tasks.test {
    useJUnitPlatform()
}

tasks {
    jar { enabled = false }
    shadowJar {
        minimize {
            exclude(project(sibling("api").path))
        }
    }
    build {
        dependsOn(shadowJar)
    }
}
