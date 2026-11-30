plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "fornaxcitadel"
include("fornaxcitadel-core", "fornaxcitadel-paper", "fornaxcitadel-worldedit")
