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

### Signature pad

Shows a pad to draw a signature on and stores the drawing as an `Attachment` answer.

**Artifact:** `fhir-data-capture-contrib-widgets`

**Matcher:** `SignatureItemViewFactoryMatcher`

**Questionnaire item:** an `attachment` item with the `signature` item control code from Aidbox.
Without the matcher, the item shows the file picker.

```json
{
  "linkId": "signature",
  "type": "attachment",
  "text": "Signature of the patient",
  "required": true,
  "extension": [
    {
      "url": "http://hl7.org/fhir/StructureDefinition/questionnaire-itemControl",
      "valueCodeableConcept": {
        "coding": [
          {
            "system": "http://aidbox.io/questionnaire-itemControl",
            "code": "signature"
          }
        ]
      }
    }
  ]
}
```

- The answer has the drawing as a PNG image in `data`, `image/png` as the `contentType`, `Signature`
  as the `title`, and the time it was saved as `creation`.
- The answer is saved each time the finger lifts. Done only locks the pad, and a saved signature
  opens locked.
- `required` and `readOnly` work as for other items. The `mimeType` and `maxSize` extensions have no
  effect.
- Do not set `repeats`. The pad keeps one signature, and saving it replaces all answers to the item.
- The pad does not record who signed, and it does not support the `questionnaire-signatureRequired`
  extension.

**Platform notes:** no permissions or setup needed.

- **Android**: the back gesture is turned off on the pad while it can be drawn on.
