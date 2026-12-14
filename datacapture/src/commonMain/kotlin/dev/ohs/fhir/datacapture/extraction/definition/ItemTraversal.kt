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

import dev.ohs.fhir.datacapture.extensions.elementValue
import dev.ohs.fhir.datacapture.extensions.isGroup
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException
import dev.ohs.fhir.model.r4.Bundle

/**
 * Extracts the entries of the `definitionExtract` extensions declared on [items] and on the items
 * below them.
 *
 * SDC extracts an item-level resource only when the item has answers for it (see
 * [ItemInstance.hasAnswersForResource]), and one resource per repetition of a repeating item. Each
 * item instance's `extractAllocateId` variables are added to [inheritedAllocateIds] for the items
 * below it.
 */
internal fun extractItemLevelEntries(
  items: List<ItemInstance>,
  extraction: ExtractionRun,
  inheritedAllocateIds: Map<String, String>,
): List<Bundle.Entry> =
  items.flatMap { item ->
    item.answerInstancesOrSelf.flatMap { instance ->
      val allocateIds = inheritedAllocateIds + instance.allocateIds
      extractEntriesDeclaredOn(instance, extraction, allocateIds) +
        extractItemLevelEntries(instance.children, extraction, allocateIds)
    }
  }

private fun extractEntriesDeclaredOn(
  instance: ItemInstance,
  extraction: ExtractionRun,
  allocateIds: Map<String, String>,
): List<Bundle.Entry> {
  val context =
    ExpressionContext(
      extraction = extraction,
      base = instance.responseItem,
      questionnaireItem = instance.questionnaireItem,
      allocateIds = allocateIds,
    )
  return instance.definitionExtracts.mapNotNull { definitionExtract ->
    if (!instance.hasAnswersForResource(definitionExtract.definition)) {
      return@mapNotNull null
    }
    extractEntryOrNull(
      definitionExtract,
      context,
      listOf(instance),
      description =
        "item '${instance.questionnaireItem.linkId.value.orEmpty()}' definition " +
          "'${definitionExtract.definition}'",
    )
  }
}

/**
 * Writes [item] and the items below it into [resource], starting from [parentAnchor].
 *
 * When the item's `definition` is for the resource's canonical, its answers are written into the
 * element it names. A group's element becomes the anchor of the items below it, so that their
 * answers go into the same element, e.g. one `Patient.contact` per repetition of a contact group.
 * Items without answers are skipped.
 *
 * An item that cannot be written, e.g. because its `definition` names an element that does not
 * exist, is logged and skipped with the items below it, and the rest of the resource is still
 * extracted, see [skipOnError].
 */
internal fun writeItemIntoResource(
  item: ItemInstance,
  resource: ExtractedResource,
  extraction: ExtractionRun,
  inheritedAllocateIds: Map<String, String>,
  parentAnchor: ElementAnchor,
) {
  if (!item.hasAnswerValueInTree) {
    return
  }
  skipOnError({
    "Skipping item '${item.questionnaireItem.linkId.value.orEmpty()}' in definition-based " +
      "extraction because it could not be written."
  }) {
    writeItemIntoResourceOrThrow(item, resource, extraction, inheritedAllocateIds, parentAnchor)
  }
}

/** [writeItemIntoResource] without its checks: throws when the item cannot be written. */
private fun writeItemIntoResourceOrThrow(
  item: ItemInstance,
  resource: ExtractedResource,
  extraction: ExtractionRun,
  inheritedAllocateIds: Map<String, String>,
  parentAnchor: ElementAnchor,
) {
  val definition = item.writableDefinitionFor(resource)
  val anchorPath = definition?.let { itemAnchorPath(item.questionnaireItem, it.elementPath) }
  // A child whose definition is not under its parent group's path (e.g. `Patient.birthDate` inside
  // a `Patient.name` group) is anchored at their nearest common ancestor instead.
  val baseAnchor = anchorPath?.let(parentAnchor::nearestAnchorContaining) ?: parentAnchor

  val repeatedListParentPath = definition?.let { item.repeatedListParentPath(it, baseAnchor) }
  if (repeatedListParentPath != null) {
    // Only the last list element repeats: the answers share the elements above it.
    val sharedAnchor = extendAnchor(baseAnchor, repeatedListParentPath)
    for (answerInstance in item.answerInstances) {
      writeItemIntoResource(
        answerInstance,
        resource,
        extraction,
        inheritedAllocateIds,
        sharedAnchor,
      )
    }
    return
  }

  val directAnchor =
    anchorPath?.let {
      val anchor = if (it == baseAnchor.path) baseAnchor else extendAnchor(baseAnchor, it)
      if (item.questionnaireItem.isGroup) resource.recordGroupElement(anchor, item)
      anchor
    }
  if (definition != null) {
    item.writeAnswers(definition, resource, directAnchor ?: resource.root)
  }
  val allocateIds = inheritedAllocateIds + item.allocateIds
  applyDefinitionExtractValues(
    extractValues = item.definitionExtractValues,
    resource = resource,
    context =
      ExpressionContext(
        extraction = extraction,
        base = item.responseItem,
        questionnaireItem = item.questionnaireItem,
        allocateIds = allocateIds,
        answerAllocateIds = item.answerAllocateIds,
      ),
    parentAnchor = parentAnchor,
    directAnchor = directAnchor,
  )
  for (instance in item.answerInstancesOrSelf) {
    for (child in instance.children) {
      if (child.startsOwnScopeFor(resource.canonical)) continue
      writeItemIntoResource(
        item = child,
        resource = resource,
        extraction = extraction,
        inheritedAllocateIds = allocateIds + instance.allocateIds,
        parentAnchor = directAnchor ?: parentAnchor,
      )
    }
  }
}

/**
 * The item's `definition`, when it is for [resource]'s canonical; null otherwise.
 *
 * @throws IllegalArgumentException if [resource] cannot take the element, see
 *   [ExtractedResource.requireWritable]
 * @throws InvalidExtractionInputException if a question's `definition` names the resource rather
 *   than one of its elements
 */
private fun ItemInstance.writableDefinitionFor(resource: ExtractedResource): ParsedDefinition? {
  val definition = definitionFor(resource.canonical) ?: return null
  resource.requireWritable(definition)
  if (definition.elementPath.isEmpty() && !questionnaireItem.isGroup) {
    throw InvalidExtractionInputException(
      "Question '${questionnaireItem.linkId.value.orEmpty()}' has definition " +
        "'${questionnaireItem.definition?.value}', which names a resource and not one of its " +
        "elements."
    )
  }
  return definition
}

/**
 * For a repeating question with several answers whose [definition] ends in a single-value element
 * below a list element, e.g. `Patient.identifier.value`: the path of that list element, which each
 * answer gets its own copy of, with the item's values and child items, as if it were a repetition.
 * Null otherwise.
 */
private fun ItemInstance.repeatedListParentPath(
  definition: ParsedDefinition,
  anchor: ElementAnchor,
): List<String>? {
  if (answerInstances.size <= 1) return null
  val sampleAnswerValue =
    responseItem.answer.firstNotNullOfOrNull { it.elementValue } ?: return null
  return repeatedListElementParentPath(anchor, definition.elementPath, sampleAnswerValue)
}

/** Writes a question's answers into the element its [definition] names, from [anchor]. */
private fun ItemInstance.writeAnswers(
  definition: ParsedDefinition,
  resource: ExtractedResource,
  anchor: ElementAnchor,
) {
  if (questionnaireItem.isGroup) return
  val answerValues = responseItem.answer.mapNotNull { it.elementValue }
  if (answerValues.isNotEmpty()) {
    writeValues(anchor, definition.elementPath, answerValues, answersOf = resource)
  }
}
