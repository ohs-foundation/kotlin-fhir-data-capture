enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
  repositories {
    google()
    gradlePluginPortal()
    mavenCentral()
  }
}

dependencyResolutionManagement {
  @Suppress("UnstableApiUsage")
  repositories {
    google()
    mavenCentral()
    maven(url = "https://oss.sonatype.org/content/repositories/snapshots")
    gradlePluginPortal()
  }
}

rootProject.name = "kotlin-fhir-data-capture"

include(
  ":datacapture",
  ":contrib:barcode",
  ":contrib:widgets",
  ":catalog:shared",
  ":catalog:androidApp",
)
