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

import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.datacapture.extraction.tree.FhirElementNode
import dev.ohs.fhir.model.r4.Expression
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse

/**
 * Represents one `definitionExtract` directive that initiates extraction of a resource instance.
 *
 * In the SDC definition-extract specification, this directive declares the resource/profile being
 * created for the current scope and can also supply expressions for `Bundle.entry.fullUrl` and
 * `Bundle.entry.request` metadata.
 */
internal data class DefinitionExtractConfig(
  val definition: String,
  val fullUrlExpression: String?,
  val ifNoneMatchExpression: String?,
  val ifModifiedSinceExpression: String?,
  val ifMatchExpression: String?,
  val ifNoneExistExpression: String?,
)

/**
 * Represents one `definitionExtractValue` directive in the current extraction scope.
 *
 * Per the SDC definition-extract specification, these directives populate a property in the
 * extracted resource using either a fixed value or a calculated FHIRPath expression, provided the
 * directive's canonical definition matches the active `definitionExtract` scope.
 */
internal data class DefinitionExtractValueConfig(
  val definition: String,
  val expression: Expression?,
  val fixedValue: Extension.Value?,
) {
  /** The directive's `definition` parsed, when it is for [canonical]; null otherwise. */
  fun definitionFor(canonical: String): DefinitionPath? =
    parseDefinitionPathFor(definition, canonical)
}

/**
 * Parsed form of a `Questionnaire.item.definition` or `definitionExtractValue.definition`.
 *
 * The definition-extract specification treats the part before `#` as the scoped
 * StructureDefinition/profile canonical and the part after `#` as the element id/path that should
 * be populated in the extracted resource.
 */
internal data class DefinitionPath(
  val canonical: String,
  val resourceType: String,
  val pathSegments: List<String>,
  /** The first extension slice on the path, e.g. `extension:birthPlace`; null when it has none. */
  val extensionSlice: String? = null,
)

/**
 * One Questionnaire item aligned with its QuestionnaireResponse item and child items.
 *
 * The definition-extract spec says traversal happens through the Questionnaire structure while
 * reading values from the QuestionnaireResponse. Each repetition of a repeating group is its own
 * pair. A repeating question is one pair holding all answers, used to write them together, with one
 * [answerInstances] pair per answer that starts scopes and owns the items nested under it. Built by
 * [alignQuestionnaireItemsWithResponseItems].
 */
internal class QuestionnaireItemResponsePair(
  val questionnaireItem: Questionnaire.Item,
  val responseItem: QuestionnaireResponse.Item,
  /** Aligned child items. Empty for a repeating question: they belong to [answerInstances]. */
  val children: List<QuestionnaireItemResponsePair>,
  /** For a repeating question, one pair per answer; otherwise empty. */
  val answerInstances: List<QuestionnaireItemResponsePair>,
  /**
   * `extractAllocateId` variables declared on [questionnaireItem], allocated once for this instance
   * (repetition or answer) so the entry `fullUrl` and every expression evaluated within the
   * instance resolve to the same id.
   */
  val allocatedIds: Map<String, String>,
) {
  /**
   * For a repeating question that declares `extractAllocateId`, each answer's variables. Empty
   * otherwise. The item's own expressions cover all answers, so they see every answer's ids.
   */
  val answerAllocatedIds: List<Map<String, String>>
    get() = answerInstances.map { it.allocatedIds }.filter { it.isNotEmpty() }

  /** The instances that start scopes and own child items: [answerInstances], or this pair. */
  val scopeInstances: List<QuestionnaireItemResponsePair>
    get() = answerInstances.ifEmpty { listOf(this) }

  val definitionExtracts: List<DefinitionExtractConfig> by lazy {
    questionnaireItem.definitionExtractExtensions
  }

  val definitionExtractValues: List<DefinitionExtractValueConfig> by lazy {
    questionnaireItem.extension.definitionExtractValueDefinitions
  }

  /**
   * The item's `definition` parsed, when it is for [canonical]; null otherwise. `item.definition`
   * may link to any definition, e.g. a DataElement, so a definition for another canonical is not
   * parsed.
   */
  fun definitionPathFor(canonical: String): DefinitionPath? =
    questionnaireItem.definition?.value?.let { parseDefinitionPathFor(it, canonical) }

  /** True when this item, or an item below it, has an answer value. */
  val hasContent: Boolean by lazy {
    hasAnswerValue || children.any { it.hasContent } || answerInstances.any { it.hasContent }
  }

  private val hasAnswerValue: Boolean
    get() = responseItem.answer.any { it.value != null }

  /**
   * True when this item has an answer for the resource a `definitionExtract` for [canonical] on it
   * would create. SDC extracts an item-level resource only "if there are answers to that item".
   * Answers below a descendant that starts a scope of its own belong to that descendant's resource,
   * so they count only when an item there writes into [canonical], by its `definition` or a
   * `definitionExtractValue`. Otherwise a group whose only answers are for a nested resource would
   * extract a resource without any answer.
   */
  fun hasContentForScope(canonical: String): Boolean =
    hasContentForScope(canonical, insideNestedScope = false)

  private fun hasContentForScope(canonical: String, insideNestedScope: Boolean): Boolean {
    val counts =
      if (insideNestedScope) {
        // A group's `definition` alone writes nothing, so only an answer or a value counts.
        (hasAnswerValue && definitionPathFor(canonical) != null) ||
          (hasContent && definitionExtractValues.any { it.definitionFor(canonical) != null })
      } else {
        hasAnswerValue
      }
    if (counts) {
      return true
    }
    return answerInstances.any { it.hasContentForScope(canonical, insideNestedScope) } ||
      children.any { child ->
        // A child scope for the same canonical is never walked for this resource.
        !child.startsOwnScopeFor(canonical) &&
          child.hasContentForScope(
            canonical,
            insideNestedScope = insideNestedScope || child.definitionExtracts.isNotEmpty(),
          )
      }
  }

  /**
   * True when this item declares its own `definitionExtract` for [canonical]. Such an item creates
   * a separate resource, so an enclosing scope for the same canonical must not walk into it.
   */
  fun startsOwnScopeFor(canonical: String): Boolean =
    definitionExtracts.any { canonicalMatches(it.definition, canonical) }
}

/** Inputs shared by every scope of one extraction. */
internal class ExtractionInputs(
  val questionnaire: Questionnaire,
  val questionnaireResponse: QuestionnaireResponse,
  val resolveProfileResourceType: ((String) -> String?)?,
) {
  /**
   * The `fullUrl`s of resources that could not be built and were left out of the Bundle, see
   * [requireNoReferenceToDroppedEntries].
   */
  val droppedFullUrls = mutableListOf<String>()
}

/** The resource built for one `definitionExtract` scope: its canonical and its root node. */
internal class ScopeResource(
  val canonical: String,
  val resourceType: String,
  val root: AnchorContext,
) {
  private val groupInstancesByElement =
    mutableMapOf<FhirElementNode, MutableMap<String, QuestionnaireItemResponsePair>>()
  private val answeredSingleValueFields = mutableMapOf<FhirElementNode, MutableSet<String>>()
  private val answeredChoices = mutableMapOf<FhirElementNode, MutableSet<String>>()

  /**
   * Checks that the element [definition] names can be written into this resource.
   *
   * @throws IllegalArgumentException if its element id names another resource type, e.g.
   *   `Person.name.family` in a definition for the Patient canonical, or goes through an extension
   *   slice, whose url is defined by a profile this extractor does not read. Its item or value is
   *   then skipped.
   */
  fun requireWritable(definition: DefinitionPath) {
    require(definition.resourceType == resourceType) {
      "Element id of resource type '${definition.resourceType}' cannot be written into a " +
        "$resourceType for '$canonical'."
    }
    require(definition.extensionSlice == null) {
      "Extension slice '${definition.extensionSlice}' is not supported: its url is not known."
    }
  }

  /**
   * Records that the group instance [pair] is written into the element at [anchor], which its
   * `definition` names.
   *
   * @throws InvalidExtractionInputException if another repetition of the same group already is. The
   *   repetitions share the element only when it holds a single value, so each would overwrite the
   *   other; SDC treats several values for a single-value element as an error.
   */
  fun claimGroupElement(anchor: AnchorContext, pair: QuestionnaireItemResponsePair) {
    val linkId = pair.questionnaireItem.linkId.value.orEmpty()
    val other =
      groupInstancesByElement.getOrPut(anchor.node) { mutableMapOf() }.getOrPut(linkId) { pair }
    if (other !== pair) {
      throw InvalidExtractionInputException(
        "Element '${anchor.path.joinToString(".")}' holds a single value but group '$linkId' has " +
          "several repetitions."
      )
    }
  }

  /**
   * Checks that no answers were written yet into the single-value field [fieldName] of [element].
   * For a choice element, [fieldName] is the variant to write (`valueQuantity`) and [choiceName]
   * the element's name (`value`).
   *
   * @throws InvalidExtractionInputException if answers of another item, or of another response item
   *   for the same item, already were, also as another variant of the same choice: together they
   *   are several answers for a single-value element.
   */
  fun requireUnansweredSingleValueField(
    element: FhirElementNode,
    fieldName: String,
    choiceName: String?,
    fullPath: List<String>,
  ) {
    val fields = answeredSingleValueFields[element].orEmpty()
    val choices = answeredChoices[element].orEmpty()
    val isAnswered =
      fieldName in fields ||
        choices.any { fieldName.isChoiceVariantOf(it) } ||
        (choiceName != null && fields.any { it.isChoiceVariantOf(choiceName) })
    if (isAnswered) {
      throw InvalidExtractionInputException(
        "Element '${fullPath.joinToString(".")}' holds a single value but received answers from " +
          "several items."
      )
    }
  }

  /** Records that answers were written, see [requireUnansweredSingleValueField]. */
  fun markSingleValueFieldAnswered(
    element: FhirElementNode,
    fieldName: String,
    choiceName: String?,
  ) {
    answeredSingleValueFields.getOrPut(element) { mutableSetOf() } += fieldName
    choiceName?.let { answeredChoices.getOrPut(element) { mutableSetOf() } += it }
  }
}

/** True when this field name is a variant of the choice element [choiceName]: `valueQuantity`. */
private fun String.isChoiceVariantOf(choiceName: String): Boolean =
  length > choiceName.length && startsWith(choiceName) && this[choiceName.length].isUpperCase()

/**
 * Tracks the current write location inside the resource being built for one extraction scope.
 *
 * As the definition-extract rules walk group items, repeated collections, and descendant
 * definitions, the engine needs to remember which element being built corresponds to the current
 * resource path anchor. [parent] is the anchor of the enclosing element, null for the resource.
 */
internal class AnchorContext(
  val path: List<String>,
  val node: FhirElementNode,
  val parent: AnchorContext? = null,
) {
  /**
   * This anchor or its nearest ancestor whose element contains [path]. An item whose definition is
   * outside its parent's element (e.g. `Patient.contact.gender` in a `Patient.contact.name` group)
   * is written from their common ancestor, per the SDC mapping table; at worst, the resource.
   */
  fun nearestAnchorContaining(path: List<String>): AnchorContext {
    var anchor = this
    while (!path.startsWithPath(anchor.path)) {
      anchor = anchor.parent ?: break
    }
    return anchor
  }
}
