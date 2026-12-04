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
import dev.ohs.fhir.datacapture.extensions.elementValue
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.datacapture.fhirpath.FhirPathService
import dev.ohs.fhir.datacapture.fhirpath.QUESTIONNAIRE_RESPONSE_VARIABLE
import dev.ohs.fhir.datacapture.fhirpath.replaceResourceEnvironmentVariable
import dev.ohs.fhir.model.r4.Questionnaire

/**
 * Applies `definitionExtractValue` [directives] to [resource].
 *
 * The SDC definition-based spec allows fixed values and calculated FHIRPath values to populate the
 * extracted resource even when the user did not directly answer that exact property. Only
 * directives whose canonical definition matches the scope's canonical are applied. Expressions are
 * evaluated in [scope]. A directive whose value cannot be written, e.g. a value of a type the
 * element does not take, is logged and skipped; the rest of the resource is still extracted.
 */
internal fun applyDefinitionExtractValueDirectives(
  directives: List<DefinitionExtractValueConfig>,
  resource: ScopeResource,
  scope: ExpressionScope,
  parentAnchor: AnchorContext,
  directAnchor: AnchorContext?,
) {
  directives.forEach { config ->
    val definitionPath = config.definitionFor(resource.canonical)?.pathSegments ?: return@forEach
    try {
      applyDefinitionExtractValue(
        config,
        definitionPath,
        resource,
        scope,
        parentAnchor,
        directAnchor,
      )
    } catch (exception: InvalidExtractionInputException) {
      throw exception
    } catch (exception: Exception) {
      // SDC: log the error and continue as if the directive produced no data.
      Logger.w(
        "Skipping definitionExtractValue '${config.definition}' because its value could not be " +
          "written.",
        exception,
      )
    }
  }
}

private fun applyDefinitionExtractValue(
  config: DefinitionExtractValueConfig,
  definitionPath: List<String>,
  resource: ScopeResource,
  scope: ExpressionScope,
  parentAnchor: AnchorContext,
  directAnchor: AnchorContext?,
) {
  val rawValues =
    config.expression?.expression?.value?.let(scope::evaluate)
      ?: listOfNotNull(config.fixedValue?.elementValue)
  if (rawValues.isEmpty()) {
    return
  }

  val targetAnchor =
    when {
      directAnchor != null && definitionPath.startsWithPath(directAnchor.path) -> directAnchor

      parentAnchor.path.isNotEmpty() && definitionPath.startsWithPath(parentAnchor.path) ->
        parentAnchor

      else -> ensureDefinitionPathAnchor(resource.root, computeValueAnchorPath(definitionPath))
    }

  writeValuesToDefinitionPath(
    anchor = targetAnchor,
    fullPath = definitionPath,
    rawValues = rawValues,
  )
}

/**
 * Where FHIRPath expressions of one scope or item are evaluated: against [base], with the
 * Questionnaire, the QuestionnaireResponse and the `extractAllocateId` variables in scope. Per the
 * spec, `$extract` expressions only have access to those.
 *
 * Relative paths such as `item.where(...)` resolve against [base]. `%resource` must still be the
 * whole QuestionnaireResponse, but the FHIRPath engine binds it to the evaluation root, so it is
 * rewritten to a variable that holds the QuestionnaireResponse.
 */
internal class ExpressionScope(
  val inputs: ExtractionInputs,
  val base: Any,
  val questionnaireItem: Questionnaire.Item?,
  val allocateIds: Map<String, String>,
  /**
   * For a repeating question that declares `extractAllocateId`, each answer's variables. The item
   * is evaluated once for all its answers, so its expressions see every answer's id.
   */
  val answerAllocateIds: List<Map<String, String>> = emptyList(),
) {
  /**
   * Evaluates [expression] in this scope.
   *
   * An expression that uses a per-answer `extractAllocateId` variable is evaluated once per answer,
   * with that answer's id, and the results are concatenated: `%id` yields every answer's id. The
   * FHIRPath engine (fhir-path 1.0.0-beta06) binds a list variable as a single item instead of a
   * collection, so the ids cannot be passed as one collection-valued variable.
   */
  fun evaluate(expression: String): List<Any> {
    val usesAnswerId =
      answerAllocateIds.any { ids -> ids.keys.any { expression.referencesVariable(it) } }
    return if (usesAnswerId) {
      answerAllocateIds.flatMap { evaluate(expression, allocateIds + it) }
    } else {
      evaluate(expression, allocateIds)
    }
  }

  private fun evaluate(expression: String, allocateIds: Map<String, String>): List<Any> =
    FhirPathService.evaluate(
      expression = expression.replaceResourceEnvironmentVariable(),
      resource = base,
      variables =
        buildMap {
          put(QUESTIONNAIRE_RESPONSE_VARIABLE, inputs.questionnaireResponse)
          put("questionnaire", inputs.questionnaire)
          questionnaireItem?.let { put("qItem", it) }
          putAll(allocateIds)
        },
    )

  /**
   * Evaluates [expression] to the singular string required by `Bundle.entry` metadata such as
   * `fullUrl` and `ifNoneExist`. Null when it evaluates to nothing or to a blank string.
   */
  fun evaluateToString(expression: String): String? =
    FhirPathService.toStringValue(
        values = evaluate(expression),
        path = "definition extraction expression '$expression'",
      )
      ?.takeIf { it.isNotBlank() }
}

/** True when this FHIRPath expression uses the environment variable [name]: `%name` or %`name`. */
private fun String.referencesVariable(name: String): Boolean {
  val escaped = Regex.escape(name)
  return Regex("%(`$escaped`|$escaped(?![A-Za-z0-9_]))").containsMatchIn(this)
}
