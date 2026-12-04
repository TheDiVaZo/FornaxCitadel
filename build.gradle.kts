plugins {
    kotlin("jvm") version "2.4.20" apply false
}

version="1.0.1-SNAPSHOT"

if (System.getenv("JITPACK") == "true") {
    version = System.getenv("VERSION") ?: version

    subprojects {
        group = "com.github.TheDiVaZo.FornaxCitadel"
    }
}

val pluginModules = listOf(":fornaxcitadel-paper", ":fornaxcitadel-worldedit")
val pluginJars by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    pluginModules.forEach { module ->
        pluginJars(project(path = module, configuration = "shadowRuntimeElements"))
    }
}

tasks.register<Zip>("packageFornaxCitadel") {
    group = "build"
    description = "Builds the Paper and WorldEdit plugins and packages their JARs in a ZIP."
    dependsOn(pluginModules.map { "$it:build" })

    from(pluginJars)
    archiveFileName.set("FornaxCitadel.zip")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
}

configure(listOf(project(":fornaxcitadel-core"), project(":fornaxcitadel-paper"))) {
    pluginManager.withPlugin("java") {
        apply(plugin = "maven-publish")

        extensions.configure<PublishingExtension> {
            publications {
                register<MavenPublication>("mavenJava") {
                    from(components["java"])
                }
            }
            repositories {
                maven {
                    name = "githubPackages"
                    url = uri("https://maven.pkg.github.com/thedivazo/FornaxCitadel")
                    credentials(PasswordCredentials::class)
                }
            }
        }
    }
}
