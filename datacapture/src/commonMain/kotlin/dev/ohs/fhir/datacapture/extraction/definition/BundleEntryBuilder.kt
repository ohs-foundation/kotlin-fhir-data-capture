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
import dev.ohs.fhir.datacapture.extensions.generateAllocatedFullUrl
import dev.ohs.fhir.datacapture.extraction.DataExtractionException
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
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
 * Executes one `definitionExtract` scope and returns the `Bundle.entry` JSON for that scope.
 *
 * This is the spec's "initiate resource extraction" step. It creates the stub resource identified
 * by the `definitionExtract.definition`, applies any root/item `definitionExtractValue` directives
 * in scope, walks descendant items whose `Questionnaire.item.definition` canonical matches the
 * scoped canonical, and then assembles request metadata such as `fullUrl`, `method`, and
 * conditional headers. [scope] is the Questionnaire root (no item) or the item declaring the
 * `definitionExtract`, and [scopePairs] the pairs it covers.
 */
internal fun extractBundleEntryForDefinitionScope(
  definitionExtract: DefinitionExtractConfig,
  scope: ExpressionScope,
  scopePairs: List<QuestionnaireItemResponsePair>,
): JsonObject {
  val inputs = scope.inputs
  val isRootScope = scope.questionnaireItem == null
  val rootDirectives =
    if (isRootScope) {
      inputs.questionnaire.extension.definitionExtractValueDefinitions
    } else {
      emptyList()
    }
  val resourceType =
    inferResourceType(
      definitionCanonical = definitionExtract.definition,
      rootDirectives = rootDirectives,
      scopePairs = scopePairs,
      resolveProfileResourceType = inputs.resolveProfileResourceType,
    )
  val rootDescriptor = resourceDescriptor(resourceType)
  val resourceNode = FhirElementNode(rootDescriptor)
  val resource =
    ScopeResource(
      canonical = definitionExtract.definition,
      resourceType = resourceType,
      root = AnchorContext(path = emptyList(), node = resourceNode),
    )

  applyDefinitionExtractValueDirectives(
    directives = rootDirectives,
    resource = resource,
    scope = scope,
    parentAnchor = resource.root,
    directAnchor = null,
  )
  for (pair in scopePairs) {
    // At the Questionnaire root the scope pairs are the top-level items, which may start their own
    // scope. For an item-level scope the single pair is the scope item itself.
    if (isRootScope && pair.startsOwnScopeFor(resource.canonical)) continue
    applyQuestionnairePairToDefinitionScope(
      pair = pair,
      resource = resource,
      inputs = inputs,
      inheritedAllocateIds = scope.allocateIds,
      parentAnchor = resource.root,
    )
  }

  addProfileIfNeeded(resourceNode, definitionExtract.definition, resourceType)

  val resourceId = resourceNode.valuesOf(resourceNode.field("id")).singleOrNull()?.asString()
  return buildJsonObject {
    put(
      "fullUrl",
      JsonPrimitive(
        definitionExtract.fullUrlExpression?.let(scope::evaluateToString)
          ?: generateAllocatedFullUrl()
      ),
    )
    put("resource", resourceNode.toJsonObject(resourceType))
    put("request", buildRequestJson(definitionExtract, scope, resourceType, resourceId))
  }
}

/**
 * Builds `Bundle.entry.request`: `PUT Type/id` when the resource has an id, `POST Type` otherwise,
 * plus the conditional headers, from their expressions.
 *
 * @throws IllegalStateException if an `ifNoneMatch`, `ifMatch` or `ifNoneExist` expression has no
 *   result, which skips the entry.
 */
private fun buildRequestJson(
  definitionExtract: DefinitionExtractConfig,
  scope: ExpressionScope,
  resourceType: String,
  resourceId: String?,
): JsonObject = buildJsonObject {
  put("method", JsonPrimitive(if (resourceId == null) "POST" else "PUT"))
  put("url", JsonPrimitive(if (resourceId == null) resourceType else "$resourceType/$resourceId"))
  listOf(
      "ifNoneMatch" to definitionExtract.ifNoneMatchExpression,
      "ifMatch" to definitionExtract.ifMatchExpression,
      "ifNoneExist" to definitionExtract.ifNoneExistExpression,
    )
    .forEach { (key, expression) ->
      if (expression == null) return@forEach
      // Leaving the condition out would turn a conditional request into an unconditional one, e.g.
      // an `ifNoneExist` built from an unanswered item would create a duplicate on every submit.
      val condition =
        checkNotNull(scope.evaluateToString(expression)) {
          "The $key expression '$expression' has no result, so the request cannot be conditional."
        }
      put(key, JsonPrimitive(condition))
    }
  // SDC: `ifModifiedSince` "evaluates to a date time value - or nothing".
  definitionExtract.ifModifiedSinceExpression?.let(scope::evaluateToInstant)?.let {
    put("ifModifiedSince", JsonPrimitive(it))
  }
}

/**
 * Extracts the entry of one `definitionExtract` scope, see [extractBundleEntryForDefinitionScope],
 * or returns null when it cannot be built. The `fullUrl` of such a dropped entry is recorded, see
 * [requireNoReferenceToDroppedEntries].
 */
internal fun extractEntryOrNull(
  definitionExtract: DefinitionExtractConfig,
  scope: ExpressionScope,
  scopePairs: List<QuestionnaireItemResponsePair>,
  scopeDescription: String,
): Bundle.Entry? {
  val entry =
    materializeValidEntryOrNull(scopeDescription) {
      extractBundleEntryForDefinitionScope(definitionExtract, scope, scopePairs)
    }
  if (entry == null) {
    val fullUrl =
      try {
        definitionExtract.fullUrlExpression?.let(scope::evaluateToString)
      } catch (exception: Exception) {
        null
      }
    fullUrl?.let { scope.inputs.droppedFullUrls += it }
  }
  return entry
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

/**
 * Decodes an extracted entry, or returns null if it does not materialize as a valid `Bundle.entry`.
 *
 * The SDC guide says extraction errors should be logged and processing should continue as though
 * the failed query or directive produced no data. This helper keeps that behavior localized to one
 * resource scope instead of failing the whole extraction transaction. An
 * [InvalidExtractionInputException] still fails the whole extraction, and an [Error] (e.g.
 * OutOfMemoryError) is not caught.
 */
internal inline fun materializeValidEntryOrNull(
  scopeDescription: String,
  block: () -> JsonObject,
): Bundle.Entry? =
  try {
    json.decodeFromJsonElement(Bundle.Entry.serializer(), block())
  } catch (exception: InvalidExtractionInputException) {
    throw exception
  } catch (exception: Exception) {
    Logger.w(
      "Skipping definition-based extraction for $scopeDescription because it could not be fully materialized.",
      exception,
    )
    null
  }

private fun JsonElement.asString(): String? =
  (this as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
