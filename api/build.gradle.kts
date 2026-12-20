import mc.xalitoria.gradle.repo.mavenPaperMC

// What other Paper plugins compile against to query referrals or listen to XaliRefer Bukkit events.
// The server provides it at run time from XaliRefer's jar, so plugins list XaliRefer as a dependency and never bundle this.

plugins {
    `maven-publish`
}

repositories {
    mavenPaperMC()
}

dependencies {
    compileOnly(libs.paper.api)
    testImplementation(libs.paper.api)
}

tasks.test {
    useJUnitPlatform()
}
