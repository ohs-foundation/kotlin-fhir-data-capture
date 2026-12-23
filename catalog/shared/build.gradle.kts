import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpackConfig

plugins {
  alias(libs.plugins.android.kotlin.multiplatform.library)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.compose.multiplatform)
  alias(libs.plugins.kotlin.multiplatform)
  alias(libs.plugins.kotlin.serialization)
}

val androidNamespace: String by project
val androidCompileSdk: String by project
val androidCompileSdkMinor: String by project
val androidMinSdk: String by project

kotlin {
  jvm()

  @OptIn(ExperimentalWasmDsl::class)
  wasmJs {
    browser {
      val rootProjectDir = rootProject.projectDir.path
      commonWebpackConfig {
        devServer =
          (devServer ?: KotlinWebpackConfig.DevServer()).copy(
            static = (devServer?.static ?: mutableListOf()).apply { add(rootProjectDir) }
          )
      }
    }
    binaries.executable()
  }

  android {
    namespace = androidNamespace
    compileSdk {
      version =
        release(androidCompileSdk.toInt()) { minorApiLevel = androidCompileSdkMinor.toInt() }
    }
    minSdk = androidMinSdk.toInt()

    withHostTestBuilder {}
      .configure {
        isIncludeAndroidResources = true
        isReturnDefaultValues = true
      }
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

  listOf(iosSimulatorArm64(), iosArm64()).forEach {
    it.binaries.framework {
      baseName = "Catalog"
      isStatic = true
    }
  }

  sourceSets {
    androidMain {
      dependencies {
        implementation(libs.androidx.appcompat)
        implementation(libs.androidx.core)
        implementation(libs.compass.geolocation.mobile)
        implementation(libs.compass.permissions.mobile)
        implementation(libs.material)
      }
    }
    commonMain.dependencies {
      implementation(libs.compose.runtime)
      implementation(libs.compose.foundation)
      implementation(libs.compose.material3)
      implementation(libs.compose.ui)
      implementation(libs.compose.components.resources)
      implementation(libs.compose.ui.tooling.preview)
      implementation(libs.androidx.lifecycle.viewmodel.compose)
      implementation(libs.androidx.lifecycle.runtime.compose)
      implementation(libs.compass.geolocation)
      implementation(libs.kermit)
      implementation(libs.kotlinx.serialization.json)
      implementation(libs.kotlinx.coroutines.core)
      implementation(libs.navigation.compose)
      implementation(libs.ohs.fhir.engine.get().toString()) {
        exclude(group = "dev.ohs.fhir", module = "fhir-model-r4")
        exclude(group = "dev.ohs.fhir", module = "fhir-path-r4")
      }
      implementation(libs.ohs.fhir.path)
      implementation(libs.ohs.fhir.model)
      implementation(project(":contrib:barcode"))
      implementation(project(":contrib:widgets"))
      implementation(project(":datacapture"))
    }

    @Suppress("unused")
    val jvmMain by getting { dependencies { implementation(compose.desktop.currentOs) } }

    iosMain {
      dependencies {
        implementation(libs.compass.geolocation.mobile)
        implementation(libs.compass.permissions.mobile)
      }
    }

    wasmJsMain {
      dependencies {
        implementation(libs.compass.geolocation.browser)
        // fhir-engine's `sqlite-wasm-worker` is a local npm module that doesn't propagate from
        // Maven, so declare a copy here. See
        // https://github.com/ohs-foundation/kotlin-fhir-engine#required-workaround-for-consumers-targeting-jswasmjs
        implementation(
          npm(
            "sqlite-wasm-worker",
            layout.projectDirectory.dir("src/wasmJsMain/npm/sqlite-wasm-worker").asFile,
          )
        )
      }
    }
  }
}

// Keeps the generated Res package independent of the module's Gradle path.
compose.resources { packageOfResClass = "kotlin_fhir_data_capture.catalog.generated.resources" }
