pluginManagement {
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "VeloTube"

include(":app")
include(":mediaserviceinterfaces")
include(":youtubeapi")
include(":sharedutils")
include(":commons-io-2.8.0")

project(":mediaserviceinterfaces").projectDir = file("mediaservicecore/mediaserviceinterfaces")
project(":youtubeapi").projectDir = file("mediaservicecore/youtubeapi")
project(":sharedutils").projectDir = file("mediaservicecore/SharedModules/sharedutils")
project(":commons-io-2.8.0").projectDir = file("mediaservicecore/SharedModules/commons-io-2.8.0")
