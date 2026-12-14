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
import dev.ohs.fhir.datacapture.extensions.hasDefinitionExtractRecursively
import dev.ohs.fhir.datacapture.extraction.ExtractionOutcome
import dev.ohs.fhir.datacapture.extraction.newUuidUrn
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
 * Extracts FHIR resources from a [QuestionnaireResponse] with SDC definition-based extraction.
 *
 * Each `definitionExtract` extension, on the Questionnaire or on an item, extracts one resource of
 * the resource type or profile its `definition` canonical names: one per instance of the item that
 * has answers for it. Items whose `definition` is `<canonical>#<element id>` write their answers
 * into that element, and `definitionExtractValue` extensions write fixed or calculated values. The
 * resources are returned as the entries of a transaction `Bundle`.
 *
 * Reference: https://hl7.org/fhir/uv/sdc/STU4/extraction.html#definition-extract
 */
object DefinitionExtractionEngine {
  /** True when [questionnaire] declares a `definitionExtract` at its root or on any item. */
  fun canExtract(questionnaire: Questionnaire): Boolean =
    questionnaire.extension.any { it.url == EXTENSION_DEFINITION_EXTRACT_URL } ||
      questionnaire.item.any { it.hasDefinitionExtractRecursively() }

  /**
   * Extracts resources from [questionnaireResponse] using SDC definition-based rules.
   *
   * A `definitionExtract` canonical may name a profile rather than a core resource type. The
   * resource type is then read from the element ids of the definitions that write into it, e.g.
   * `Observation` for `<profile>#Observation.value[x]`. When there are none, pass
   * [resolveProfileResourceType] to map the profile canonical to its resource type.
   *
   * @throws dev.ohs.fhir.datacapture.extraction.DataExtractionException if the Questionnaire or
   *   QuestionnaireResponse is invalid for extraction, e.g. several answers for a single-value
   *   element, or a QuestionnaireResponse for another Questionnaire (by canonical URL and version,
   *   or by `Questionnaire/{id}`), or if a resource that could not be built is referred to by
   *   another extracted resource. Other extraction errors are logged and skip only the affected
   *   resource, item or value.
   */
  fun extract(
    questionnaire: Questionnaire,
    questionnaireResponse: QuestionnaireResponse,
    resolveProfileResourceType: ((String) -> String?)? = null,
  ): Bundle =
    extractWithOutcome(questionnaire, questionnaireResponse, resolveProfileResourceType).bundle

  /**
   * Extracts resources like [extract], and also returns the conditional request headers that were
   * left out of the entries because their expressions have no value or fail to evaluate. Check them
   * before submitting the Bundle when an unconditional request is not acceptable, see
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
    val questionnaireAllocateIds =
      questionnaire.allocateIdVariableNames.associateWith { newUuidUrn() }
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
      omittedConditions = extraction.omittedConditions,
    )
  }
}
