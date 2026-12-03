plugins {
    kotlin("jvm") version "2.4.20" apply false
}

version="1.0.0"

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
