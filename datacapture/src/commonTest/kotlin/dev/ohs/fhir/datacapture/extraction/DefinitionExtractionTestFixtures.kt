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

import dev.ohs.fhir.datacapture.extraction.definition.DefinitionExtractionEngine
import dev.ohs.fhir.model.r4.Bundle
import dev.ohs.fhir.model.r4.HumanName
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import dev.ohs.fhir.model.r4.Resource
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

// Fixtures for the definition-based extraction tests. Builders return JSON fragments; arguments
// named `items` or `extensions` take comma-separated JSON objects.

internal const val CORE_STRUCTURE_DEFINITION = "http://hl7.org/fhir/StructureDefinition"
internal const val CORE_PATIENT = "$CORE_STRUCTURE_DEFINITION/Patient"
internal const val CORE_OBSERVATION = "$CORE_STRUCTURE_DEFINITION/Observation"
internal const val CORE_CONDITION = "$CORE_STRUCTURE_DEFINITION/Condition"
internal const val MY_PATIENT_PROFILE = "https://ohs.dev/fhir/StructureDefinition/MyPatient"
internal const val QUESTIONNAIRE_URL = "https://ohs.dev/fhir/Questionnaire/q"

private const val SDC = "http://hl7.org/fhir/uv/sdc/StructureDefinition"

private val json = Json {
  explicitNulls = false
  encodeDefaults = false
}

internal fun extract(
  questionnaireJson: String,
  responseJson: String,
  resolveProfileResourceType: ((String) -> String?)? = null,
): Bundle = extractWithOutcome(questionnaireJson, responseJson, resolveProfileResourceType).bundle

internal fun extractWithOutcome(
  questionnaireJson: String,
  responseJson: String,
  resolveProfileResourceType: ((String) -> String?)? = null,
): ExtractionOutcome =
  DefinitionExtractionEngine.extractWithOutcome(
    questionnaire = json.decodeFromString<Questionnaire>(questionnaireJson),
    questionnaireResponse = json.decodeFromString<QuestionnaireResponse>(responseJson),
    resolveProfileResourceType = resolveProfileResourceType,
  )

/** A Questionnaire at [url] with root [extensions] and top-level [items]. */
internal fun questionnaireJson(
  items: String,
  extensions: String = "",
  version: String? = null,
  url: String? = QUESTIONNAIRE_URL,
  id: String? = null,
): String =
  """
  {
    "resourceType": "Questionnaire",
    ${id?.let { "\"id\": \"$it\"," }.orEmpty()}
    ${url?.let { "\"url\": \"$it\"," }.orEmpty()}
    ${version?.let { "\"version\": \"$it\"," }.orEmpty()}
    "status": "active",
    "extension": [ $extensions ],
    "item": [ $items ]
  }
  """

/** A QuestionnaireResponse for [questionnaire] with top-level [items]. */
internal fun responseJson(
  items: String,
  questionnaire: String = QUESTIONNAIRE_URL,
  id: String? = null,
): String =
  """
  {
    "resourceType": "QuestionnaireResponse",
    ${id?.let { "\"id\": \"$it\"," }.orEmpty()}
    "questionnaire": "$questionnaire",
    "status": "completed",
    "item": [ $items ]
  }
  """

/** `item.definition` for the core StructureDefinition element [elementId], e.g. `Patient.name`. */
internal fun core(elementId: String): String =
  "$CORE_STRUCTURE_DEFINITION/${elementId.substringBefore('.')}#$elementId"

internal fun group(
  linkId: String,
  items: String,
  extensions: String = "",
  definition: String? = null,
  repeats: Boolean = false,
): String = item(linkId, "group", definition, repeats, extensions, items)

internal fun question(
  linkId: String,
  type: String = "string",
  definition: String? = null,
  repeats: Boolean = false,
  extensions: String = "",
  items: String = "",
): String = item(linkId, type, definition, repeats, extensions, items)

private fun item(
  linkId: String,
  type: String,
  definition: String?,
  repeats: Boolean,
  extensions: String,
  items: String,
): String =
  listOfNotNull(
      "\"linkId\": \"$linkId\"",
      "\"type\": \"$type\"",
      definition?.let { "\"definition\": \"$it\"" },
      "\"repeats\": true".takeIf { repeats },
      "\"extension\": [ $extensions ]".takeIf { extensions.isNotBlank() },
      "\"item\": [ $items ]".takeIf { items.isNotBlank() },
    )
    .joinToString(prefix = "{ ", separator = ", ", postfix = " }")

/** A `patient` group extracting a core Patient, with extra group [extensions]. */
internal fun patientGroup(items: String = familyQuestion(), extensions: String = ""): String =
  group(
    "patient",
    items,
    extensions = listOf(definitionExtract(CORE_PATIENT), extensions).joinNotBlank(),
  )

internal fun familyQuestion(linkId: String = "family"): String =
  question(linkId, definition = core("Patient.name.family"))

/** A group extracting an Observation with a fixed status and code text, plus [items]. */
internal fun observationGroup(linkId: String, items: String, extensions: String = ""): String =
  group(
    linkId,
    items,
    extensions =
      listOf(
          definitionExtract(CORE_OBSERVATION),
          definitionExtractValue(core("Observation.status"), "'final'"),
          definitionExtractValue(core("Observation.code.text"), "'$linkId'"),
          extensions,
        )
        .joinNotBlank(),
  )

/** A `definitionExtract` for [canonical]; [expressions] are `fullUrl`, `ifMatch`, ... by name. */
internal fun definitionExtract(
  canonical: String,
  vararg expressions: Pair<String, String>,
): String =
  extension(
    "sdc-questionnaire-definitionExtract",
    listOf("""{ "url": "definition", "valueCanonical": "$canonical" }""") +
      expressions.map { (name, expression) ->
        """{ "url": "$name", "valueString": ${jsonString(expression)} }"""
      },
  )

internal fun definitionExtractValue(
  definition: String,
  expression: String,
  language: String = "text/fhirpath",
): String =
  extension(
    "sdc-questionnaire-definitionExtractValue",
    listOf(
      """{ "url": "definition", "valueUri": "$definition" }""",
      """
      {
        "url": "expression",
        "valueExpression": { "language": "$language", "expression": ${jsonString(expression)} }
      }
      """,
    ),
  )

/** A `definitionExtractValue` with a fixed value, e.g. [valueJson] `"valueCode": "final"`. */
internal fun fixedDefinitionExtractValue(definition: String, valueJson: String): String =
  extension(
    "sdc-questionnaire-definitionExtractValue",
    listOf(
      """{ "url": "definition", "valueUri": "$definition" }""",
      """{ "url": "fixed-value", $valueJson }""",
    ),
  )

internal fun extractAllocateId(variableName: String): String =
  """{ "url": "$SDC/sdc-questionnaire-extractAllocateId", "valueString": "$variableName" }"""

private fun extension(name: String, subExtensions: List<String>): String =
  """{ "url": "$SDC/$name", "extension": [ ${subExtensions.joinToString()} ] }"""

/** A response item with one answer per [values], e.g. `"valueString": "Doe"`. */
internal fun answered(linkId: String, vararg values: String): String =
  """{ "linkId": "$linkId", "answer": [ ${values.joinToString { "{ $it }" }} ] }"""

/** A response item with one answer [value] holding the nested [items]. */
internal fun answeredWithItems(linkId: String, value: String, vararg items: String): String =
  """{ "linkId": "$linkId", "answer": [ { $value, "item": [ ${items.joinToString()} ] } ] }"""

internal fun responseGroup(linkId: String, vararg items: String): String =
  """{ "linkId": "$linkId", "item": [ ${items.joinToString()} ] }"""

internal fun string(value: String): String = "\"valueString\": \"$value\""

private fun jsonString(value: String): String = JsonPrimitive(value).toString()

private fun List<String>.joinNotBlank(): String = filter { it.isNotBlank() }.joinToString()

internal inline fun <reified T : Resource> Bundle.resources(): List<T> =
  entry.mapNotNull { it.resource as? T }

internal inline fun <reified T : Resource> Bundle.entriesOf(): List<Bundle.Entry> =
  entry.filter { it.resource is T }

internal inline fun <reified T : Resource> Bundle.singleResource(): T = entry.single().resource as T

internal val Bundle.Entry.fullUrlValue: String
  get() = fullUrl?.value.orEmpty()

internal val List<HumanName>.families: List<String?>
  get() = map { it.family?.value }

internal fun assertUrnUuid(value: String) {
  assertTrue(
    Regex("^urn:uuid:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$").matches(value),
    "Expected a urn:uuid fullUrl but was '$value'",
  )
}
