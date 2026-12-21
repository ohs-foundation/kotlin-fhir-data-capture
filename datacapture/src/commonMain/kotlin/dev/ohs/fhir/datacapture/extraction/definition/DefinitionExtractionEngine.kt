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
import dev.ohs.fhir.datacapture.extensions.hasDefinitionExtractRecursively
import dev.ohs.fhir.datacapture.extraction.ExtractionOutcome
import dev.ohs.fhir.datacapture.extraction.allocateIds
import dev.ohs.fhir.datacapture.extraction.requireMatchingQuestionnaire
import dev.ohs.fhir.model.r4.Bundle
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse

internal const val EXTENSION_DEFINITION_EXTRACT_URL: String =
  "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtract"

internal const val EXTENSION_DEFINITION_EXTRACT_VALUE_URL: String =
  "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-definitionExtractValue"

/**
 * Extracts FHIR resources from a [QuestionnaireResponse] with SDC definition-based extraction: one
 * resource per `definitionExtract` (per item instance with answers), with answers written into the
 * elements their `item.definition` names and `definitionExtractValue`s written as fixed or
 * calculated values.
 *
 * Reference: https://hl7.org/fhir/uv/sdc/STU4/extraction.html#definition-extract
 */
object DefinitionExtractionEngine {
  /** True when [questionnaire] declares a `definitionExtract` at its root or on any item. */
  fun canExtract(questionnaire: Questionnaire): Boolean =
    questionnaire.extension.any { it.url == EXTENSION_DEFINITION_EXTRACT_URL } ||
      questionnaire.item.any { it.hasDefinitionExtractRecursively() }

  /**
   * Extracts resources from [questionnaireResponse] as a transaction `Bundle`. For a profile
   * canonical, the resource type is read from the element ids that write into it, else from
   * [resolveProfileResourceType].
   *
   * @throws dev.ohs.fhir.datacapture.extraction.DataExtractionException if the input is invalid for
   *   extraction, e.g. several answers for a single-value element or a response for another
   *   Questionnaire, or an extracted resource refers to one that could not be built. Other errors
   *   are logged and leave out only the affected part.
   */
  fun extract(
    questionnaire: Questionnaire,
    questionnaireResponse: QuestionnaireResponse,
    resolveProfileResourceType: ((String) -> String?)? = null,
  ): Bundle =
    extractWithOutcome(questionnaire, questionnaireResponse, resolveProfileResourceType).bundle

  /**
   * Like [extract], and also returns the conditional request headers that were left out, see
   * [ExtractionOutcome].
   *
   * @throws dev.ohs.fhir.datacapture.extraction.DataExtractionException like [extract]
   */
  fun extractWithOutcome(
    questionnaire: Questionnaire,
    questionnaireResponse: QuestionnaireResponse,
    resolveProfileResourceType: ((String) -> String?)? = null,
  ): ExtractionOutcome {
    requireMatchingQuestionnaire(questionnaire, questionnaireResponse)

    val topLevelItems =
      alignQuestionnaireItemsWithResponseItems(questionnaire.item, questionnaireResponse.item)
    val questionnaireAllocateIds = questionnaire.allocateIds()
    val extraction = ExtractionRun(questionnaire, questionnaireResponse, resolveProfileResourceType)
    val questionnaireContext =
      ExpressionContext(
        extraction = extraction,
        base = questionnaireResponse,
        questionnaireItem = null,
        allocateIds = questionnaireAllocateIds,
      )
    val entries =
      questionnaire.definitionExtracts.mapNotNull { definitionExtract ->
        extractEntryOrNull(
          definitionExtract,
          questionnaireContext,
          topLevelItems,
          description = "Questionnaire definition '${definitionExtract.definition}'",
        )
      } + extractItemLevelEntries(topLevelItems, extraction, questionnaireAllocateIds)
    requireNoReferenceToDroppedEntries(extraction.droppedFullUrls, entries)

    if (entries.isEmpty()) {
      Logger.w(
        "Definition-based extraction did not produce any valid bundle entries. Returning an empty transaction bundle."
      )
    }

    return ExtractionOutcome(
      bundle = Bundle(type = Enumeration(value = Bundle.BundleType.Transaction), entry = entries),
      omittedConditions = extraction.omittedConditions.toList(),
    )
  }
}
