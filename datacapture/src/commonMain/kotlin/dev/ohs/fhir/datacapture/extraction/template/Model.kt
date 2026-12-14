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
package dev.ohs.fhir.datacapture.extraction.template

import dev.ohs.fhir.datacapture.extensions.isGroup
import dev.ohs.fhir.datacapture.extensions.itemsUnderAnswers
import dev.ohs.fhir.datacapture.extensions.normalizedVariableName
import dev.ohs.fhir.datacapture.extensions.splitByAnswer
import dev.ohs.fhir.datacapture.fhirpath.FhirPathService
import dev.ohs.fhir.datacapture.fhirpath.putExtractionVariables
import dev.ohs.fhir.datacapture.fhirpath.replaceResourceEnvironmentVariable
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import kotlinx.serialization.json.JsonArray

/**
 * Parsed view of the `sdc-questionnaire-templateExtract` complex extension.
 *
 * In SDC this extension points to a contained resource template and can optionally supply
 * expressions for `Bundle.entry.fullUrl`, the extracted resource id, and conditional
 * `Bundle.entry.request` metadata that should be populated when the output transaction Bundle is
 * assembled:
 * https://build.fhir.org/ig/HL7/sdc/en/StructureDefinition-sdc-questionnaire-templateExtract.html
 */
internal data class TemplateExtractDefinition(
  val templateReference: String,
  val fullUrlExpression: String? = null,
  val resourceIdExpression: String? = null,
  val ifNoneMatchExpression: String? = null,
  val ifModifiedSinceExpression: String? = null,
  val ifMatchExpression: String? = null,
  val ifNoneExistExpression: String? = null,
)

/** Parsed expression attached to a template node. */
internal data class TemplateExtractExpression(
  val expression: String,
  val variableName: String? = null,
)

/**
 * Template control extensions found on one JSON node inside a contained extraction template.
 *
 * `templateExtractContext` shifts the evaluation context for the subtree, while
 * `templateExtractValue` replaces the current node with one or more evaluated values:
 * https://build.fhir.org/ig/HL7/sdc/en/StructureDefinition-sdc-questionnaire-templateExtractContext.html
 * https://build.fhir.org/ig/HL7/sdc/en/StructureDefinition-sdc-questionnaire-templateExtractValue.html
 */
internal data class TemplateNodeControls(
  val contextExpression: TemplateExtractExpression? = null,
  val valueExpression: TemplateExtractExpression? = null,
)

/** Control extensions split away from any non-extraction extensions that must remain on output. */
internal data class TemplateNodeExtensionState(
  val controls: TemplateNodeControls = TemplateNodeControls(),
  val remainingExtensions: JsonArray? = null,
)

/** Evaluation scope for a single template expansion pass. */
internal data class TemplateEvaluationScope(
  val questionnaire: Questionnaire,
  val questionnaireResponse: QuestionnaireResponse,
  val questionnaireItem: Questionnaire.Item?,
  val context: Any?,
  val variables: Map<String, Any?>,
) {
  /**
   * Returns a derived scope after a `templateExtractContext` or `templateExtractValue` evaluation.
   *
   * When the expression defines a named variable, the variable is normalized and added to the scope
   * so later template expressions can reference it with the same behavior used elsewhere in the
   * data capture stack.
   */
  fun withContext(
    nextContext: Any?,
    namedVariable: String? = null,
    namedValue: Any? = null,
  ): TemplateEvaluationScope {
    val updatedVariables =
      if (namedVariable != null) {
        variables + (namedVariable.normalizedVariableName() to namedValue)
      } else {
        variables
      }
    return copy(context = nextContext, variables = updatedVariables)
  }
}

/** Returns the base value used when evaluating template FHIRPath expressions. */
internal fun TemplateEvaluationScope.fhirPathEvaluationContext(): Any =
  context ?: questionnaireResponse

/** Builds the FHIRPath variable map exposed to template extraction expressions. */
internal fun TemplateEvaluationScope.fhirPathVariables(): Map<String, Any?> = buildMap {
  putAll(variables)
  putExtractionVariables(questionnaire, questionnaireResponse, questionnaireItem)
}

/**
 * Evaluates a template FHIRPath [expression] in this scope.
 *
 * The expression is evaluated against [fhirPathEvaluationContext], which is also what `%context`
 * resolves to. The FHIRPath engine binds `%resource` to the evaluation root, so it is rewritten to
 * a variable holding the QuestionnaireResponse.
 */
internal fun TemplateEvaluationScope.evaluateFhirPath(expression: String): List<Any> =
  FhirPathService.evaluate(
    expression = expression.replaceResourceEnvironmentVariable(),
    resource = fhirPathEvaluationContext(),
    variables = fhirPathVariables(),
  )

/**
 * One occurrence of a Questionnaire item that template extraction extracts once: [baseContext] is
 * what its expressions are evaluated against, and [childResponseItems] the response items of its
 * child items.
 */
internal data class ItemOccurrence(
  val baseContext: QuestionnaireResponse.Item,
  val childResponseItems: List<QuestionnaireResponse.Item>,
)

/**
 * Splits this item's [matchingResponseItems], in the standard QuestionnaireResponse shape, into the
 * occurrences SDC extracts once each.
 *
 * Each group response item (a repetition of a repeating group) is one occurrence with its child
 * items. A repeating question gives one occurrence per answer, a copy of its response item that
 * holds only that answer, so item-level templates "extract once per answer". Another question is
 * one occurrence, whose child items are those nested under its answers.
 */
internal fun Questionnaire.Item.toOccurrences(
  matchingResponseItems: List<QuestionnaireResponse.Item>
): List<ItemOccurrence> =
  matchingResponseItems.flatMap { responseItem ->
    when {
      isGroup ->
        listOf(ItemOccurrence(baseContext = responseItem, childResponseItems = responseItem.item))

      repeats?.value == true ->
        responseItem.splitByAnswer().map { answerItem ->
          ItemOccurrence(baseContext = answerItem, childResponseItems = answerItem.item)
        }

      else ->
        listOf(
          ItemOccurrence(
            baseContext = responseItem,
            childResponseItems = responseItem.itemsUnderAnswers(),
          )
        )
    }
  }
