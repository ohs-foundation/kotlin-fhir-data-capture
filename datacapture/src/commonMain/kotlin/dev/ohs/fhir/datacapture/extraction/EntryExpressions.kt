/*
 * Copyright 2026 Open Health Stack Foundation
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.ohs.fhir.datacapture.extraction

import co.touchlab.kermit.Logger
import dev.ohs.fhir.datacapture.extensions.stringValue
import dev.ohs.fhir.datacapture.fhirpath.FhirPathService
import dev.ohs.fhir.model.r4.Bundle
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.Instant
import dev.ohs.fhir.model.r4.Resource
import dev.ohs.fhir.model.r4.String as FhirString
import dev.ohs.fhir.model.r4.Uri

/**
 * The FHIRPath expressions that `templateExtract` and `definitionExtract` share for the
 * `Bundle.entry` of a resource they extract: its `fullUrl` and its conditional request headers.
 */
internal data class EntryExpressions(
  val fullUrl: String? = null,
  val ifNoneMatch: String? = null,
  val ifModifiedSince: String? = null,
  val ifMatch: String? = null,
  val ifNoneExist: String? = null,
)

/** Reads the [EntryExpressions] sub-extensions of a `templateExtract` or `definitionExtract`. */
internal fun Extension.entryExpressions(): EntryExpressions =
  EntryExpressions(
    fullUrl = subExtensionString("fullUrl"),
    ifNoneMatch = subExtensionString("ifNoneMatch"),
    ifModifiedSince = subExtensionString("ifModifiedSince"),
    ifMatch = subExtensionString("ifMatch"),
    ifNoneExist = subExtensionString("ifNoneExist"),
  )

private fun Extension.subExtensionString(url: String): String? =
  extension.firstOrNull { it.url == url }?.stringValue()

/**
 * The entry's `fullUrl`: the result of the `fullUrl` expression, else a new `urn:uuid:`. SDC: "if
 * none is provided, a new uuid will be allocated for the resource".
 *
 * [evaluate] evaluates an expression where the extension is declared. [path] names the extension in
 * log messages.
 */
internal fun EntryExpressions.evaluateFullUrl(
  evaluate: (String) -> List<Any>,
  path: String,
): String = evaluateEntryString(fullUrl, "$path.fullUrl", evaluate) ?: newUuidUrn()

/**
 * Builds the `Bundle.entry` for [resource], of type [resourceType], with [fullUrl] and the request
 * SDC defines: `PUT [resourceType]/[id]` when the resource has an id, `POST [resourceType]`
 * otherwise, and each conditional header that its expression gives a value for.
 *
 * SDC: "If no value is evaluated, then the element is not extracted", so a header whose expression
 * has no result is left out, and the entry is still extracted. An expression that fails, or whose
 * result is not of the header's type, is logged and treated the same way: "the extraction engine
 * SHALL log the error and continue processing the next property". Each `ifMatch`, `ifNoneMatch` and
 * `ifNoneExist` header left out that way is passed to [onOmittedCondition], see
 * [ExtractionOutcome].
 */
internal fun EntryExpressions.toBundleEntry(
  resource: Resource,
  resourceType: String,
  fullUrl: String,
  evaluate: (String) -> List<Any>,
  path: String,
  onOmittedCondition: (OmittedCondition) -> Unit,
): Bundle.Entry {
  fun condition(header: String, expression: String?): FhirString.Builder? {
    if (expression == null) return null
    val value = evaluateEntryString(expression, "$path.$header", evaluate)
    if (value == null) onOmittedCondition(OmittedCondition(fullUrl, header, expression))
    return value?.toFhirString()
  }

  val resourceId = resource.id?.takeIf { it.isNotBlank() }
  val request =
    Bundle.Entry.Request.Builder(
        method =
          Enumeration(
            value = if (resourceId == null) Bundle.HTTPVerb.Post else Bundle.HTTPVerb.Put
          ),
        url =
          Uri.Builder().apply {
            value = if (resourceId == null) resourceType else "$resourceType/$resourceId"
          },
      )
      .apply {
        ifNoneMatch = condition("ifNoneMatch", this@toBundleEntry.ifNoneMatch)
        ifMatch = condition("ifMatch", this@toBundleEntry.ifMatch)
        ifNoneExist = condition("ifNoneExist", this@toBundleEntry.ifNoneExist)
        ifModifiedSince =
          evaluateEntryInstant(
              this@toBundleEntry.ifModifiedSince,
              "$path.ifModifiedSince",
              evaluate,
            )
            ?.toBuilder()
      }
      .build()
  return Bundle.Entry(fullUrl = Uri(value = fullUrl), resource = resource, request = request)
}

/**
 * Evaluates [expression] to the string value of the `Bundle.entry` property at [path]. Null when
 * there is no expression, when it has no result or a blank one, and when it fails or its result is
 * not a string-like value, which is logged.
 */
internal fun evaluateEntryString(
  expression: String?,
  path: String,
  evaluate: (String) -> List<Any>,
): String? =
  expression?.let {
    logAsNoValue(path) { FhirPathService.toStringValue(evaluate(it), path) }
      ?.takeIf { value -> value.isNotBlank() }
  }

/** Like [evaluateEntryString], for an `instant` such as `ifModifiedSince`. */
private fun evaluateEntryInstant(
  expression: String?,
  path: String,
  evaluate: (String) -> List<Any>,
): Instant? =
  expression?.let { logAsNoValue(path) { FhirPathService.toInstantValue(evaluate(it), path) } }

/** Runs [block], or logs its exception and returns null, as if the property had no value. */
private inline fun <T> logAsNoValue(path: String, block: () -> T?): T? =
  try {
    block()
  } catch (exception: Exception) {
    Logger.w("Leaving out '$path' because its expression could not be evaluated.", exception)
    null
  }

private fun String.toFhirString(): FhirString.Builder =
  FhirString.Builder().apply { value = this@toFhirString }
