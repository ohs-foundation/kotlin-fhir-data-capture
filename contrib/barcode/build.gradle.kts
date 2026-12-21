import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
  alias(libs.plugins.kotlin.multiplatform)
  alias(libs.plugins.android.kotlin.multiplatform.library)
  alias(libs.plugins.cashapp.licensee)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.compose.multiplatform)
  alias(libs.plugins.maven.publish)
}

val androidCompileSdk: String by project
val androidCompileSdkMinor: String by project
val androidMinSdk: String by project

val androidNamespace: String by project
val mavenGroupId: String by project
val mavenArtifactId: String by project
val mavenVersion: String by project

kotlin {
  jvmToolchain(21)

  jvm()

  // The browser tests need the same Karma setup as :datacapture.
  val karmaConfigDirectory = rootDir.resolve("datacapture/karma.config.d")

  @OptIn(ExperimentalWasmDsl::class)
  wasmJs {
    browser {
      testTask {
        useKarma {
          useChromeHeadless()
          useConfigDirectory(karmaConfigDirectory)
        }
      }
    }
    binaries.library()
    // Compose UI tests need an executable to load Skiko in the browser.
    binaries.executable()
  }

  js {
    browser {
      testTask {
        useKarma {
          useChromeHeadless()
          useConfigDirectory(karmaConfigDirectory)
        }
      }
    }
    binaries.library()
    // Compose UI tests need an executable to load Skiko in the browser.
    binaries.executable()
  }

  android {
    namespace = androidNamespace
    compileSdk {
      version =
        release(androidCompileSdk.toInt()) { minorApiLevel = androidCompileSdkMinor.toInt() }
    }
    minSdk = androidMinSdk.toInt()
    withDeviceTestBuilder { sourceSetTreeName = "test" }
      .configure { instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }

    experimentalProperties["android.experimental.kmp.enableAndroidResources"] = true

    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }

    packaging {
      resources.excludes.addAll(
        listOf("META-INF/ASL2.0", "META-INF/ASL-2.0.txt", "META-INF/LGPL-3.0.txt")
      )
    }
  }

  iosSimulatorArm64()
  iosArm64()

  sourceSets {
    commonMain {
      dependencies {
        api(project(":datacapture"))
        implementation(libs.compose.runtime)
        implementation(libs.compose.foundation)
        implementation(libs.compose.material3)
        implementation(libs.compose.ui)
        implementation(libs.compose.components.resources)
        implementation(libs.compose.ui.tooling.preview)
        implementation(libs.kotlinx.coroutines.core)
        implementation(libs.kscan)
        implementation(libs.ohs.fhir.model)
      }
    }

    commonTest {
      dependencies {
        implementation(libs.compose.ui.test)
        implementation(libs.kotest.assertions.core)
        implementation(libs.kotlin.test)
        implementation(libs.kotlinx.coroutines.test)
      }
    }

    getByName("androidDeviceTest") {
      dependencies {
        implementation(libs.androidx.compose.ui.test.junit4)
        implementation(libs.androidx.compose.ui.test.manifest)
        implementation(libs.androidx.test.core)
        implementation(libs.androidx.test.ext.junit)
        implementation(libs.androidx.test.runner)
      }
    }

    // Test only: currentOs is specific to the build machine, so it must not be published.
    jvmTest { dependencies { implementation(compose.desktop.currentOs) } }

    androidMain {
      dependencies {
        implementation(libs.androidx.lifecycle.runtime.compose)
        implementation(libs.moko.permissions.camera)
        implementation(libs.moko.permissions.compose)
      }
    }

    iosMain {
      dependencies {
        implementation(libs.androidx.lifecycle.runtime.compose)
        implementation(libs.moko.permissions.camera)
        implementation(libs.moko.permissions.compose)
      }
    }
  }
}

licensee {
  allow("Apache-2.0")

  // slf4j (pulled in by dbus-java)
  allow("MIT")

  listOf(
      // moko-permissions
      "https://github.com/icerockdev/moko-permissions/blob/master/LICENSE.md",

      // Compass (pulled in by :datacapture)
      "https://github.com/jordond/compass/blob/master/LICENSE",

      // FileKit (pulled in by :datacapture)
      "https://github.com/vinceglb/FileKit/blob/main/LICENSE",

      // dbus-java (pulled in by FileKit)
      "https://github.com/hypfvieh/dbus-java/blob/master/LICENSE",
    )
    .forEach { allowUrl(it) }
}

mavenPublishing {
  publishToMavenCentral()
  signAllPublications()
  coordinates(mavenGroupId, mavenArtifactId, mavenVersion)

  pom {
    name = "Kotlin FHIR Data Capture Barcode"
    description = "A barcode scanner widget for the Kotlin FHIR Data Capture library"
    inceptionYear = "2026"
    url = "https://github.com/ohs-foundation/kotlin-fhir-data-capture"
    licenses {
      license {
        name = "The Apache License, Version 2.0"
        url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
        distribution = "https://www.apache.org/licenses/LICENSE-2.0.txt"
      }
    }
    developers {
      developer {
        id = "ohs-foundation"
        name = "Open Health Stack Foundation"
        url = "https://ohs.dev/"
      }
    }
    scm {
      url = "https://github.com/ohs-foundation/kotlin-fhir-data-capture/"
      connection = "scm:git:git://github.com/ohs-foundation/kotlin-fhir-data-capture.git"
      developerConnection =
        "scm:git:ssh://git@github.com/ohs-foundation/kotlin-fhir-data-capture.git"
    }
  }
}
