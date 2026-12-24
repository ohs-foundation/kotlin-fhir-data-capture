/*
 * Copyright 2023-2026 Open Health Stack Foundation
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

import co.touchlab.kermit.Logger
import dev.ohs.fhir.datacapture.XFhirQueryResolver
import dev.ohs.fhir.datacapture.extensions.calculatedExpression
import dev.ohs.fhir.datacapture.extensions.findVariableExpression
import dev.ohs.fhir.datacapture.extensions.flattened
import dev.ohs.fhir.datacapture.extensions.isFhirPath
import dev.ohs.fhir.datacapture.extensions.isReferencedBy
import dev.ohs.fhir.datacapture.extensions.isRepeatedGroup
import dev.ohs.fhir.datacapture.extensions.isXFhirQuery
import dev.ohs.fhir.datacapture.extensions.variableExpressions
import dev.ohs.fhir.model.r4.Bundle
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Expression
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import dev.ohs.fhir.model.r4.Resource
import kotlin.let

/**
 * Evaluates an expression and returns its result.
 *
 * The evaluator works in the context of a [Questionnaire] and the corresponding
 * [QuestionnaireResponse]. It is the caller's responsibility to make sure to call the evaluator
 * with [Questionnaire.item] and [QuestionnaireResponse.item] that belong to the [Questionnaire] and
 * the [QuestionnaireResponse].
 *
 * Expressions can be defined at questionnaire level and questionnaire item level. This
 * [ExpressionEvaluator] supports evaluation of
 * [variable expression](http://hl7.org/fhir/R4/extension-variable.html) defined at either
 * questionnaire level or questionnaire item level.
 *
 * @param questionnaire the [Questionnaire] where the expression belong to
 * @param questionnaireResponse the [QuestionnaireResponse] related to the [Questionnaire]
 * @param questionnaireItemParentMap the [Map] of items parent
 * @param questionnaireLaunchContextMap the [Map] of launchContext names to their resource values
 */
internal class ExpressionEvaluator(
  private val questionnaire: Questionnaire,
  private val questionnaireResponse: QuestionnaireResponse,
  private val questionnaireItemParentMap: Map<Questionnaire.Item, Questionnaire.Item> = emptyMap(),
  private val questionnaireLaunchContextMap: Map<String, Resource>? = emptyMap(),
  private val xFhirQueryResolver: XFhirQueryResolver? = null,
) {

  private val reservedItemVariables =
    listOf(
      "sct",
      "loinc",
      "ucum",
      "resource",
      "rootResource",
      "context",
      "map-codes",
      "questionnaire",
      "qItem",
    )

  private val reservedRootVariables =
    listOf(
      "sct",
      "loinc",
      "ucum",
      "resource",
      "rootResource",
      "context",
      "map-codes",
      "questionnaire",
    )

  /**
   * Finds all the matching occurrences of variables. For example, when we apply regex to the
   * expression "%X + %Y", if we simply groupValues, it returns [%X, X], [%Y, Y] The group with
   * index 0 is always the entire matched string (%X and %Y). The indices greater than 0 represent
   * groups in the regular expression (X and Y) so we groupValues by first index to get only the
   * variables name without % as prefix i.e, ([X, Y])
   *
   * If we apply regex to the expression "X + Y", it returns nothing as there are no matching groups
   * in this expression
   */
  private val variableRegex = Regex("%([A-Za-z0-9\\-']{1,64})")

  /**
   * Finds all the matching occurrences of FHIRPaths in x-fhir-query. See:
   * https://build.fhir.org/ig/HL7/sdc/expressions.html#x-fhir-query-enhancements
   */
  private val xFhirQueryEnhancementRegex = Regex("\\{\\{(.*?)\\}\\}")

  /**
   * Variable %questionnaire corresponds to the Questionnaire resource into
   * QuestionnaireResponse.questionnaire element.
   * https://build.fhir.org/ig/HL7/sdc/expressions.html#fhirpath-supplements
   */
  private val questionnaireFhirPathSupplement = "questionnaire"

  /**
   * Variable %qitem refer to [Questionnaire.Item] that corresponds to context
   * QuestionnaireResponse.item. It is only valid for FHIRPath expressions defined within a
   * Questionnaire item. https://build.fhir.org/ig/HL7/sdc/expressions.html#fhirpath-supplements
   */
  private val questionnaireItemFhirPathSupplement = "qItem"

  /** Detects if any item into list is referencing a dependent item in its calculated expression */
  internal fun detectExpressionCyclicDependency(items: List<Questionnaire.Item>) {
    items
      .flattened()
      .filter { it.calculatedExpression != null }
      .run {
        forEach { current ->
          // Two calculated items that reference each other form a cycle. A calculated item may
          // reference its own linkId, for example to calculate only while the item has no answer,
          // so the check skips the item itself.
          this.filter { it !== current }
            .forEach { dependent ->
              check(!(current.isReferencedBy(dependent) && dependent.isReferencedBy(current))) {
                "${current.linkId.value} and ${dependent.linkId.value} have cyclic dependency in expression based extension"
              }
            }
        }
      }
  }

  /**
   * Returns the evaluation result of the expression.
   *
   * FHIRPath supplements are handled according to
   * https://build.fhir.org/ig/HL7/sdc/expressions.html#fhirpath-supplements.
   *
   * %resource = [QuestionnaireResponse] %context = [QuestionnaireResponse.Item]
   */
  suspend fun evaluateExpression(
    questionnaireItem: Questionnaire.Item,
    questionnaireResponseItem: QuestionnaireResponse.Item?,
    expression: Expression?,
  ): List<Any> {
    if (expression == null) return emptyList()
    val variables =
      extractItemDependentVariables(expression, questionnaireItem, questionnaireResponseItem)
    return FhirPathService.evaluate(
      expression.fhirPathFor(variables),
      questionnaireResponse,
      variables,
    )
  }

  /**
   * Returns single [Any] evaluation value result of an expression, including cqf-expression and
   * cqf-calculatedValue expressions
   */
  suspend fun evaluateExpressionValue(
    questionnaireItem: Questionnaire.Item,
    questionnaireResponseItem: QuestionnaireResponse.Item?,
    expression: Expression,
  ): Any? {
    if (!expression.isFhirPath) {
      throw UnsupportedOperationException("${expression.language} not supported yet")
    }
    return try {
      evaluateExpression(questionnaireItem, questionnaireResponseItem, expression).singleOrNull()
    } catch (e: Exception) {
      Logger.w("Could not evaluate expression ${expression.expression} with FHIRPathEngine", e)
      null
    }
  }

  /** Each item with a calculated expression, mapped to the calculated items its expression uses. */
  private val calculatedItemDependencies:
    Map<Questionnaire.Item, List<Questionnaire.Item>> by lazy {
    val calculatedItems = questionnaire.item.flattened().filter { it.calculatedExpression != null }
    calculatedItems.associateWith { item ->
      calculatedItems.filter { it != item && it.isUsedByCalculatedExpressionOf(item) }
    }
  }

  /**
   * All items with a calculated expression, each after the calculated items its expression uses, so
   * that evaluating them in this order uses values that are already up to date.
   */
  internal val calculatedItemsInDependencyOrder: List<Questionnaire.Item> by lazy {
    val ordered = LinkedHashSet<Questionnaire.Item>()
    // Stops at a cycle. detectExpressionCyclicDependency reports cycles of two items.
    val visiting = mutableSetOf<Questionnaire.Item>()
    fun visit(item: Questionnaire.Item) {
      if (item in ordered || !visiting.add(item)) return
      calculatedItemDependencies.getValue(item).forEach { visit(it) }
      ordered.add(item)
    }
    calculatedItemDependencies.keys.forEach { visit(it) }
    ordered.toList()
  }

  /**
   * Returns the items with a calculated expression that use the answer to [questionnaireItem],
   * directly, through a variable, or through other calculated items, in
   * [calculatedItemsInDependencyOrder].
   */
  internal fun calculatedItemsAffectedBy(
    questionnaireItem: Questionnaire.Item
  ): List<Questionnaire.Item> {
    val affected =
      calculatedItemDependencies.keys
        .filter { it != questionnaireItem && questionnaireItem.isUsedByCalculatedExpressionOf(it) }
        .toMutableSet()
    val toVisit = ArrayDeque(affected)
    while (toVisit.isNotEmpty()) {
      val updated = toVisit.removeFirst()
      calculatedItemDependencies
        .filter { (item, dependencies) -> updated in dependencies && affected.add(item) }
        .forEach { (item, _) -> toVisit.add(item) }
    }
    return calculatedItemsInDependencyOrder.filter { it in affected }
  }

  /** Whether the calculated expression of [item] uses the answer to this item. */
  private fun Questionnaire.Item.isUsedByCalculatedExpressionOf(item: Questionnaire.Item): Boolean =
    isReferencedBy(item) || isReferencedThroughVariables(item.calculatedExpression!!, item)

  /**
   * Returns the evaluated value of [calculatedExpression] from the given [questionnaireItem]. A
   * [NullPointerException] will be thrown if [calculatedExpression] is not present.
   */
  suspend fun evaluateCalculatedExpression(
    questionnaireItem: Questionnaire.Item,
    questionnaireResponseItem: QuestionnaireResponse.Item? = null,
  ): List<Any> {
    val expression = questionnaireItem.calculatedExpression ?: return emptyList<Any>()
    return evaluateExpression(questionnaireItem, questionnaireResponseItem, expression)
  }

  /**
   * Evaluates variable expression defined at questionnaire item level and returns the evaluated
   * result.
   *
   * Parses the expression using regex [Regex] for variable (For example: A variable name could be
   * %weight) and build a list of variables that the expression contains and for every variable, we
   * first find it at questionnaire item, then up in the ancestors and then at questionnaire level,
   * if found we get their expressions and pass them into the same function to evaluate its value
   * recursively, we put the variable name and its evaluated value into the map [Map] to use this
   * map to pass into fhirPathEngine's evaluate method to apply the evaluated values to the
   * expression being evaluated.
   *
   * @param expression the [Expression] Variable expression Questionnaire.Questionnaire.Item>] of
   *   child to parent
   * @param questionnaireItem the [Questionnaire.Item] where this expression is defined,
   * @param questionnaireResponseItem the response item of [questionnaireItem] to use as `%context`
   *   in [expression], or null to leave `%context` empty
   * @return [Any] the result of expression
   */
  internal suspend fun evaluateQuestionnaireItemVariableExpression(
    expression: Expression,
    questionnaireItem: Questionnaire.Item,
    questionnaireResponseItem: QuestionnaireResponse.Item? = null,
  ): Any? {
    require(
      questionnaireItem.variableExpressions.any {
        it.name == expression.name && it.expression == expression.expression
      }
    ) {
      "The expression should come from the same questionnaire item"
    }
    val variablesMap =
      extractItemDependentVariables(expression, questionnaireItem, questionnaireResponseItem)
    return evaluateVariable(expression, variablesMap)
  }

  /**
   * Parses the expression using regex [Regex] for variable and build a map of variables and its
   * values respecting the scope and hierarchy level
   *
   * @param expression the [Expression] expression to find variables applicable
   * @param questionnaireItem the [Questionnaire.Item] where this expression
   */
  internal suspend fun extractItemDependentVariables(
    expression: Expression,
    questionnaireItem: Questionnaire.Item,
    questionnaireResponseItem: QuestionnaireResponse.Item?,
  ): MutableMap<String, Any?> =
    buildMap {
        put(questionnaireFhirPathSupplement, questionnaire)
        put(questionnaireItemFhirPathSupplement, questionnaireItem)
        put("resource", questionnaireResponse)
        put(CONTEXT_VARIABLE, questionnaireResponseItem)
        questionnaireLaunchContextMap?.let { putAll(it) }
        findDependentVariables(expression)
          .filterNot { variable -> reservedItemVariables.contains(variable) }
          .forEach { variableName ->
            if (this[variableName] == null) {
              findAndEvaluateVariable(
                variableName,
                questionnaireItem,
                questionnaireResponseItem,
                this,
              )
            }
          }
      }
      .toMutableMap()

  /**
   * Evaluates variable expression defined at questionnaire level and returns the evaluated result.
   *
   * Parses the expression using [Regex] for variable (For example: A variable name could be
   * %weight) and build a list of variables that the expression contains and for every variable, we
   * first find it at questionnaire level, if found we get their expressions and pass them into the
   * same function to evaluate its value recursively, we put the variable name and its evaluated
   * value into the map [Map] to use this map to pass into fhirPathEngine's evaluate method to apply
   * the evaluated values to the expression being evaluated.
   *
   * @param expression the [Expression] Variable expression
   * @param variablesMap the [Map<String, Any>] of variables, the default value is empty map
   * @return [Any] the result of expression
   */
  internal suspend fun evaluateQuestionnaireVariableExpression(
    expression: Expression,
    variablesMap: MutableMap<String, Any?> = mutableMapOf(),
  ): Any? {
    findDependentVariables(expression)
      .filterNot { variable -> reservedRootVariables.contains(variable) }
      .forEach { variableName ->
        questionnaire.findVariableExpression(variableName)?.let { expression ->
          if (expression.name?.value != null && variablesMap[expression.name!!.value] == null) {
            variablesMap[expression.name!!.value!!] =
              evaluateQuestionnaireVariableExpression(expression, variablesMap)
          }
        }
      }

    return evaluateVariable(expression, variablesMap)
  }

  /**
   * Creates an x-fhir-query string for evaluation. For this, it evaluates both variables and
   * fhir-paths in the expression.
   */
  internal fun createXFhirQueryFromExpression(
    expression: Expression,
    variablesMap: Map<String, Any?> = emptyMap(),
  ): String? {
    // get all dependent variables and their evaluated values
    val variablesEvaluatedPairs =
      variablesMap
        .filterKeys { expression.expression?.value?.contains("{{%$it}}") == true }
        .map { Pair("{{%${it.key}}}", it.value ?: "") }

    val fhirPathsEvaluatedPairs =
      questionnaireLaunchContextMap
        ?.toMutableMap()
        .takeIf { !it.isNullOrEmpty() }
        ?.also { it[questionnaireFhirPathSupplement] = questionnaire }
        ?.let { evaluateXFhirEnhancement(expression, it) } ?: emptyList()

    return (variablesEvaluatedPairs + fhirPathsEvaluatedPairs).fold(expression.expression?.value) {
      acc: String?,
      pair: Pair<String, Any> ->
      acc?.replace(pair.first, pair.second as String)
    }
  }

  /**
   * Evaluates an x-fhir-query that contains fhir-paths, returning a list of pairs. The first
   * element in the pair is the FhirPath expression surrounded by curly brackets {{ fhir.path }},
   * and the second element is the evaluated string result from evaluating the resource passed in.
   *
   * @param expression x-fhir-query expression containing a FHIRpath, e.g.
   *   Practitioner?active=true&{{Practitioner.name.family}}
   * @param launchContextMap the launch context to evaluate the expression against
   */
  private fun evaluateXFhirEnhancement(
    expression: Expression,
    launchContextMap: Map<String, Resource>,
  ): List<Pair<String, String>> =
    xFhirQueryEnhancementRegex
      .findAll(expression.expression?.value.toString())
      .map { it.groupValues }
      .map { (fhirPathWithParentheses, fhirPath) ->
        val resourceType = FhirPathService.extractResourceTypeFromPath(fhirPath)
        val evaluatedResult =
          FhirPathService.evaluateFhirPathToString(
            expression = fhirPath,
            resource = launchContextMap[resourceType],
          )

        // If the result of evaluating the FHIRPath expressions is an invalid query, it returns
        // null. As per the spec:
        // Systems SHOULD log it and continue with extraction as if the query had returned no
        // data.
        // See : http://build.fhir.org/ig/HL7/sdc/extraction.html#structuremap-based-extraction
        if (evaluatedResult.isEmpty()) {
          Logger.w(
            "$fhirPath evaluated to null. The expression is either invalid, or the " +
              "expression returned no, or more than one resource. The expression will be " +
              "replaced with a blank string."
          )
        }
        fhirPathWithParentheses to evaluatedResult
      }
      .toList()

  private fun findDependentVariables(expression: Expression) =
    variableRegex
      .findAll(expression.expression?.value.toString())
      .map { it.groupValues[1] }
      .toList()

  /**
   * Returns true if a variable used in [expression], or a variable that one of them uses in turn,
   * is defined by an expression referencing this item's linkId.
   *
   * Reserved variables such as `%resource` are skipped: an expression navigating through them is
   * already matched by its own linkId reference. Variables without a variable expression, such as
   * launch contexts, are skipped because they do not change while the questionnaire is filled in.
   *
   * @param expression the [Expression] whose variables are checked
   * @param questionnaireItem the [Questionnaire.Item] where [expression] is defined, used to
   *   resolve the variables in scope
   */
  private fun Questionnaire.Item.isReferencedThroughVariables(
    expression: Expression,
    questionnaireItem: Questionnaire.Item,
    visitedVariables: MutableSet<String> = mutableSetOf(),
  ): Boolean =
    findDependentVariables(expression)
      .filter { it !in reservedItemVariables && visitedVariables.add(it) }
      .any { variableName ->
        val (definingItem, variableExpression) =
          questionnaireItem.findVariableExpression(variableName)?.let { questionnaireItem to it }
            ?: findVariableInAncestors(variableName, questionnaireItem)
            ?: questionnaire.findVariableExpression(variableName)?.let { null to it }
            ?: return@any false
        variableExpression.referencesLinkId(linkId.value) ||
          isReferencedThroughVariables(
            variableExpression,
            definingItem ?: questionnaireItem,
            visitedVariables,
          )
      }

  private fun Expression.referencesLinkId(linkId: String?) =
    expression?.value?.replace(" ", "")?.contains("linkId='$linkId'") == true

  /**
   * Finds the dependent variables at questionnaire item level first, then in ancestors and then at
   * questionnaire level
   *
   * @param variableName the [String] to match the variable in the ancestors
   * @param questionnaireItem the [Questionnaire.Item] from where we have to track hierarchy up in
   *   the ancestors
   * @param questionnaireResponseItem the response item of [questionnaireItem]. A variable declared
   *   on [questionnaireItem] gets this response item as `%context`. A variable declared on an
   *   ancestor gets the ancestor's response item for the same repeated group instance, from
   *   [ancestorResponseItem]. A questionnaire-level variable gets the `%context` already in
   *   [variablesMap].
   * @param variablesMap the [Map<String, Any>] of variables
   */
  private suspend fun findAndEvaluateVariable(
    variableName: String,
    questionnaireItem: Questionnaire.Item,
    questionnaireResponseItem: QuestionnaireResponse.Item?,
    variablesMap: MutableMap<String, Any?> = mutableMapOf(),
  ) {
    // First, check the questionnaire item itself
    val evaluatedValue =
      questionnaireItem.findVariableExpression(variableName)?.let { expression ->
        evaluateQuestionnaireItemVariableExpression(
          expression,
          questionnaireItem,
          questionnaireResponseItem,
        )
      } // Secondly, check the ancestors of the questionnaire item
      ?: findVariableInAncestors(variableName, questionnaireItem)?.let { (ancestor, expression) ->
          evaluateQuestionnaireItemVariableExpression(
            expression,
            ancestor,
            questionnaireResponseItem?.let { ancestorResponseItem(it, ancestor) },
          )
        } // Finally, check the variables defined on the questionnaire itself
        ?: questionnaire.findVariableExpression(variableName)?.let { expression ->
          evaluateQuestionnaireVariableExpression(expression, variablesMap)
        }

    evaluatedValue?.also { variablesMap[variableName] = it }
  }

  /**
   * Finds the questionnaire item having specific variable name [String] in the ancestors of
   * questionnaire item [Questionnaire.Item]
   *
   * @param variableName the [String] to match the variable in the ancestors
   * @param questionnaireItem the [Questionnaire.Item] whose ancestors we visit
   * @return [Pair] containing [Questionnaire.Item] and an [Expression]
   */
  private fun findVariableInAncestors(
    variableName: String,
    questionnaireItem: Questionnaire.Item,
  ): Pair<Questionnaire.Item, Expression>? {
    var parent = questionnaireItemParentMap[questionnaireItem]
    while (parent != null) {
      val expression = parent.findVariableExpression(variableName)
      if (expression != null) return Pair(parent, expression)

      parent = questionnaireItemParentMap[parent]
    }
    return null
  }

  /**
   * Returns the response item of [ancestor] that contains [questionnaireResponseItem], or null if
   * [questionnaireResponseItem] is not in the questionnaire response.
   *
   * While the form is being filled, a repeated group keeps all instances in one response item, with
   * each instance stored as an answer of that response item. For a repeated group, this function
   * returns a copy of the group's response item that holds only the items of the instance
   * containing [questionnaireResponseItem]. The copy has the same shape as one instance in the
   * questionnaire response returned to the application. For example,
   * `%context.item.where(linkId='qty')` in a group variable then finds only the `qty` of that
   * instance.
   */
  private fun ancestorResponseItem(
    questionnaireResponseItem: QuestionnaireResponse.Item,
    ancestor: Questionnaire.Item,
  ): QuestionnaireResponse.Item? {
    val (responseItem, answer) =
      pathTo(questionnaireResponseItem)?.lastOrNull { (item, _) ->
        item.linkId.value == ancestor.linkId.value
      } ?: return null
    return if (ancestor.isRepeatedGroup && answer != null) {
      responseItem.copy(answer = emptyList(), item = answer.item)
    } else {
      responseItem
    }
  }

  /**
   * Returns the response items that contain [target], from the top of the questionnaire response
   * down, or null if [target] is not in the questionnaire response. Each response item is paired
   * with the answer the path goes through, or with null when the path goes through the child items
   * of the response item.
   *
   * Compares response items by identity (`===`), because two instances of a repeated group with the
   * same answers are equal.
   */
  private fun pathTo(
    target: QuestionnaireResponse.Item
  ): List<Pair<QuestionnaireResponse.Item, QuestionnaireResponse.Item.Answer?>>? {
    fun search(
      items: List<QuestionnaireResponse.Item>,
      path: List<Pair<QuestionnaireResponse.Item, QuestionnaireResponse.Item.Answer?>>,
    ): List<Pair<QuestionnaireResponse.Item, QuestionnaireResponse.Item.Answer?>>? {
      for (item in items) {
        if (item === target) return path
        search(item.item, path + (item to null))?.let {
          return it
        }
        for (answer in item.answer) {
          search(answer.item, path + (item to answer))?.let {
            return it
          }
        }
      }
      return null
    }
    return search(questionnaireResponse.item, emptyList())
  }

  /**
   * Evaluates the value of variable expression and returns its evaluated value
   *
   * @param expression the [Expression] the expression to evaluate
   * @param dependentVariables the [Map] of variable names to their values
   * @return [Any] the result of an expression
   */
  private suspend fun evaluateVariable(
    expression: Expression,
    dependentVariables: Map<String, Any?>,
  ) =
    try {
      require(expression.name?.value?.isNotBlank() == true) {
        "Expression name should be a valid expression name"
      }

      if (expression.isXFhirQuery) {
        checkNotNull(xFhirQueryResolver) {
          "XFhirQueryResolver cannot be null. Please provide the XFhirQueryResolver via DataCaptureConfig."
        }

        val xFhirExpressionString =
          createXFhirQueryFromExpression(expression, dependentVariables) ?: ""

        if (dependentVariables.contains(expression.name!!.value)) {
          dependentVariables[expression.name!!.value]!!
        }

        Bundle.Builder(type = Enumeration(value = Bundle.BundleType.Searchset))
          .apply {
            entry =
              xFhirQueryResolver
                .resolveInPass(xFhirExpressionString)
                .map { res -> Bundle.Entry.Builder().apply { resource = res.toBuilder() } }
                .toMutableList()
          }
          .build()
      } else if (expression.isFhirPath) {
        FhirPathService.evaluate(
            expression.fhirPathFor(dependentVariables),
            questionnaireResponse,
            variables = dependentVariables,
          )
          .firstOrNull()
      } else {
        throw UnsupportedOperationException(
          "${expression.language} not supported for variable-expression yet"
        )
      }
    } catch (exception: Exception) {
      Logger.w("Could not evaluate expression with FHIRPathEngine", exception)
      null
    }
}

/**
 * The variable the current `QuestionnaireResponse.item` is bound to. SDC defines `%context` as that
 * item, but kotlin-fhirpath resolves `%context` to the evaluation base, which here is the
 * QuestionnaireResponse. The underscore keeps it clear of author-declared variables, whose names
 * are FHIR `id`s.
 *
 * TODO(https://github.com/ohs-foundation/kotlin-fhirpath/issues/145): Binding the item here and
 *   rewriting `%context` in [fhirPathFor] is a workaround. Evaluating with the item as the base
 *   would make it `%context` by definition, but kotlin-fhirpath also resolves `%resource` to the
 *   base, which must stay the QuestionnaireResponse. Once `%resource` can be set separately,
 *   evaluate item expressions with the item as the base and the QuestionnaireResponse as the
 *   resource, then remove this variable and [fhirPathFor].
 */
private const val CONTEXT_VARIABLE = "_context"

/** `%context` in its plain and delimited forms, and the string literals and comments to skip. */
private val contextReferenceRegex =
  Regex("""'(?:\\.|[^'\\])*'|//[^\n]*|/\*[\s\S]*?\*/|%(?:context\b|'context'|`context`)""")

/** Returns this expression's FHIRPath, pointing `%context` at the bound item when there is one. */
private fun Expression.fhirPathFor(variables: Map<String, Any?>): String {
  val fhirPath = expression?.value ?: ""
  if (CONTEXT_VARIABLE !in variables) return fhirPath
  return contextReferenceRegex.replace(fhirPath) {
    if (it.value.startsWith("%")) "%$CONTEXT_VARIABLE" else it.value
  }
}
