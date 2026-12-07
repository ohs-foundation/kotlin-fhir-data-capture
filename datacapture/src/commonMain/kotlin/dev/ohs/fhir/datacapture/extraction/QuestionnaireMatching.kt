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

import dev.ohs.fhir.datacapture.extraction.definition.canonicalMatches
import dev.ohs.fhir.datacapture.extraction.definition.canonicalUrl
import dev.ohs.fhir.datacapture.extraction.definition.canonicalVersion
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse

/**
 * Fails the extraction when [questionnaireResponse] is for a Questionnaire other than
 * [questionnaire]. A response without a `questionnaire` is accepted.
 *
 * @throws InvalidExtractionInputException if `QuestionnaireResponse.questionnaire` does not match
 *   the Questionnaire's canonical URL and version, or its `Questionnaire/{id}`.
 */
internal fun requireMatchingQuestionnaire(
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
