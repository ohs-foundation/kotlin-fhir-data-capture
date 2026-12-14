# Kotlin FHIR Data Capture

[![tests](https://github.com/ohs-foundation/kotlin-fhir-data-capture/actions/workflows/run-tests.yml/badge.svg)](https://github.com/ohs-foundation/kotlin-fhir-data-capture/actions/workflows/run-tests.yml)
[![Release](https://img.shields.io/maven-central/v/dev.ohs.fhir/fhir-data-capture?color=yellow&label=fhir-data-capture)](https://central.sonatype.com/artifact/dev.ohs.fhir/fhir-data-capture)
[![Release](https://img.shields.io/maven-central/v/dev.ohs.fhir/fhir-data-capture-jvm?color=yellow&label=jvm)](https://central.sonatype.com/artifact/dev.ohs.fhir/fhir-data-capture-jvm)
[![Release](https://img.shields.io/maven-central/v/dev.ohs.fhir/fhir-data-capture-wasm-js?color=yellow&label=wasm-js)](https://central.sonatype.com/artifact/dev.ohs.fhir/fhir-data-capture-wasm-js)
[![Release](https://img.shields.io/maven-central/v/dev.ohs.fhir/fhir-data-capture-js?color=yellow&label=js)](https://central.sonatype.com/artifact/dev.ohs.fhir/fhir-data-capture-js)
[![Release](https://img.shields.io/maven-central/v/dev.ohs.fhir/fhir-data-capture-android?color=yellow&label=android)](https://central.sonatype.com/artifact/dev.ohs.fhir/fhir-data-capture-android)
[![Release](https://img.shields.io/maven-central/v/dev.ohs.fhir/fhir-data-capture-iossimulatorarm64?color=yellow&label=iossimulatorarm64)](https://central.sonatype.com/artifact/dev.ohs.fhir/fhir-data-capture-iossimulatorarm64)
[![Release](https://img.shields.io/maven-central/v/dev.ohs.fhir/fhir-data-capture-iosarm64?color=yellow&label=iosarm64)](https://central.sonatype.com/artifact/dev.ohs.fhir/fhir-data-capture-iosarm64)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](https://opensource.org/licenses/Apache-2.0)

A Kotlin Multiplatform library for collecting, validating, and processing structured healthcare data using [HL7 FHIR Questionnaires](https://www.hl7.org/fhir/questionnaire.html).

## Key features

- Renders FHIR R4 [Questionnaires](https://www.hl7.org/fhir/questionnaire.html) as
  [Compose Multiplatform](https://www.jetbrains.com/compose-multiplatform/) forms across Android,
  iOS, Desktop (JVM), and Web (JS/Wasm)
- Skip logic via `enableWhen` and SDC expression extensions (`enableWhenExpression`,
  `calculatedExpression`, `variable`, `answerExpression`)
- Answer validation against questionnaire constraints, with per-field error messages and a
  standalone validation API
- Pagination, review page, read-only mode, repeating groups, and entry-mode control
- Template-based and definition-based [data extraction](#extracting-fhir-resources) of FHIR
  resources from questionnaire responses
- FHIRPath evaluation powered by
  [Kotlin FHIRPath](https://github.com/ohs-foundation/kotlin-fhirpath)
- Predictable and [well-documented](#conformance) behavior, including explicit documentation of
  what is *not* supported

## Conformance

For the full conformance analysis, see the [conformance](docs/conformance.md) doc.

### FHIR Questionnaire specification

The library renders and processes
[Questionnaire](https://hl7.org/fhir/R4/questionnaire.html) and
[QuestionnaireResponse](https://hl7.org/fhir/R4/questionnaireresponse.html) resources from
[FHIR R4 (v4.0.1)](https://hl7.org/fhir/R4/).

See [FHIR Questionnaire specification conformance](docs/conformance.md#fhir-questionnaire-specification)
for the implementation status of every item type, item control, form behavior element, and
standard extension.

### Structured Data Capture specification

The library implements a subset of the
[Structured Data Capture implementation guide STU4 (v4.0.0)](https://hl7.org/fhir/uv/sdc/STU4/).
Advanced rendering, form behavior and calculation, and template-based and definition-based
extraction are implemented. The SDC population module and the other extraction mechanisms are not.

See [SDC conformance](docs/conformance.md#structured-data-capture-specification) for
feature-by-feature status, supported expression languages, and FHIRPath environment variables.

## Supported platforms

The library's support for different
[target platforms](https://kotlinlang.org/docs/multiplatform-dsl-reference.html#targets)
is listed in the following table:

| Target platform                    | Gradle target | Artifact suffix | Support |
|:-----------------------------------|:--------------|:----------------|:--------|
| Kotlin/JVM                         | `jvm`         | `-jvm`          | ✅      |
| Kotlin/Wasm                        | `wasmJs`      | `-wasm-js`      | ✅      |
| Kotlin/Wasm                        | `wasmWasi`    | `-wasm-wasi`    | ⛔      |
| Kotlin/JS                          | `js`          | `-js`           | ✅      |
| Android applications and libraries | `android`     | `-android`      | ✅      |

The library also supports the following
[Kotlin/Native targets](https://kotlinlang.org/docs/native-target-support.html):

| Gradle target     | Artifact suffix      | Tier | Support |
|:------------------|:---------------------|:-----|:--------|
| iosSimulatorArm64 | `-iossimulatorarm64` | 1    | ✅      |
| iosArm64          | `-iosarm64`          | 1    | ✅      |

## Catalog app

The `catalog` module is a multiplatform demo application. To run the iOS variant see
[catalog-iosApp/README.md](catalog-iosApp/README.md).

## User guide

### Adding the library dependency to your project

Add the `mavenCentral()`[^1] repository to the `build.gradle.kts` file in your project root.

```kotlin
// build.gradle.kts
repositories {
    // Other repositories such as gradlePluginPortal() and google()
    mavenCentral()
}
```

[^1]: Early versions of this library (up to `1.0.0-beta02`) were published under the group ID
`com.google.android.fhir` and artifact ID `data-capture` on
[Google Maven](https://maven.google.com/web/index.html#com.google.android.fhir:data-capture).

Follow the instructions for your project type below.

#### Kotlin Multiplatform projects

For Kotlin Multiplatform projects, add the dependency to the shared `commonMain` source set within
the `kotlin` block of the module's `build.gradle.kts` file (e.g., `composeApp/build.gradle.kts` or
`shared/build.gradle.kts`). This makes the library available across all platforms in your project.

```kotlin
// e.g., composeApp/build.gradle.kts or shared/build.gradle.kts
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("dev.ohs.fhir:fhir-data-capture:2.0.0-alpha05")
        }
    }
}
```

#### Android projects

For Android projects, add the dependency to the `dependencies` block in the module's
`build.gradle.kts` file (e.g., `app/build.gradle.kts`).

```kotlin
// e.g., app/build.gradle.kts
dependencies {
    implementation("dev.ohs.fhir:fhir-data-capture:2.0.0-alpha05")
}
```

### Working with Questionnaires

Render a questionnaire using the `Questionnaire` composable.

```kotlin
val coroutineScope = rememberCoroutineScope()

Questionnaire(
    questionnaireJson = myQuestionnaireJson,
    questionnaireResponseJson = existingResponseJson, // optional pre-fill
    config = QuestionnaireConfig(
        showSubmitButton = true,
        showCancelButton = true,
        showReviewPage = false,
        isReadOnly = false,
    ),
    onSubmit = { getResponse ->
        coroutineScope.launch {
            // Validates the response first. On failure an error dialog
            // is shown and the coroutine is cancelled.
            val response = getResponse()
            // handle QuestionnaireResponse
        }
    },
    onCancel = {
        navController.popBackStack()
    },
)
```

See [`QuestionnaireConfig`](datacapture/src/commonMain/kotlin/dev/ohs/fhir/datacapture/QuestionnaireComposable.kt)
for all display options (review page, read-only mode, required and optional labels, long-scroll
navigation, custom submit button text, and the "submit anyway" escape hatch).

To make [launch context](docs/conformance.md#form-behavior-and-calculation) resources such as
`%patient` available to the questionnaire's FHIRPath expressions, pass them as JSON via
`questionnaireLaunchContextMap`, keyed by the launch context name declared in the questionnaire.

```kotlin
Questionnaire(
    questionnaireJson = myQuestionnaireJson,
    questionnaireLaunchContextMap = mapOf("patient" to patientJson),
    onSubmit = { getResponse -> /* handle submit as above */ },
    onCancel = { /* handle cancel as above */ },
)
```

### Configuring the library

Optional integration hooks are supplied through
[`DataCaptureConfig`](datacapture/src/commonMain/kotlin/dev/ohs/fhir/datacapture/DataCaptureConfig.kt)
via a CompositionLocal.

```kotlin
CompositionLocalProvider(
    LocalDataCaptureConfig provides
        DataCaptureConfig(
            // Resolve external (non-contained) answerValueSet URIs to answer options.
            valueSetResolverExternal = myValueSetResolver,
            // Resolve application/x-fhir-query expressions (answerExpression, variable).
            xFhirQueryResolver = myXFhirQueryResolver,
            // Fetch media content referenced by URL (itemMedia).
            urlResolver = myUrlResolver,
        ),
) {
    Questionnaire(
        questionnaireJson = myQuestionnaireJson,
        onSubmit = { getResponse -> /* handle submit */ },
        onCancel = { /* handle cancel */ },
    )
}
```

Without these hooks, external value sets resolve to no options and x-fhir-query expressions fail.
See the [conformance](docs/conformance.md) doc for which features depend on which resolver.

### Validating a QuestionnaireResponse

The `Questionnaire` composable validates answers as the user fills the form and on submit. To
validate a response outside the UI, use
[`QuestionnaireResponseValidator`](datacapture/src/commonMain/kotlin/dev/ohs/fhir/datacapture/validation/QuestionnaireResponseValidator.kt).

```kotlin
val results: Map<String, List<ValidationResult>> = // keyed by linkId
    QuestionnaireResponseValidator.validateQuestionnaireResponse(
        questionnaire = questionnaire,
        questionnaireResponse = questionnaireResponse,
    )
```

See [validation conformance](docs/conformance.md#validation-extensions-and-elements) for the
supported constraints and their caveats.

### Extracting FHIR resources

Extraction converts a completed `QuestionnaireResponse` into other FHIR resources, for example a
`Patient` from a registration questionnaire or an `Observation` from a clinical assessment.

Extraction is not invoked by the `Questionnaire` composable. Run it on the response returned from
`onSubmit`. The library does not persist extracted resources. Submitting them to a FHIR server, or
otherwise storing them, is the caller's responsibility.

The following table lists the SDC extraction mechanisms and their entry points. See
[extraction conformance](docs/conformance.md#data-extraction) for extension-level status.

| Mechanism                                                                               | Entry point                                                                                                                                    | Support |
|:----------------------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------|:--------|
| [Template-based](https://hl7.org/fhir/uv/sdc/STU4/extraction.html#template-extract)     | [`TemplateExtractionEngine`](datacapture/src/commonMain/kotlin/dev/ohs/fhir/datacapture/extraction/template/TemplateExtractionEngine.kt)       | ✅       |
| [Definition-based](https://hl7.org/fhir/uv/sdc/STU4/extraction.html#definition-extract) | [`DefinitionExtractionEngine`](datacapture/src/commonMain/kotlin/dev/ohs/fhir/datacapture/extraction/definition/DefinitionExtractionEngine.kt) | ⚠️      |
| [StructureMap-based](https://hl7.org/fhir/uv/sdc/STU4/extraction.html#map-extract)      |                                                                                                                                                | ⛔       |
| [Observation-based](https://hl7.org/fhir/uv/sdc/STU4/extraction.html#obs-extract)       |                                                                                                                                                | ⛔       |

#### Template-based extraction

`TemplateExtractionEngine` builds resources from templates contained in the `Questionnaire`:

1. Template resources are contained in the `Questionnaire` and declared on the `Questionnaire` or
   on its items. See [Template declarations](#template-declarations).
2. Elements inside each template carry `templateExtractContext` and `templateExtractValue`
   extensions. Their FHIRPath expressions bind the template to data in the
   `QuestionnaireResponse`. See [Template extensions](#template-extensions).
3. `TemplateExtractionEngine.extract()` evaluates the expressions against a
   `QuestionnaireResponse` and returns a `Bundle` of the resulting resources.

##### Template declarations

A template is declared with one of the following extensions:

- **`sdc-questionnaire-templateExtract`**: placed on the `Questionnaire` or on an item. References
  one contained resource, which produces at most one `Bundle` entry per evaluation.
  `TemplateExtractionEngine` generates the entry's `fullUrl` and `request`: a `POST` when the extracted resource has no `id`,
  and a `PUT` otherwise.
  - On the `Questionnaire`, the template is evaluated once.
  - On an item, the template is evaluated once per group instance for a repeating group, once per
    answer for a repeating question, and once otherwise.
  - An item-level template is not evaluated when the `QuestionnaireResponse` has no matching item,
    or when a repeating question has no answers.
  - When the `QuestionnaireResponse` has several items matching an item that is not a repeating
    group, only the first is used.
- **`sdc-questionnaire-templateExtractBundle`**: placed on the `Questionnaire`. References one
  contained `Bundle` whose entries are templates.
  - Entries are emitted as authored after their template extensions are processed.
    `TemplateExtractionEngine` does not generate `fullUrl` or `request` for them, so each entry
    must carry its own.
  - Only the first `templateExtractBundle` extension on the `Questionnaire` is used.

Both extensions must reference a resource contained in the `Questionnaire`. References to
non-contained resources are not resolved.

##### Template extensions

- **`sdc-questionnaire-templateExtractContext`**: sets the FHIRPath evaluation context for the
  element it is attached to and for that element's descendants.
  - The starting context is the `QuestionnaireResponse` for a `Questionnaire`-level template, and
    the matching response item for an item-level template. For a repeating question, the response
    item holds only the answer being extracted.
  - A nested context expression is evaluated relative to the enclosing context.
  - When the expression returns multiple results, an element of an array, or an entry of a
    template `Bundle`, is emitted once per result. On the root of a `templateExtract` template or
    on a single-valued element, only the first result is used.
- **`sdc-questionnaire-templateExtractValue`**: replaces the element it is attached to with the
  result of the FHIRPath expression, evaluated against the current context.
  - On a primitive element, the result replaces the value. Inside an array, each result becomes
    one array element. On a single-valued element, only the first result is used.
  - On a complex element, the result replaces the whole element and must itself be a complex
    value. The same multiple-result rules apply.

**No-result behavior**: when a `templateExtractContext` or `templateExtractValue` expression
returns no results, the element it is attached to is omitted from the output. It is not set to an
empty or null value. When this happens on the root of a template, no resource is extracted for it.

##### Usage

```kotlin
val json = Json {
    explicitNulls = false
    encodeDefaults = false
}

val questionnaire = json.decodeFromString<Questionnaire>(myQuestionnaireJson)
if (TemplateExtractionEngine.canExtract(questionnaire)) {
    val bundle: Bundle = TemplateExtractionEngine.extract(questionnaire, questionnaireResponse)
    // post the bundle to your FHIR server
}
```

**Behavior**

- `TemplateExtractionEngine.canExtract()` returns `true` when the `Questionnaire` or any of its
  items declares a template.
- `TemplateExtractionEngine.extract()` takes the Kotlin FHIR `dev.ohs.fhir.model.r4.Questionnaire`
  model, not the JSON string passed to the `Questionnaire` composable. Decode the JSON with a
  `kotlinx.serialization` `Json` instance as shown. The model class shares its name with the
  composable, so import one of them with an alias when both are used in the same file.
- `TemplateExtractionEngine.extract()` is a synchronous, non-suspending function.
- The returned `Bundle` contains one entry per extracted resource. Its `type` is `transaction`,
  unless a template `Bundle` is declared, in which case it is the `type` of that template
  `Bundle`. It has no entries when `TemplateExtractionEngine.canExtract()` is `false`.
- `TemplateExtractionEngine.extractWithOutcome()` returns the same `Bundle` as an `ExtractionOutcome`, together
  with `omittedConditions`: each `ifMatch`, `ifNoneMatch`, or `ifNoneExist` header that a
  `templateExtract` declares but that was left out because its expression has no value or fails to
  evaluate. SDC still extracts such an entry, so its request is unconditional: a create can
  duplicate a resource, and an update can overwrite a newer version. Check `omittedConditions`
  before you submit the `Bundle` if that is not acceptable.

**Errors**

- `TemplateExtractionEngine.extract()` throws `DataExtractionException` when
  `questionnaireResponse.questionnaire` is set and does not match `questionnaire.url`, its version,
  or `Questionnaire/{id}`, when a declared template reference does not resolve to a contained
  resource, when a value cannot be converted to the type of the element it replaces, or when an
  extracted resource or `Bundle` entry cannot be built from the processed template.
- A template FHIRPath expression that fails to evaluate does not throw. The failure is logged and
  the expression is treated as returning no results.
- A `templateExtract` `fullUrl`, `resourceId`, `ifNoneMatch`, `ifModifiedSince`, `ifMatch`, or
  `ifNoneExist` expression that returns no results, fails to evaluate, or returns a value of the
  wrong type does not throw. The failure is logged, the property is omitted (a `urn:uuid:` is
  generated for `fullUrl`), and the resource is still extracted.

See the [SDC template-based extraction specification](https://hl7.org/fhir/uv/sdc/STU4/extraction.html#template-extract)
for the full model, including cross-resource references via `sdc-questionnaire-extractAllocateId`.

#### Definition-based extraction

`DefinitionExtractionEngine` builds resources from the structure of the `Questionnaire`:

1. A `definitionExtract` extension on the `Questionnaire` or on an item starts a resource of the
   type or profile named by its `definition` canonical.
2. Items below it whose `definition` is `<canonical>#<element id>` write their answers into that
   element. See [Definition extensions](#definition-extensions).
3. `DefinitionExtractionEngine.extract()` walks the `QuestionnaireResponse` and returns a `Bundle`
   of the resulting resources.

##### Definition extensions

- **`sdc-questionnaire-definitionExtract`**: placed on the `Questionnaire` or on an item. Produces
  one `Bundle` entry per extracted resource. `DefinitionExtractionEngine` generates the entry's
  `fullUrl` and `request`: a `POST` when the extracted resource has no `id`, and a `PUT` otherwise.
  - On the `Questionnaire`, the resource is always extracted.
  - On an item, the resource is extracted once per group instance for a repeating group, once per
    answer for a repeating question, and once otherwise.
  - An item-level resource is not extracted when the item has no answers, or when its only
    answers belong to a nested `definitionExtract` for another resource.
  - Its `fullUrl`, `ifNoneMatch`, `ifModifiedSince`, `ifMatch`, and `ifNoneExist` sub-extensions
    are FHIRPath expressions.
  - When the canonical is a profile, it is added to `meta.profile`.
- **`Questionnaire.item.definition`**: writes the item's answers into the element it names, for
  example `http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family`.
  - A group mapped to an element creates one element per group instance, and its child items
    write into that element. Outside such a group, each item creates its own element.
  - Intermediate elements are created as needed.
  - A choice element is resolved from the answer type (`Observation.value[x]`) or from the
    element id (`Observation.valueQuantity`).
  - A `definition` for another canonical is ignored.
- **`sdc-questionnaire-definitionExtractValue`**: writes a `fixed-value`, or the result of a
  FHIRPath `expression`, into the element named by its `definition`.
  - On the `Questionnaire`, the value is always written. On an item, it is written when the item
    has answers.
  - Values that one item writes below the same repeating element, for example
    `Patient.identifier.system` and `Patient.identifier.value`, share one element.
  - When the expression returns multiple results for a single-valued element, only the first is
    used.
- **`sdc-questionnaire-extractAllocateId`**: allocates a `urn:uuid:` exposed as a FHIRPath
  variable. One value is allocated on the `Questionnaire`, per group instance for a repeating
  group, and per answer for a repeating question.

**No-result behavior**: when a `definitionExtractValue` expression returns no results, nothing is
written. When a `fullUrl` expression returns no results, a `urn:uuid:` is generated. When an
`ifNoneMatch`, `ifModifiedSince`, `ifMatch`, or `ifNoneExist` expression returns no results, that
header is omitted and the resource is still extracted, as the SDC
[`definitionExtract`](https://hl7.org/fhir/uv/sdc/STU4/StructureDefinition-sdc-questionnaire-definitionExtract.html)
extension requires. An `ifModifiedSince` result must be a timestamp with a time zone.

##### Usage

```kotlin
if (DefinitionExtractionEngine.canExtract(questionnaire)) {
    val bundle: Bundle = DefinitionExtractionEngine.extract(questionnaire, questionnaireResponse)
    // post the bundle to your FHIR server
}
```

**Behavior**

- `DefinitionExtractionEngine.canExtract()` returns `true` when the `Questionnaire` or any of its
  items declares a `definitionExtract`.
- `DefinitionExtractionEngine.extract()` takes the Kotlin FHIR `dev.ohs.fhir.model.r4.Questionnaire`
  model and is a synchronous, non-suspending function.
- The returned `Bundle` contains one entry per extracted resource. Its `type` is `transaction`.
  It has no entries when `DefinitionExtractionEngine.canExtract()` is `false`.
- `DefinitionExtractionEngine.extractWithOutcome()` returns the same `Bundle` as an `ExtractionOutcome`, together
  with `omittedConditions`: each `ifMatch`, `ifNoneMatch`, or `ifNoneExist` header that a
  `definitionExtract` declares but that was left out because its expression has no value or fails to
  evaluate. SDC still extracts such an entry, so its request is unconditional: a create can
  duplicate a resource, and an update can overwrite a newer version. Check `omittedConditions`
  before you submit the `Bundle` if that is not acceptable.
- The resource type is taken from a core resource canonical, or from the element ids used with a
  profile canonical. Otherwise it is taken from the optional `resolveProfileResourceType`
  argument.
- Profile StructureDefinitions are not read. Fixed values, pattern values, and slices defined by
  a profile are not applied. An item or value mapped to an extension slice, such as
  `Patient.extension:birthPlace`, is omitted.
- The deprecated `sdc-questionnaire-itemExtractionContext` extension is not supported. Use
  `definitionExtract` instead.

**Errors**

- `DefinitionExtractionEngine.extract()` throws `DataExtractionException` when
  `questionnaireResponse.questionnaire` is set and does not match `questionnaire.url`, its version,
  or `Questionnaire/{id}`, when a single-valued element receives multiple answers, answers from
  multiple items, or multiple instances of a group, when a `definition` has no element id or a
  question's `definition` names only the resource, or when two `definitionExtract` extensions in one
  scope share a canonical.
- A `definitionExtractValue` expression that fails to evaluate does not throw. The failure is logged
  and the expression is treated as returning no results.
- A `definitionExtract` expression that fails to evaluate, or that returns a value of the wrong
  type, does not throw. The failure is logged and the expression is treated as returning no
  results: the header is omitted, or a `urn:uuid:` is generated for `fullUrl`. The resource is
  still extracted.
- An item or `definitionExtractValue` that cannot be written, for example because its `definition`
  names an element that does not exist, does not throw. The failure is logged and the item, with
  the items below it, or the value is omitted.
- A resource that cannot be built, for example because a coded answer is not in a required value
  set, does not throw. The failure is logged and the resource is omitted. When another extracted
  resource refers to its `fullUrl`, `DefinitionExtractionEngine.extract()` throws
  `DataExtractionException` instead.

See the [SDC definition-based extraction specification](https://hl7.org/fhir/uv/sdc/STU4/extraction.html#definition-extract)
for the full model.

## Developer guide

### Testing

Tests are located in the following source sets:

- `commonTest`: Shared tests (logical validation rules and Compose UI rendering/flows) that run
  across all targets.
- `jvmTest`: JVM-specific tests verifying localized date, time, and datetime input
  parsing/formatting using JVM Locales (`java.util.Locale`).
- `androidDeviceTest`: Android-specific instrumentation tests verifying interactions with native
  Android date, time, and datetime picker dialogs (requires a connected device or emulator).

#### CI platform coverage

The [CI pipeline](.github/workflows/run-tests.yml) automatically runs checks on every push and pull
request. The table below details which test source sets (listed above) are executed by each target's
CI task:

| Platform                  | Gradle task                                 | CI runner       | Test source sets        | Notes                                                                                                                                                                       |
|:--------------------------|:--------------------------------------------|:----------------|:------------------------|:----------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **JVM**                   | `:datacapture:jvmTest`                      | `ubuntu-latest` | `commonTest`, `jvmTest` | Requires `xvfb-run` on Linux runners to host virtual framebuffer for Compose tests                                                                                          |
| **Wasm JS (Browser)**     | `:datacapture:wasmJsBrowserTest`            | `ubuntu-latest` | `commonTest`            | Runs in headless Chrome                                                                                                                                                     |
| **JS (Browser)**          | `:datacapture:jsBrowserTest`                | `ubuntu-latest` | `commonTest`            | Runs in headless Chrome                                                                                                                                                     |
| **Android**               | `:datacapture:testAndroidHostTest`          | `ubuntu-latest` | `commonTest`            | Runs host unit tests on JVM                                                                                                                                                 |
| **iOS (Simulator)**       | `:datacapture:iosSimulatorArm64Test`        | `macos-latest`  | `commonTest`            | Runs in simulator environment                                                                                                                                               |
| **iOS Release Framework** | `:datacapture:linkReleaseFrameworkIosArm64` | `macos-latest`  | N/A                     | Build-only regression check (no test source sets) guarding against the Kotlin/Native LTO OOM in [#35](https://github.com/ohs-foundation/kotlin-fhir-data-capture/issues/35) |

#### Running tests locally

To run all CI-validated test suites locally:

```bash
./gradlew check
```

To run a specific test suite locally, run the corresponding Gradle task:

- **JVM**: `./gradlew :datacapture:jvmTest`
- **Wasm**: `./gradlew :datacapture:wasmJsBrowserTest`
- **JS**: `./gradlew :datacapture:jsBrowserTest`
- **Android Host**: `./gradlew :datacapture:testAndroidHostTest`
- **iOS Simulator**: `./gradlew :datacapture:iosSimulatorArm64Test`
- **iOS Release Framework**: `./gradlew :datacapture:linkReleaseFrameworkIosArm64`

##### On-device Android tests

The platform-specific Android UI tests (located under `androidDeviceTest`) are **not** run
automatically on CI. To run them locally:

1. Connect a physical Android device or start an emulator.
2. Execute the connected test task:
   ```bash
   ./gradlew :datacapture:connectedAndroidDeviceTest
   ```

### Publishing

To publish a new release, first update `mavenVersion` in `gradle.properties` to the new version.
Then follow one of the methods below:

#### Maven Local

To publish artifacts to your local Maven repository (`~/.m2/repository`) for local development and
testing, run:

```bash
./gradlew :datacapture:publishToMavenLocal
```

#### Maven Central

Publishing to Maven Central requires two sets of credentials:

1. Maven Central credentials: your Sonatype portal username and password tokens.
2. GPG signing: a GPG key and its passphrase, used to sign all published artifacts.

See the
[Kotlin Multiplatform Publishing Guide](https://kotlinlang.org/docs/multiplatform/multiplatform-publish-libraries-to-maven.html)
and the
[Maven Central Publishing Guide](https://central.sonatype.org/publish/publish-portal-guide/) for
more information on how to set up these credentials.

##### Publishing to Maven Central manually

For manual publishing, store the credentials in the global `~/.gradle/gradle.properties` in your
environment (not the project's `gradle.properties`) so they are never committed to the repository:

```properties
# Maven Central Credentials
mavenCentralUsername=YOUR_USERNAME_TOKEN
mavenCentralPassword=YOUR_PASSWORD_TOKEN

# GPG Signing (file-based)
signing.keyId=YOUR_KEY_ID
signing.password=YOUR_KEY_PASSWORD
signing.secretKeyRingFile=/path/to/secring.gpg
```

Then run:

```bash
./gradlew :datacapture:publishToMavenCentral
```

##### Publishing to Maven Central using GitHub Actions

The project includes a GitHub Actions [workflow](.github/workflows/publish.yml) that publishes to
Maven Central when a new GitHub release (or pre-release) is created.

The workflow requires the following GitHub organization or repository secrets (already set up):

| Secret                   | Description                                                                           |
|:-------------------------|:--------------------------------------------------------------------------------------|
| `MAVEN_CENTRAL_USERNAME` | Same as `mavenCentralUsername`                                                        |
| `MAVEN_CENTRAL_PASSWORD` | Same as `mavenCentralPassword`                                                        |
| `GPG_KEY_CONTENTS`       | Needs to be exported using the command `gpg --armor --export-secret-keys YOUR_KEY_ID` |
| `SIGNING_PASSWORD`       | Same as `signing.password`                                                            |