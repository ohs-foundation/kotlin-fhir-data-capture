/*
 * Copyright 2025-2026 Open Health Stack Foundation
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
package dev.ohs.fhir.datacapture.fhirpath

import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse

/** A FHIRPath string literal, delimited identifier or comment, none of which hold variables. */
private const val LITERAL_OR_COMMENT =
  """'(?:[^'\\]|\\.)*'|`(?:[^`\\]|\\.)*`|//[^\n]*|/\*[\s\S]*?\*/"""

/**
 * Matches, in a FHIRPath expression, a string literal, a delimited identifier, a comment, or the
 * environment variable [name] (plain, quoted or delimited). Literals and comments are matched so
 * that a `%name` inside them is left alone; the plain variable must not be followed by an
 * identifier character, so `%resourceType` is not matched for `resource`.
 */
private fun environmentVariableRegex(name: String): Regex {
  val escaped = Regex.escape(name)
  return Regex("$LITERAL_OR_COMMENT|%(?:$escaped(?![A-Za-z0-9_])|'$escaped'|`$escaped`)")
}

private val resourceEnvironmentVariableRegex = environmentVariableRegex("resource")

/**
 * Returns a predicate that is true for a FHIRPath expression that uses the environment variable
 * [name]. It compiles its pattern once, so keep it when testing several expressions.
 */
internal fun environmentVariableMatcher(name: String): (String) -> Boolean {
  val regex = environmentVariableRegex(name)
  return { expression -> regex.findAll(expression).any { it.value.startsWith('%') } }
}

/**
 * Variable that holds the QuestionnaireResponse for rewritten `%resource` references. The `__`
 * prefix keeps it from clashing with a variable that the Questionnaire declares.
 */
internal const val QUESTIONNAIRE_RESPONSE_VARIABLE = "__questionnaireResponse"

/**
 * Puts the variables that SDC gives extraction expressions: [questionnaireResponse] for rewritten
 * `%resource` references, `%questionnaire` and, for an item, `%qitem`.
 */
internal fun MutableMap<String, Any?>.putExtractionVariables(
  questionnaire: Questionnaire,
  questionnaireResponse: QuestionnaireResponse,
  questionnaireItem: Questionnaire.Item?,
) {
  put(QUESTIONNAIRE_RESPONSE_VARIABLE, questionnaireResponse)
  put("questionnaire", questionnaire)
  questionnaireItem?.let {
    // SDC names the variable `%qitem`; `%qItem` is this library's earlier spelling.
    put("qitem", it)
    put("qItem", it)
  }
}

/**
 * Replaces every `%resource` reference in this FHIRPath expression with `%[variableName]`.
 *
 * The FHIRPath engine always binds `%resource` to the evaluation root and ignores a `resource`
 * entry in the variables map. Rewriting lets an expression be evaluated against a
 * `QuestionnaireResponse.Item` while `%resource` still resolves to the whole QuestionnaireResponse,
 * passed as [variableName].
 */
internal fun String.replaceResourceEnvironmentVariable(
  variableName: String = QUESTIONNAIRE_RESPONSE_VARIABLE
): String =
  resourceEnvironmentVariableRegex.replace(this) { match ->
    if (match.value.startsWith('%')) "%$variableName" else match.value
  }
