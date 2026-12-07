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
import dev.ohs.fhir.datacapture.fhirpath.environmentVariableReferenceCheck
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
 *
 * Each value is written from the nearest enclosing element that contains its path: [directAnchor]
 * (the item's own element), else [parentAnchor] or an element above it. Directives of one item that
 * write different properties below the same list element, e.g. `Patient.identifier.system` and
 * `Patient.identifier.value`, share one new element.
 */
internal fun applyDefinitionExtractValueDirectives(
  directives: List<DefinitionExtractValueConfig>,
  resource: ScopeResource,
  scope: ExpressionScope,
  parentAnchor: AnchorContext,
  directAnchor: AnchorContext?,
) {
  val siblingAnchors = mutableListOf<AnchorContext>()
  val writtenPaths = mutableSetOf<Pair<AnchorContext, List<String>>>()
  directives.forEach { config ->
    val definition = config.definitionFor(resource.canonical) ?: return@forEach
    val definitionPath = definition.pathSegments
    try {
      resource.requireWritable(definition)
      val rawValues =
        config.expression?.expression?.value?.let(scope::evaluate)
          ?: listOfNotNull(config.fixedValue?.elementValue)
      if (rawValues.isEmpty()) {
        return@forEach
      }
      val ancestor = (directAnchor ?: parentAnchor).nearestAnchorContaining(definitionPath)
      val targetAnchor =
        if (ancestor.path == definitionPath) {
          // The anchor's own element, e.g. a fixed Identifier on a group mapped to that element.
          ancestor
        } else {
          val valueAnchorPath = computeValueAnchorPath(definitionPath)
          // An element created for a sibling directive, unless that directive wrote this path.
          val sibling =
            siblingAnchors
              .filter {
                it.path.size > ancestor.path.size &&
                  valueAnchorPath.startsWithPath(it.path) &&
                  (it to definitionPath) !in writtenPaths
              }
              .maxByOrNull { it.path.size }
          ensureDefinitionPathAnchor(sibling ?: ancestor, valueAnchorPath).also { created ->
            var anchor: AnchorContext? = created
            while (anchor != null && anchor !== ancestor && anchor !in siblingAnchors) {
              siblingAnchors += anchor
              anchor = anchor.parent
            }
          }
        }
      writeValuesToDefinitionPath(targetAnchor, definitionPath, rawValues)
      generateSequence(targetAnchor) { it.parent }
        .takeWhile { it !== ancestor }
        .forEach { writtenPaths += it to definitionPath }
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
  fun evaluate(expression: String): List<Any> = evaluate(expression, failOnError = false)

  private val answerIdReferenceChecks: List<(String) -> Boolean> by lazy {
    answerAllocateIds.flatMap { it.keys }.distinct().map(::environmentVariableReferenceCheck)
  }

  private fun evaluate(expression: String, failOnError: Boolean): List<Any> {
    val usesAnswerId = answerIdReferenceChecks.any { it(expression) }
    return if (usesAnswerId) {
      answerAllocateIds.flatMap { evaluate(expression, allocateIds + it, failOnError) }
    } else {
      evaluate(expression, allocateIds, failOnError)
    }
  }

  private fun evaluate(
    expression: String,
    allocateIds: Map<String, String>,
    failOnError: Boolean,
  ): List<Any> {
    val rewritten = expression.replaceResourceEnvironmentVariable()
    val variables = buildMap {
      put(QUESTIONNAIRE_RESPONSE_VARIABLE, inputs.questionnaireResponse)
      put("questionnaire", inputs.questionnaire)
      questionnaireItem?.let {
        // SDC names the variable `%qitem`; `%qItem` is this library's earlier spelling.
        put("qitem", it)
        put("qItem", it)
      }
      putAll(allocateIds)
    }
    return if (failOnError) {
      FhirPathService.evaluateOrThrow(rewritten, base, variables)
    } else {
      FhirPathService.evaluate(rewritten, base, variables)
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
        values = evaluate(expression, failOnError = true),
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
        values = evaluate(expression, failOnError = true),
        path = "definition extraction expression '$expression'",
      )
      ?.value
      ?.toString()
}
