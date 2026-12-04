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
import dev.ohs.fhir.datacapture.extensions.allocateIdVariableNames
import dev.ohs.fhir.datacapture.extensions.generateAllocatedFullUrl
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.model.r4.Bundle
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse

internal const val EXTENSION_DEFINITION_EXTRACT_URL: String =
  "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract"

internal const val EXTENSION_DEFINITION_EXTRACT_VALUE_URL: String =
  "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue"

/**
 * Implements the SDC definition-based extraction workflow for completed [QuestionnaireResponse]s.
 *
 * The SDC "Form Data Extraction" guide describes this approach as:
 * - locating each `definitionExtract` scope that initiates a resource
 * - creating a stub resource for that scope
 * - walking the scoped Questionnaire/QuestionnaireResponse items
 * - populating matching `Questionnaire.item.definition` paths and `definitionExtractValue`
 *   directives that share the same canonical definition
 * - assembling the resulting resource into a transaction `Bundle.entry`
 *
 * Reference: https://build.fhir.org/ig/HL7/sdc/en/extraction.html#definition-extract
 */
object DefinitionExtractionEngine {
  /** True when [questionnaire] declares a `definitionExtract` at its root or on any item. */
  fun canExtract(questionnaire: Questionnaire): Boolean =
    questionnaire.extension.any { it.url == EXTENSION_DEFINITION_EXTRACT_URL } ||
      questionnaire.item.any { it.hasDefinitionExtractRecursively() }

  /**
   * Extracts resources from [questionnaireResponse] using SDC definition-based rules.
   *
   * Some `definitionExtract.definition` canonicals point at custom StructureDefinitions whose last
   * URL segment is the profile id rather than a core FHIR resource type. When local typed
   * `item.definition` or `definitionExtractValue.definition` hints are not present, callers can
   * provide [resolveProfileResourceType] to map that canonical to a supported base resource type
   * such as `Observation`.
   *
   * @throws dev.ohs.fhir.datacapture.extraction.DataExtractionException if the Questionnaire or
   *   QuestionnaireResponse is invalid for extraction, e.g. several answers for a single-value
   *   element, or a QuestionnaireResponse for another Questionnaire (by canonical URL and version,
   *   or by `Questionnaire/{id}`). Other extraction errors are logged and skip only the affected
   *   resource or value.
   */
  fun extractByDefinition(
    questionnaire: Questionnaire,
    questionnaireResponse: QuestionnaireResponse,
    resolveProfileResourceType: ((String) -> String?)? = null,
  ): Bundle {
    requireMatchingQuestionnaire(questionnaire, questionnaireResponse)

    val rootPairs =
      alignQuestionnaireItemsWithResponseItems(questionnaire.item, questionnaireResponse.item)
    val rootAllocateIds =
      questionnaire.allocateIdVariableNames.associateWith { generateAllocatedFullUrl() }
    val inputs = ExtractionInputs(questionnaire, questionnaireResponse, resolveProfileResourceType)
    val rootScope =
      ExpressionScope(
        inputs = inputs,
        base = questionnaireResponse,
        questionnaireItem = null,
        allocateIds = rootAllocateIds,
      )
    val entries =
      questionnaire.definitionExtractExtensions.mapNotNull { definitionExtract ->
        materializeValidEntryOrNull(
          scopeDescription = "Questionnaire definition '${definitionExtract.definition}'"
        ) {
          extractBundleEntryForDefinitionScope(definitionExtract, rootScope, rootPairs)
        }
      } + extractNestedDefinitionScopeEntries(rootPairs, inputs, rootAllocateIds)

    if (entries.isEmpty()) {
      Logger.w(
        "Definition-based extraction did not produce any valid bundle entries. Returning an empty transaction bundle."
      )
    }

    return Bundle(type = Enumeration(value = Bundle.BundleType.Transaction), entry = entries)
  }

  private fun requireMatchingQuestionnaire(
    questionnaire: Questionnaire,
    questionnaireResponse: QuestionnaireResponse,
  ) {
    val responseCanonical = questionnaireResponse.questionnaire?.value ?: return
    val questionnaireUrl = questionnaire.url?.value
    // SDC recommends a versioned `QuestionnaireResponse.questionnaire` (`url|version`). Compare the
    // URLs without version, and the versions only when both sides state one.
    val responseVersion = responseCanonical.canonicalVersion
    val questionnaireVersion = questionnaire.version?.value
    val versionMatches =
      responseVersion == null ||
        questionnaireVersion == null ||
        responseVersion == questionnaireVersion
    // A response may also refer to its Questionnaire by id (`Questionnaire/123`). An absolute
    // `https://server/fhir/Questionnaire/123` is compared by id only when the Questionnaire has no
    // canonical URL, since it cannot be told apart from another Questionnaire's canonical URL.
    val responseUrl = responseCanonical.canonicalUrl
    val responseQuestionnaireId = responseUrl.questionnaireReferenceId
    val questionnaireId = questionnaire.id
    val urlMatches =
      when {
        questionnaireUrl != null && canonicalMatches(responseCanonical, questionnaireUrl) -> true

        responseQuestionnaireId != null &&
          questionnaireId != null &&
          (questionnaireUrl == null || responseUrl.startsWith("Questionnaire/")) ->
          responseQuestionnaireId == questionnaireId

        // Without a URL or a comparable id there is nothing to tell the two apart by.
        else -> questionnaireUrl == null
      }
    if (!(urlMatches && versionMatches)) {
      throw InvalidExtractionInputException(
        "Mismatching Questionnaire ${questionnaireUrl ?: questionnaire.id} and QuestionnaireResponse " +
          "(for Questionnaire $responseCanonical)"
      )
    }
  }

  /** The id in a `Questionnaire/{id}` reference, relative or absolute; null for any other value. */
  private val String.questionnaireReferenceId: String?
    get() =
      substringBefore("/_history/")
        .split('/')
        .takeIf { it.size >= 2 && it[it.size - 2] == "Questionnaire" }
        ?.last()
        ?.takeIf { it.isNotEmpty() }
}
