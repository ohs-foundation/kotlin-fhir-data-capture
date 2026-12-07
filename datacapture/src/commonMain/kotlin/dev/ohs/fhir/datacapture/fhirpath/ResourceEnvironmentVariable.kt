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
 * A check of whether a FHIRPath expression uses the environment variable [name]. Compiles its
 * pattern once, so keep the check when testing several expressions.
 */
internal fun environmentVariableReferenceCheck(name: String): (String) -> Boolean {
  val regex = environmentVariableRegex(name)
  return { expression -> regex.findAll(expression).any { it.value.startsWith('%') } }
}

/** Variable that holds the QuestionnaireResponse for rewritten `%resource` references. */
internal const val QUESTIONNAIRE_RESPONSE_VARIABLE = "__questionnaireResponse"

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
