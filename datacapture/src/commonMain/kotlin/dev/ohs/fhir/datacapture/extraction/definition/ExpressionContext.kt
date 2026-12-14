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

import dev.ohs.fhir.datacapture.fhirpath.FhirPathService
import dev.ohs.fhir.datacapture.fhirpath.environmentVariableMatcher
import dev.ohs.fhir.datacapture.fhirpath.putExtractionVariables
import dev.ohs.fhir.datacapture.fhirpath.replaceResourceEnvironmentVariable
import dev.ohs.fhir.model.r4.Questionnaire

/**
 * Where the FHIRPath expressions of the Questionnaire or of one item instance are evaluated:
 * against [base], with the Questionnaire, the QuestionnaireResponse, [questionnaireItem] and the
 * `extractAllocateId` variables in scope. Per the spec, `$extract` expressions only have access to
 * those.
 *
 * Relative paths such as `item.where(...)` resolve against [base]. `%resource` must still be the
 * whole QuestionnaireResponse, but the FHIRPath engine binds it to the evaluation root, so it is
 * rewritten to a variable that holds the QuestionnaireResponse.
 */
internal class ExpressionContext(
  val extraction: ExtractionRun,
  val base: Any,
  /** The item the expressions are declared on; null for the Questionnaire. */
  val questionnaireItem: Questionnaire.Item?,
  val allocateIds: Map<String, String>,
  /**
   * For a repeating question that declares `extractAllocateId`, each answer's variables. The item
   * is evaluated once for all its answers, so its expressions see every answer's id.
   */
  val answerAllocateIds: List<Map<String, String>> = emptyList(),
) {
  private val answerIdMatchers: List<(String) -> Boolean> by lazy {
    answerAllocateIds.flatMap { it.keys }.distinct().map(::environmentVariableMatcher)
  }

  /**
   * Evaluates [expression]. An expression that fails to evaluate is logged and yields nothing.
   *
   * An expression that uses a per-answer `extractAllocateId` variable is evaluated once per answer,
   * with that answer's id, and the results are concatenated: `%id` yields every answer's id. The
   * FHIRPath engine (fhir-path 1.0.0-beta06) binds a list variable as a single item instead of a
   * collection, so the ids cannot be passed as one collection-valued variable.
   */
  fun evaluate(expression: String): List<Any> = evaluateWith(FhirPathService::evaluate, expression)

  /** Evaluates [expression] like [evaluate], but throws when it fails to evaluate. */
  private fun evaluateOrThrow(expression: String): List<Any> =
    evaluateWith(FhirPathService::evaluateOrThrow, expression)

  private fun evaluateWith(
    evaluator: (String, Any, Map<String, Any?>) -> List<Any>,
    expression: String,
  ): List<Any> {
    val rewritten = expression.replaceResourceEnvironmentVariable()
    fun evaluate(allocateIds: Map<String, String>): List<Any> {
      val variables = buildMap {
        putExtractionVariables(
          extraction.questionnaire,
          extraction.questionnaireResponse,
          questionnaireItem,
        )
        putAll(allocateIds)
      }
      return evaluator(rewritten, base, variables)
    }
    return if (answerIdMatchers.any { it(expression) }) {
      answerAllocateIds.flatMap { evaluate(allocateIds + it) }
    } else {
      evaluate(allocateIds)
    }
  }

  /**
   * Evaluates [expression] to the singular string required by `Bundle.entry` metadata such as
   * `fullUrl` and `ifNoneExist`. Null when it evaluates to nothing or to a blank string.
   *
   * Unlike [evaluate], an expression that fails to evaluate throws, so its entry is skipped:
   * leaving out a failed `ifNoneExist` or `ifMatch` would turn a conditional request into an
   * unconditional one, and replacing a failed `fullUrl` would break the references to it.
   */
  fun evaluateToString(expression: String): String? =
    FhirPathService.toStringValue(
        values = evaluateOrThrow(expression),
        path = "definition extraction expression '$expression'",
      )
      ?.takeIf { it.isNotBlank() }

  /**
   * Evaluates [expression] to the `instant` required by `Bundle.entry.request.ifModifiedSince`.
   * Null when it evaluates to nothing; fails like [evaluateToString], and when the result is not a
   * timestamp with a time zone.
   */
  fun evaluateToInstant(expression: String): String? =
    FhirPathService.toInstantValue(
        values = evaluateOrThrow(expression),
        path = "definition extraction expression '$expression'",
      )
      ?.value
      ?.toString()
}
