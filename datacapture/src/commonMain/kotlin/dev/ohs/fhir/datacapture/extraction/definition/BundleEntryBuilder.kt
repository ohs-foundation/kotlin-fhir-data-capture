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
package dev.ohs.fhir.datacapture.extraction.definition

import co.touchlab.kermit.Logger
import dev.ohs.fhir.datacapture.extraction.DataExtractionException
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.datacapture.extraction.newUuidUrn
import dev.ohs.fhir.datacapture.extraction.tree.FhirElementNode
import dev.ohs.fhir.model.r4.Bundle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

private val json = Json {
  explicitNulls = false
  encodeDefaults = false
}

/**
 * Extracts the `Bundle.entry` for one `definitionExtract` extension, or returns null when the entry
 * cannot be built.
 *
 * [context] is where the extension is declared: the Questionnaire, or one instance of an item.
 * [scopeItems] are the items the resource is built from: the top-level items for a
 * Questionnaire-level extension, the item itself for an item-level one. [description] names the
 * extension in log messages.
 *
 * SDC asks for extraction errors to be logged and for processing to continue, so an entry that
 * cannot be built is logged and left out: an expression fails, a conditional request header has no
 * value, or the resource is not valid. Its `fullUrl` is recorded, see
 * [requireNoReferenceToDroppedEntries]. An [InvalidExtractionInputException] still fails the whole
 * extraction, and an [Error] is not caught.
 */
internal fun extractEntryOrNull(
  definitionExtract: DefinitionExtract,
  context: ExpressionContext,
  scopeItems: List<ItemInstance>,
  description: String,
): Bundle.Entry? {
  val fullUrl =
    skipOnError(description) {
      definitionExtract.fullUrlExpression?.let(context::evaluateToString) ?: newUuidUrn()
    } ?: return null
  val entry =
    skipOnError(description) {
      buildEntryJson(definitionExtract, context, scopeItems, fullUrl)?.let {
        json.decodeFromJsonElement(Bundle.Entry.serializer(), it)
      }
    }
  if (entry == null) {
    context.extraction.droppedFullUrls += fullUrl
  }
  return entry
}

/** Runs [block], or logs its exception and returns null; see [extractEntryOrNull]. */
private inline fun <T> skipOnError(description: String, block: () -> T): T? =
  try {
    block()
  } catch (exception: InvalidExtractionInputException) {
    throw exception
  } catch (exception: Exception) {
    Logger.w("Skipping definition-based extraction for $description.", exception)
    null
  }

/**
 * Builds the `Bundle.entry` JSON for [definitionExtract], or returns null when its request cannot
 * be built, see [buildRequestJson].
 *
 * The resource starts empty, with the type its `definition` canonical names. Then:
 * 1. for a Questionnaire-level extension, the Questionnaire's own `definitionExtractValue`
 *    extensions are written;
 * 2. each item in [scopeItems], and each item below it, writes its answers and its
 *    `definitionExtractValue` extensions into the elements its `item.definition` names, when that
 *    definition is for this canonical. An item below that declares its own `definitionExtract` for
 *    the canonical is left out: it extracts a separate resource;
 * 3. when the canonical is a profile, it is added to `meta.profile`.
 *
 * @throws Exception when the resource cannot be built. [extractEntryOrNull] logs it and skips the
 *   entry.
 */
private fun buildEntryJson(
  definitionExtract: DefinitionExtract,
  context: ExpressionContext,
  scopeItems: List<ItemInstance>,
  fullUrl: String,
): JsonObject? {
  val extraction = context.extraction
  val isQuestionnaireLevel = context.questionnaireItem == null
  val questionnaireExtractValues =
    if (isQuestionnaireLevel) {
      extraction.questionnaire.extension.definitionExtractValues
    } else {
      emptyList()
    }
  val resourceType =
    resolveResourceType(
      definitionCanonical = definitionExtract.definition,
      questionnaireExtractValues = questionnaireExtractValues,
      scopeItems = scopeItems,
      resolveProfileResourceType = extraction.resolveProfileResourceType,
    )
  val resourceNode = FhirElementNode(resourceDescriptor(resourceType))
  val resource =
    ExtractedResource(
      canonical = definitionExtract.definition,
      resourceType = resourceType,
      root = ElementAnchor(path = emptyList(), node = resourceNode),
    )

  applyDefinitionExtractValues(
    extractValues = questionnaireExtractValues,
    resource = resource,
    context = context,
    parentAnchor = resource.root,
    directAnchor = null,
  )
  for (item in scopeItems) {
    // A top-level item may declare its own `definitionExtract` for the canonical. An item-level
    // extension's only scope item is the item that declares it.
    if (isQuestionnaireLevel && item.startsOwnScopeFor(resource.canonical)) continue
    writeItemIntoResource(
      item = item,
      resource = resource,
      extraction = extraction,
      inheritedAllocateIds = context.allocateIds,
      parentAnchor = resource.root,
    )
  }

  addProfileUnlessCoreResource(resourceNode, definitionExtract.definition, resourceType)

  val resourceId = resourceNode.valuesOf(resourceNode.field("id")).singleOrNull()?.asString()
  val request =
    buildRequestJson(definitionExtract, context, resourceType, resourceId) ?: return null
  return buildJsonObject {
    put("fullUrl", JsonPrimitive(fullUrl))
    put("resource", resourceNode.toJsonObject(resourceType))
    put("request", request)
  }
}

/**
 * Builds `Bundle.entry.request`: `PUT Type/id` when the resource has an id, `POST Type` otherwise,
 * plus the conditional headers, from their expressions.
 *
 * Returns null, and logs why, when an `ifNoneMatch`, `ifMatch` or `ifNoneExist` expression has no
 * result: leaving the header out would turn a conditional request into an unconditional one, e.g.
 * an `ifNoneExist` built from an unanswered item would create a duplicate on every submit.
 */
private fun buildRequestJson(
  definitionExtract: DefinitionExtract,
  context: ExpressionContext,
  resourceType: String,
  resourceId: String?,
): JsonObject? {
  val conditions =
    listOf(
        "ifNoneMatch" to definitionExtract.ifNoneMatchExpression,
        "ifMatch" to definitionExtract.ifMatchExpression,
        "ifNoneExist" to definitionExtract.ifNoneExistExpression,
      )
      .mapNotNull { (key, expression) ->
        if (expression == null) return@mapNotNull null
        val condition = context.evaluateToString(expression)
        if (condition == null) {
          Logger.w(
            "Skipping the entry for definition '${definitionExtract.definition}': its $key " +
              "expression '$expression' has no result, so the request cannot be conditional."
          )
          return null
        }
        key to condition
      }
  // SDC: `ifModifiedSince` "evaluates to a date time value - or nothing", so no result only leaves
  // the header out. Unlike the headers above, that cannot create a duplicate. A failed evaluation
  // still throws.
  val ifModifiedSince = definitionExtract.ifModifiedSinceExpression?.let(context::evaluateToInstant)
  return buildJsonObject {
    put("method", JsonPrimitive(if (resourceId == null) "POST" else "PUT"))
    put("url", JsonPrimitive(if (resourceId == null) resourceType else "$resourceType/$resourceId"))
    conditions.forEach { (key, condition) -> put(key, JsonPrimitive(condition)) }
    ifModifiedSince?.let { put("ifModifiedSince", JsonPrimitive(it)) }
  }
}

/**
 * Fails the extraction when one of [entries] refers to the `fullUrl` of a resource that could not
 * be built. Such a transaction Bundle would be rejected, or leave a resource without the one it
 * depends on, so logging and continuing is not an option here.
 *
 * @throws DataExtractionException if there is such a reference
 */
internal fun requireNoReferenceToDroppedEntries(
  droppedFullUrls: List<String>,
  entries: List<Bundle.Entry>,
) {
  if (droppedFullUrls.isEmpty() || entries.isEmpty()) return
  val extracted = entries.joinToString { json.encodeToString(Bundle.Entry.serializer(), it) }
  val referenced = droppedFullUrls.filter { JsonPrimitive(it).toString() in extracted }
  if (referenced.isNotEmpty()) {
    throw DataExtractionException(
      "Extracted resources refer to ${referenced.joinToString()}, but the resource with that " +
        "fullUrl could not be built. See the logged warnings."
    )
  }
}

private fun JsonElement.asString(): String? =
  (this as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
