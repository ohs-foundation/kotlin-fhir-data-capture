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

import dev.ohs.fhir.model.r4.Meta
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.JsonPrimitive

private const val CORE_STRUCTURE_DEFINITION_BASE = "http://hl7.org/fhir/StructureDefinition/"

/**
 * The resource type extracted for [definitionCanonical]: the core resource type it names, else the
 * single resource type that the scope's `item.definition` and `definitionExtractValue` paths
 * ([rootDirectives] and those under [scopePairs]) use for it, else [resolveProfileResourceType].
 */
internal fun inferResourceType(
  definitionCanonical: String,
  rootDirectives: List<DefinitionExtractValueConfig>,
  scopePairs: List<QuestionnaireItemResponsePair>,
  resolveProfileResourceType: ((String) -> String?)?,
): String {
  val coreCandidate = definitionCanonical.canonicalUrl.substringAfterLast("/")
  if (isSupportedResourceType(coreCandidate)) {
    return coreCandidate
  }

  val hintedResourceTypes =
    (rootDirectives.asSequence().map { it.definition } +
        scopePairs.asSequence().flatMap { it.resourceTypeHintsRecursively(definitionCanonical) })
      .filter { definitionPath -> canonicalMatches(definitionPath.canonical, definitionCanonical) }
      .map(DefinitionPath::resourceType)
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

private fun QuestionnaireItemResponsePair.resourceTypeHintsRecursively(
  canonical: String
): Sequence<DefinitionPath> = sequence {
  definitionPathFor(canonical)?.let { yield(it) }
  yieldAll(definitionExtractValues.map { it.definition })
  scopeInstances.forEach { instance ->
    instance.children.forEach { child -> yieldAll(child.resourceTypeHintsRecursively(canonical)) }
  }
}

internal fun resourceDescriptor(resourceType: String): SerialDescriptor =
  DefinitionExtractResourceRegistry.descriptorFor(resourceType)
    ?: error(
      "Definition-based extraction could not resolve a descriptor for resource type: $resourceType."
    )

private fun isSupportedResourceType(resourceType: String): Boolean =
  resourceType in DefinitionExtractResourceRegistry.supportedResourceTypes

internal fun addProfileIfNeeded(
  resourceNode: MutableJsonObject,
  definitionCanonical: String,
  resourceType: String,
) {
  if (definitionCanonical.canonicalUrl == "$CORE_STRUCTURE_DEFINITION_BASE$resourceType") {
    return
  }
  val metaNode =
    (resourceNode.values["meta"] as? MutableJsonObject)
      ?: MutableJsonObject(Meta.serializer().descriptor).also { resourceNode.values["meta"] = it }
  val profiles =
    (metaNode.values["profile"] as? MutableJsonArray)
      ?: MutableJsonArray().also { metaNode.values["profile"] = it }
  val profile = JsonPrimitive(definitionCanonical)
  // A `definitionExtractValue` may already have written the profile to `meta.profile`.
  if (profiles.values.none { it.toJsonElement() == profile }) {
    profiles.values.add(MutableJsonLiteral(profile))
  }
}
