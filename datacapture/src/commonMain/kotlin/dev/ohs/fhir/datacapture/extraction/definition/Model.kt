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

import dev.ohs.fhir.datacapture.extraction.EntryExpressions
import dev.ohs.fhir.datacapture.extraction.ExtractionOutcome
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.datacapture.extraction.OmittedCondition
import dev.ohs.fhir.datacapture.extraction.canonicalMatches
import dev.ohs.fhir.datacapture.extraction.tree.FhirElementNode
import dev.ohs.fhir.datacapture.extraction.tree.isChoiceVariantOf
import dev.ohs.fhir.model.r4.Expression
import dev.ohs.fhir.model.r4.Extension
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse

/**
 * A parsed `definitionExtract` extension: on the Questionnaire or on an item, it extracts one
 * resource of the resource type or profile its [definition] canonical names. [entryExpressions]
 * give the entry's `fullUrl` and conditional request headers.
 */
internal data class DefinitionExtract(
  val definition: String,
  val entryExpressions: EntryExpressions,
)

/**
 * A parsed `definitionExtractValue` extension: writes a fixed value, or the result of a FHIRPath
 * expression, into the element its [definition] names, in a resource extracted for that
 * definition's canonical.
 */
internal data class DefinitionExtractValue(
  val definition: String,
  val expression: Expression?,
  val fixedValue: Extension.Value?,
) {
  /** The extension's `definition` parsed, when it is for [canonical]; null otherwise. */
  fun definitionFor(canonical: String): ParsedDefinition? =
    parseDefinitionMatching(definition, canonical)
}

/**
 * A parsed `Questionnaire.item.definition` or `definitionExtractValue.definition`:
 * `<canonical>#<element id>`, e.g.
 * `http://hl7.org/fhir/StructureDefinition/Patient#Patient.name.family`.
 */
internal data class ParsedDefinition(
  /** The canonical before `#`: a resource type or profile. */
  val canonical: String,
  /** The first part of the element id, e.g. `Patient`. */
  val resourceType: String,
  /**
   * The rest of the element id as JSON field names, e.g. `[name, family]`. Slice names are dropped
   * and choice elements resolved, see [parseDefinition].
   */
  val elementPath: List<String>,
  /** The first extension slice on the path, e.g. `extension:birthPlace`; null when it has none. */
  val extensionSlice: String? = null,
)

/**
 * One instance of a Questionnaire item in the QuestionnaireResponse: the item with one of its
 * response items, and the instances of its child items. Built by
 * [alignQuestionnaireItemsWithResponseItems].
 *
 * Each repetition of a repeating group is its own instance. A repeating question is one instance
 * holding all its answers, which are written together, with one [answerInstances] entry per answer:
 * each extracts its own resources and holds the items nested under its answer.
 */
internal class ItemInstance(
  val questionnaireItem: Questionnaire.Item,
  val responseItem: QuestionnaireResponse.Item,
  /** Aligned child items. Empty for a repeating question: they belong to [answerInstances]. */
  val children: List<ItemInstance>,
  /** For a repeating question, one instance per answer; otherwise empty. */
  val answerInstances: List<ItemInstance>,
  /**
   * `extractAllocateId` variables declared on [questionnaireItem], allocated once for this instance
   * (repetition or answer) so the entry `fullUrl` and every expression evaluated within the
   * instance resolve to the same id.
   */
  val allocateIds: Map<String, String>,
) {
  /**
   * For a repeating question that declares `extractAllocateId`, each answer's variables. Empty
   * otherwise. The item's own expressions cover all answers, so they see every answer's ids.
   */
  val answerAllocateIds: List<Map<String, String>>
    get() = answerInstances.map { it.allocateIds }.filter { it.isNotEmpty() }

  /**
   * The instances that extract item-level resources and hold child items: [answerInstances] for a
   * repeating question, else this instance.
   */
  val answerInstancesOrSelf: List<ItemInstance>
    get() = answerInstances.ifEmpty { listOf(this) }

  /** The `definitionExtract` extensions declared on the item. */
  val definitionExtracts: List<DefinitionExtract> by lazy { questionnaireItem.definitionExtracts }

  /** The `definitionExtractValue` extensions declared on the item. */
  val definitionExtractValues: List<DefinitionExtractValue> by lazy {
    questionnaireItem.extension.definitionExtractValues
  }

  /**
   * The item's `definition` parsed, when it is for [canonical]; null otherwise. `item.definition`
   * may link to any definition, e.g. a DataElement, so a definition for another canonical is not
   * parsed.
   */
  fun definitionFor(canonical: String): ParsedDefinition? =
    questionnaireItem.definition?.value?.let { parseDefinitionMatching(it, canonical) }

  /** True when this instance, or an item below it, has an answer value. */
  val hasAnswerValueInTree: Boolean by lazy {
    hasOwnAnswerValue ||
      children.any { it.hasAnswerValueInTree } ||
      answerInstances.any { it.hasAnswerValueInTree }
  }

  /** True when this instance itself has an answer value. */
  private val hasOwnAnswerValue: Boolean
    get() = responseItem.answer.any { it.value != null }

  /**
   * True when this item has an answer for the resource a `definitionExtract` for [canonical] on it
   * would create. SDC extracts an item-level resource only "if there are answers to that item".
   * Answers below a descendant that extracts a resource of its own belong to that resource, so they
   * count only when an item there writes into [canonical], by its `definition` or a
   * `definitionExtractValue`. Otherwise a group whose only answers are for a nested resource would
   * extract a resource without any answer.
   */
  fun hasAnswersForResource(canonical: String): Boolean =
    hasAnswersForResource(canonical, insideNestedResource = false)

  private fun hasAnswersForResource(canonical: String, insideNestedResource: Boolean): Boolean {
    val counts =
      if (insideNestedResource) {
        // A group's `definition` alone writes nothing, so only an answer or a value counts.
        (hasOwnAnswerValue && definitionFor(canonical) != null) ||
          (hasAnswerValueInTree &&
            definitionExtractValues.any { it.definitionFor(canonical) != null })
      } else {
        hasOwnAnswerValue
      }
    if (counts) {
      return true
    }
    return answerInstances.any { it.hasAnswersForResource(canonical, insideNestedResource) } ||
      children.any { child ->
        // A child that extracts its own resource for the same canonical is not written into this
        // one.
        !child.startsOwnScopeFor(canonical) &&
          child.hasAnswersForResource(
            canonical,
            insideNestedResource = insideNestedResource || child.definitionExtracts.isNotEmpty(),
          )
      }
  }

  /**
   * True when this item declares its own `definitionExtract` for [canonical]. Such an item extracts
   * a separate resource, so it is not written into an enclosing resource for the same canonical.
   */
  fun startsOwnScopeFor(canonical: String): Boolean =
    definitionExtracts.any { canonicalMatches(it.definition, canonical) }
}

/**
 * One call of [DefinitionExtractionEngine.extractWithOutcome]: its inputs, shared by every resource
 * it extracts, the `fullUrl`s of the resources it had to leave out, and the conditional request
 * headers it left out.
 */
internal class ExtractionRun(
  val questionnaire: Questionnaire,
  val questionnaireResponse: QuestionnaireResponse,
  val resolveProfileResourceType: ((String) -> String?)?,
) {
  /**
   * The `fullUrl`s of resources that could not be built and were left out of the Bundle, see
   * [requireNoReferenceToDroppedEntries].
   */
  val droppedFullUrls = mutableListOf<String>()

  /** The conditional request headers left out of the extracted entries, see [ExtractionOutcome]. */
  val omittedConditions = mutableListOf<OmittedCondition>()
}

/**
 * The resource being built for one `definitionExtract` extension: its canonical, its resource type
 * and its root element. It also records which single-value elements were written, to fail on
 * several answers for one of them.
 */
internal class ExtractedResource(
  val canonical: String,
  val resourceType: String,
  val root: ElementAnchor,
) {
  private val groupInstancesByElement =
    mutableMapOf<FhirElementNode, MutableMap<String, ItemInstance>>()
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
  fun requireWritable(definition: ParsedDefinition) {
    require(definition.resourceType == resourceType) {
      "Element id of resource type '${definition.resourceType}' cannot be written into a " +
        "$resourceType for '$canonical'."
    }
    require(definition.extensionSlice == null) {
      "Extension slice '${definition.extensionSlice}' is not supported: its url is not known."
    }
  }

  /**
   * Records that the group instance [group] is written into the element at [anchor], which its
   * `definition` names, and fails if another repetition of the same group already is.
   *
   * @throws InvalidExtractionInputException if another repetition of the same group already is. The
   *   repetitions share the element only when it holds a single value, so each would overwrite the
   *   other; SDC treats several values for a single-value element as an error.
   */
  fun recordGroupElement(anchor: ElementAnchor, group: ItemInstance) {
    val linkId = group.questionnaireItem.linkId.value.orEmpty()
    val other =
      groupInstancesByElement.getOrPut(anchor.node) { mutableMapOf() }.getOrPut(linkId) { group }
    if (other !== group) {
      throw InvalidExtractionInputException(
        "Element '${anchor.path.toDottedPath()}' holds a single value but group '$linkId' has " +
          "several repetitions."
      )
    }
  }

  /**
   * Checks that no answers were written yet into the single-value field [fieldName] of [element].
   * For a choice element, [fieldName] is the variant to write (`valueQuantity`) and [choiceName]
   * the element's name (`value`). [elementPath] names the element in the error message.
   *
   * @throws InvalidExtractionInputException if answers were already written into the field by
   *   another item, or by another response item of the same item. For a choice element, an answer
   *   written into any of its variants counts. Together they are several answers for a single-value
   *   element.
   */
  fun requireUnansweredSingleValueField(
    element: FhirElementNode,
    fieldName: String,
    choiceName: String?,
    elementPath: List<String>,
  ) {
    val fields = answeredSingleValueFields[element].orEmpty()
    val choices = answeredChoices[element].orEmpty()
    val isAnswered =
      fieldName in fields ||
        choices.any { fieldName.isChoiceVariantOf(it) } ||
        (choiceName != null && fields.any { it.isChoiceVariantOf(choiceName) })
    if (isAnswered) {
      throw InvalidExtractionInputException(
        "Element '${elementPath.toDottedPath()}' holds a single value but received answers from " +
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

/**
 * An element of the resource being built, at [path] below the resource, that items and values are
 * written from. A group anchors the items below it at the element its `definition` names, so that
 * their answers go into that one element; the resource itself is the outermost anchor.
 *
 * [parent] is the anchor of the enclosing element, null for the resource.
 */
internal class ElementAnchor(
  val path: List<String>,
  val node: FhirElementNode,
  val parent: ElementAnchor? = null,
) {
  /**
   * This anchor or its nearest ancestor whose element contains [path]. An item whose definition is
   * outside its parent's element (e.g. `Patient.contact.gender` in a `Patient.contact.name` group)
   * is written from their common ancestor, per the SDC mapping table; at worst, the resource.
   */
  fun nearestAnchorContaining(path: List<String>): ElementAnchor {
    var anchor = this
    while (!path.startsWithPath(anchor.path)) {
      anchor = anchor.parent ?: break
    }
    return anchor
  }
}
