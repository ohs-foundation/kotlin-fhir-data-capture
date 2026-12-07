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
import dev.ohs.fhir.datacapture.extensions.isFhirPath
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.Questionnaire

internal val Questionnaire.definitionExtractExtensions: List<DefinitionExtractConfig>
  get() = extension.parseDefinitionExtracts(where = "the Questionnaire root")

internal val Questionnaire.Item.definitionExtractExtensions: List<DefinitionExtractConfig>
  get() = extension.parseDefinitionExtracts(where = "item '${linkId.value.orEmpty()}'")

/**
 * Parses the `definitionExtract` extensions of one item or the root.
 *
 * @throws InvalidExtractionInputException if two are for the same canonical. SDC says the
 *   definition SHALL be unique in the scope it is introduced in; two on one item have no sensible
 *   result. A nested item may still extract the same canonical: its resource is separate and well
 *   defined, so this is more lenient than the spec.
 */
private fun List<Extension>.parseDefinitionExtracts(where: String): List<DefinitionExtractConfig> {
  val configs = parseDirectives(EXTENSION_DEFINITION_EXTRACT_URL, ::parseDefinitionExtract)
  val duplicates = configs.groupBy { it.definition.canonicalUrl }.filterValues { it.size > 1 }.keys
  if (duplicates.isNotEmpty()) {
    throw InvalidExtractionInputException(
      "$where has several definitionExtract extensions for ${duplicates.joinToString()}."
    )
  }
  return configs
}

internal val List<Extension>.definitionExtractValueDefinitions: List<DefinitionExtractValueConfig>
  get() = parseDirectives(EXTENSION_DEFINITION_EXTRACT_VALUE_URL, ::parseDefinitionExtractValue)

/**
 * Parses the extensions with [url] using [parse]. A malformed directive is logged and skipped, so a
 * malformed `definitionExtract` skips only its scope and a malformed `definitionExtractValue` only
 * that value. SDC asks extraction errors to be logged and processing to continue.
 */
private fun <T> List<Extension>.parseDirectives(url: String, parse: (Extension) -> T): List<T> =
  filter { it.url == url }
    .mapNotNull { extension ->
      try {
        parse(extension)
      } catch (exception: IllegalStateException) {
        Logger.w("Skipping malformed $url extension: ${exception.message}", exception)
        null
      }
    }

private fun parseDefinitionExtract(extension: Extension): DefinitionExtractConfig {
  val definition =
    extension.extension.firstOrNull { it.url == "definition" }?.value?.asCanonical()?.value?.value
      ?: error("definitionExtract extension is missing its definition canonical")
  return DefinitionExtractConfig(
    definition = definition,
    fullUrlExpression = extension.extension.findStringValue("fullUrl"),
    ifNoneMatchExpression = extension.extension.findStringValue("ifNoneMatch"),
    ifModifiedSinceExpression = extension.extension.findStringValue("ifModifiedSince"),
    ifMatchExpression = extension.extension.findStringValue("ifMatch"),
    ifNoneExistExpression = extension.extension.findStringValue("ifNoneExist"),
  )
}

private fun parseDefinitionExtractValue(extension: Extension): DefinitionExtractValueConfig {
  val definition =
    extension.extension.firstOrNull { it.url == "definition" }?.value?.asUri()?.value?.value
      ?: error("definitionExtractValue extension is missing its definition uri")
  val expression =
    extension.extension.firstOrNull { it.url == "expression" }?.value?.asExpression()?.value
  check(expression == null || expression.isFhirPath) {
    "definitionExtractValue expression language '${expression?.language?.code}' is not supported; " +
      "only FHIRPath is"
  }
  return DefinitionExtractValueConfig(
    definition = definition,
    expression = expression,
    fixedValue = extension.extension.firstOrNull { it.url == "fixed-value" }?.value,
  )
}

private fun List<Extension>.findStringValue(url: String): String? =
  firstOrNull { it.url == url }?.value?.asString()?.value?.value

/**
 * Parses [rawDefinition] when its canonical is [canonical], else returns null. A definition for
 * another canonical belongs to another resource, or to none (e.g. a DataElement), so it is not
 * parsed and cannot fail the extraction.
 */
internal fun parseDefinitionPathFor(rawDefinition: String, canonical: String): DefinitionPath? =
  rawDefinition
    .takeIf { canonicalMatches(it.substringBefore('#'), canonical) }
    ?.let(::parseDefinitionPath)

/**
 * Parses a `Questionnaire.item.definition` or `definitionExtractValue.definition` value.
 *
 * The part before `#` is the scoped StructureDefinition/profile canonical and the part after `#` is
 * the element id/path that should be populated in the extracted resource.
 *
 * @throws InvalidExtractionInputException if there is no `#` or no element id after it. SDC
 *   requires `canonical#elementId`, so the Questionnaire is invalid and the whole extraction fails.
 */
internal fun parseDefinitionPath(rawDefinition: String): DefinitionPath {
  val canonical = rawDefinition.substringBefore("#")
  val elementId = rawDefinition.substringAfter("#", missingDelimiterValue = "")
  if (elementId.isBlank()) {
    throw InvalidExtractionInputException(
      "Definition '$rawDefinition' must be '<canonical>#<element id>', but has no element id after '#'."
    )
  }
  val resourceType = elementId.substringBefore(".")
  val segments =
    elementId.substringAfter(".", missingDelimiterValue = "").split('.').filter { it.isNotBlank() }
  return DefinitionPath(
    canonical = canonical,
    resourceType = resourceType,
    pathSegments = segments.map(::normalizeDefinitionSegment),
    extensionSlice =
      segments.firstOrNull { it.startsWith("extension:") || it.startsWith("modifierExtension:") },
  )
}

/**
 * Maps one segment of a StructureDefinition element id to the JSON field name it is written to.
 * - A type slice on a choice element selects that type: `value[x]:valueQuantity` and
 *   `value[x]:quantity` both become `valueQuantity`.
 * - Any other slice name is dropped: `identifier:mrn` becomes `identifier`. Slice constraints such
 *   as fixed values come from the profile, which this extractor does not read. Extension slices
 *   (`extension:birthPlace`) are therefore unsupported: the extension url is not known, so their
 *   items and values are skipped, see [DefinitionPath.extensionSlice].
 * - A bare choice element loses its `[x]`: `value[x]` becomes `value`, and the concrete type is
 *   picked later from the value being written.
 */
private fun normalizeDefinitionSegment(segment: String): String =
  when {
    segment.contains("[x]:") -> {
      val baseName = segment.substringBefore("[x]")
      val typeSlice = segment.substringAfter(':')
      if (typeSlice.startsWith(baseName)) {
        typeSlice
      } else {
        baseName + typeSlice.replaceFirstChar { it.uppercase() }
      }
    }

    segment.contains(":") -> segment.substringBefore(":")

    else -> segment.replace("[x]", "")
  }

/** The URL of this canonical reference, without its `|version` suffix. */
internal val String.canonicalUrl: String
  get() = substringBefore('|')

/** The version of this canonical reference (`url|version`), or null when it has none. */
internal val String.canonicalVersion: String?
  get() = substringAfter('|', missingDelimiterValue = "").ifEmpty { null }

/** True when two canonicals refer to the same resource, ignoring their versions. */
internal fun canonicalMatches(left: String, right: String): Boolean =
  left.canonicalUrl == right.canonicalUrl

internal fun computeItemAnchorPath(
  questionnaireItem: Questionnaire.Item,
  fullPath: List<String>,
): List<String> =
  when {
    fullPath.isEmpty() -> emptyList()
    questionnaireItem.isGroup() -> fullPath
    fullPath.size == 1 -> emptyList()
    else -> fullPath.dropLast(1)
  }

internal fun computeValueAnchorPath(fullPath: List<String>): List<String> =
  if (fullPath.size <= 1) emptyList() else fullPath.dropLast(1)

internal fun List<String>.startsWithPath(prefix: List<String>): Boolean =
  size >= prefix.size && take(prefix.size) == prefix
