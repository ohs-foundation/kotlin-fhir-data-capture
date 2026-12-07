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
 * [questionnaire].
 *
 * @throws InvalidExtractionInputException if [questionnaireMismatchOrNull] finds a mismatch.
 */
internal fun requireMatchingQuestionnaire(
  questionnaire: Questionnaire,
  questionnaireResponse: QuestionnaireResponse,
) {
  questionnaireMismatchOrNull(questionnaire, questionnaireResponse)?.let {
    throw InvalidExtractionInputException(it)
  }
}

/**
 * Null when [questionnaireResponse] is for [questionnaire], else a message describing the mismatch.
 *
 * A response without a `questionnaire` is for any Questionnaire. Otherwise it must refer to the
 * Questionnaire by its canonical URL, optionally with a `|version` that matches when both state
 * one, or by its id with a relative reference (`Questionnaire/123`).
 *
 * An absolute URL is only ever compared with the Questionnaire's canonical URL when it has one:
 * `https://server/fhir/Questionnaire/123` cannot be told apart from another Questionnaire's
 * canonical URL, so it is matched by id only for a Questionnaire without a URL. A reference that
 * cannot be compared, because the Questionnaire has no id, or neither a URL nor an id, is accepted.
 */
internal fun questionnaireMismatchOrNull(
  questionnaire: Questionnaire,
  questionnaireResponse: QuestionnaireResponse,
): String? {
  val responseCanonical = questionnaireResponse.questionnaire?.value ?: return null
  val questionnaireUrl = questionnaire.url?.value
  val questionnaireId = questionnaire.id
  // SDC recommends a versioned `QuestionnaireResponse.questionnaire` (`url|version`). Compare the
  // URLs without version, and the versions only when both sides state one.
  val responseVersion = responseCanonical.canonicalVersion
  val questionnaireVersion = questionnaire.version?.value
  val versionMatches =
    responseVersion == null ||
      questionnaireVersion == null ||
      responseVersion == questionnaireVersion
  val responseUrl = responseCanonical.canonicalUrl
  val responseQuestionnaireId = responseUrl.questionnaireReferenceId
  val isRelativeReference = responseUrl.startsWith("Questionnaire/")
  val urlMatches =
    when {
      questionnaireUrl != null && canonicalMatches(responseCanonical, questionnaireUrl) -> true

      // A relative reference names an id; without one on the Questionnaire it cannot be compared.
      isRelativeReference -> questionnaireId == null || responseQuestionnaireId == questionnaireId

      // An absolute URL that is not the Questionnaire's canonical URL.
      questionnaireUrl != null -> false

      responseQuestionnaireId != null && questionnaireId != null ->
        responseQuestionnaireId == questionnaireId

      // An absolute URL can be compared unless the Questionnaire has neither a URL nor an id.
      else -> questionnaireId == null
    }
  if (urlMatches && versionMatches) {
    return null
  }
  val described =
    questionnaireUrl?.let { url -> questionnaireVersion?.let { "$url|$it" } ?: url }
      ?: questionnaireId?.let { "Questionnaire/$it" }
      ?: "(no url or id)"
  return "Mismatching Questionnaire $described and QuestionnaireResponse " +
    "(for Questionnaire $responseCanonical)."
}

/** The id in a `Questionnaire/{id}` reference, relative or absolute; null for any other value. */
private val String.questionnaireReferenceId: String?
  get() =
    substringBefore("/_history/")
      .split('/')
      .takeIf { it.size >= 2 && it[it.size - 2] == "Questionnaire" }
      ?.last()
      ?.takeIf { it.isNotEmpty() }
