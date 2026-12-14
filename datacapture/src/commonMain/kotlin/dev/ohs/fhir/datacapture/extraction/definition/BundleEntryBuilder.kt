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

import dev.ohs.fhir.datacapture.extraction.DataExtractionException
import dev.ohs.fhir.datacapture.extraction.evaluateFullUrl
import dev.ohs.fhir.datacapture.extraction.toBundleEntry
import dev.ohs.fhir.datacapture.extraction.tree.FhirElementNode
import dev.ohs.fhir.datacapture.fhirpath.FhirPathService
import dev.ohs.fhir.model.r4.Bundle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val json = Json {
  explicitNulls = false
  encodeDefaults = false
}

/**
 * Extracts the `Bundle.entry` for one `definitionExtract` extension, or returns null when its
 * resource cannot be built.
 *
 * [context] is where the extension is declared: the Questionnaire, or one instance of an item.
 * [scopeItems] are the items the resource is built from: the top-level items for a
 * Questionnaire-level extension, the item itself for an item-level one. [description] names the
 * extension in log messages.
 *
 * The entry's `fullUrl` and request follow SDC, see [evaluateFullUrl] and [toBundleEntry]: an
 * expression that fails or has no result only leaves out its property. A resource that cannot be
 * built, e.g. one that is not valid, is logged and left out, see [skipOnError], and its `fullUrl`
 * is recorded, see [requireNoReferenceToDroppedEntries].
 */
internal fun extractEntryOrNull(
  definitionExtract: DefinitionExtract,
  context: ExpressionContext,
  scopeItems: List<ItemInstance>,
  description: String,
): Bundle.Entry? {
  val expressions = definitionExtract.entryExpressions
  val fullUrl = expressions.evaluateFullUrl(context::evaluate, description)
  val entry =
    skipOnError({ "Skipping definition-based extraction for $description." }) {
      val (resourceType, resourceJson) = buildResourceJson(definitionExtract, context, scopeItems)
      expressions.toBundleEntry(
        resource = FhirPathService.jsonToResource(resourceJson, description),
        resourceType = resourceType,
        fullUrl = fullUrl,
        evaluate = context::evaluate,
        path = description,
        onOmittedCondition = context.extraction.omittedConditions::add,
      )
    }
  if (entry == null) {
    context.extraction.droppedFullUrls += fullUrl
  }
  return entry
}

/**
 * Builds the resource for [definitionExtract], as its resource type and its JSON.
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
private fun buildResourceJson(
  definitionExtract: DefinitionExtract,
  context: ExpressionContext,
  scopeItems: List<ItemInstance>,
): Pair<String, JsonObject> {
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
  return resourceType to resourceNode.toJsonObject(resourceType)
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
