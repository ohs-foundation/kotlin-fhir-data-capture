# Contrib widgets

Contrib widgets are optional widgets for item control codes outside the HL7 FHIR core and SDC
specifications, which `:datacapture` covers.

## Setup

Add the artifact of each widget you use, with the same version as the core library:

```kotlin
implementation("dev.ohs.fhir:fhir-data-capture:<version>")
implementation("dev.ohs.fhir:<widget artifact>:<version>")
```

Then register its matcher:

```kotlin
Questionnaire(
    questionnaireJson = myQuestionnaireJson,
    matchersProvider = object : QuestionnaireItemViewFactoryMatchersProvider {
        override fun get() = listOf(/* matchers */)
    },
    onSubmit = { getResponse -> /* ... */ },
    onCancel = { /* ... */ },
)
```

## Widgets

<!-- To document a new widget, add a section at the end with the same parts as the ones below. -->

### Barcode

Scans a barcode with the camera and stores the text as a string answer.

**Artifact:** `fhir-data-capture-contrib-barcode`

**Matcher:** `BarcodeItemViewFactoryMatcher`

**Questionnaire item:** a `string` item with the `barcode` item control code.

```json
{
  "linkId": "barcode",
  "type": "string",
  "text": "Scan the barcode",
  "extension": [
    {
      "url": "https://github.com/google/android-fhir/StructureDefinition/questionnaire-itemControl",
      "valueCodeableConcept": {
        "coding": [
          {
            "system": "https://github.com/google/android-fhir/questionnaire-item-control",
            "code": "barcode"
          }
        ]
      }
    }
  ]
}
```

**Platform notes:**

- **Android**: adds the `CAMERA` permission to the app's manifest.
- **iOS**: the app must set `NSCameraUsageDescription` in its `Info.plist`.
- **JVM**: brings in OpenCV's native libraries for every desktop platform, about 400 MB.
- **Web**: browsers without a built-in `BarcodeDetector` download a polyfill from a CDN on the first
  scan. To host it yourself, see `KScanWeb` in the [KScan README](https://github.com/ismai117/KScan).
