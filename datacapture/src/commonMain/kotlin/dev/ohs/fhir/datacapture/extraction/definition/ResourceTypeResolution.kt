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

import dev.ohs.fhir.datacapture.extraction.canonicalUrl
import dev.ohs.fhir.datacapture.extraction.tree.FhirElementNode
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.JsonPrimitive

private const val CORE_STRUCTURE_DEFINITION_BASE = "http://hl7.org/fhir/StructureDefinition/"

/**
 * The resource type to extract for [definitionCanonical], in this order:
 * 1. the core resource type the canonical names, e.g. `Patient` for
 *    `http://hl7.org/fhir/StructureDefinition/Patient`;
 * 2. for a profile, the resource type that the element ids of its definitions start with: those of
 *    [questionnaireExtractValues], and the `item.definition` and `definitionExtractValue`
 *    definitions in and below [scopeItems], e.g. `Patient` for `<profile>#Patient.name.family`;
 * 3. what [resolveProfileResourceType] returns for the canonical.
 *
 * @throws IllegalStateException if those definitions name several resource types, or none of the
 *   three gives one
 * @throws IllegalArgumentException if [resolveProfileResourceType] returns a resource type that is
 *   not supported
 */
internal fun resolveResourceType(
  definitionCanonical: String,
  questionnaireExtractValues: List<DefinitionExtractValue>,
  scopeItems: List<ItemInstance>,
  resolveProfileResourceType: ((String) -> String?)?,
): String {
  val coreCandidate = definitionCanonical.canonicalUrl.substringAfterLast("/")
  if (isSupportedResourceType(coreCandidate)) {
    return coreCandidate
  }

  val hintedResourceTypes =
    (questionnaireExtractValues.asSequence().mapNotNull { it.definitionFor(definitionCanonical) } +
        scopeItems.asSequence().flatMap { it.resourceTypeHintsRecursively(definitionCanonical) })
      .map(ParsedDefinition::resourceType)
      .distinct()
      .toList()

  when (hintedResourceTypes.size) {
    1 -> return hintedResourceTypes.single()

    0 -> Unit

    else ->
      error(
        "Conflicting resource type hints ${hintedResourceTypes.joinToString()} were found for definition '$definitionCanonical'."
      )
  }

  resolveProfileResourceType?.invoke(definitionCanonical)?.let { resolvedResourceType ->
    require(isSupportedResourceType(resolvedResourceType)) {
      "Profile resource type resolver returned unsupported resource type '$resolvedResourceType' for definition '$definitionCanonical'."
    }
    return resolvedResourceType
  }

  error(
    "Unable to infer resource type from definition '$definitionCanonical'. Add a matching item.definition or definitionExtractValue.definition hint, or provide a profile resource type resolver."
  )
}

private fun ItemInstance.resourceTypeHintsRecursively(
  canonical: String
): Sequence<ParsedDefinition> = sequence {
  definitionFor(canonical)?.let { yield(it) }
  yieldAll(definitionExtractValues.mapNotNull { it.definitionFor(canonical) })
  answerInstancesOrSelf.forEach { instance ->
    instance.children.forEach { child -> yieldAll(child.resourceTypeHintsRecursively(canonical)) }
  }
}

/**
 * The serial descriptor of [resourceType], which [resolveResourceType] has checked is supported.
 */
internal fun resourceDescriptor(resourceType: String): SerialDescriptor =
  ResourceDescriptors.descriptorFor(resourceType)
    ?: error(
      "Definition-based extraction could not resolve a descriptor for resource type: $resourceType."
    )

private fun isSupportedResourceType(resourceType: String): Boolean =
  resourceType in ResourceDescriptors.supportedResourceTypes

/**
 * Adds [definitionCanonical] to the resource's `meta.profile`, unless it is the core
 * StructureDefinition of [resourceType] or a `definitionExtractValue` already wrote it there.
 */
internal fun addProfileUnlessCoreResource(
  resourceNode: FhirElementNode,
  definitionCanonical: String,
  resourceType: String,
) {
  if (definitionCanonical.canonicalUrl == "$CORE_STRUCTURE_DEFINITION_BASE$resourceType") {
    return
  }
  val meta = resourceNode.appendOrGetChild(resourceNode.field("meta"))
  val profiles = meta.field("profile")
  // A `definitionExtractValue` may already have written the profile to `meta.profile`.
  if (JsonPrimitive(definitionCanonical) !in meta.valuesOf(profiles)) {
    meta.write(profiles, listOf(definitionCanonical))
  }
}
