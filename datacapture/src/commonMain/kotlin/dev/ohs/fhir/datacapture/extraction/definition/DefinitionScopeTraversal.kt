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
 * extracted: SDC asks for extraction errors to be logged and for processing to continue.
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
  try {
    writeItemIntoResourceOrThrow(item, resource, extraction, inheritedAllocateIds, parentAnchor)
  } catch (exception: InvalidExtractionInputException) {
    throw exception
  } catch (exception: Exception) {
    Logger.w(
      "Skipping item '${item.questionnaireItem.linkId.value.orEmpty()}' in definition-based " +
        "extraction because it could not be written.",
      exception,
    )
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
  val questionnaireItem = item.questionnaireItem
  val allocateIds = inheritedAllocateIds + item.allocateIds
  val definition = item.definitionFor(resource.canonical)
  definition?.let(resource::requireWritable)
  if (definition?.elementPath?.isEmpty() == true && !questionnaireItem.isGroup) {
    throw InvalidExtractionInputException(
      "Question '${questionnaireItem.linkId.value.orEmpty()}' has definition " +
        "'${questionnaireItem.definition?.value}', which names a resource and not one of its " +
        "elements."
    )
  }
  val anchorPath = definition?.let { itemAnchorPath(questionnaireItem, it.elementPath) }
  // A child whose definition is not under its parent group's path (e.g. `Patient.birthDate` inside
  // a `Patient.name` group) is anchored at their nearest common ancestor instead.
  val baseAnchor = anchorPath?.let(parentAnchor::nearestAnchorContaining) ?: parentAnchor

  // Several answers to a single-value element under a list element, e.g. a repeating
  // `Patient.identifier.value`: each answer gets its own list element, with the item's values and
  // child items, as if it were a repetition.
  val sampleAnswerValue = item.responseItem.answer.firstNotNullOfOrNull { it.elementValue }
  val repeatedListParentPath =
    if (definition != null && sampleAnswerValue != null && item.answerInstances.size > 1) {
      repeatedListElementParentPath(baseAnchor, definition.elementPath, sampleAnswerValue)
    } else {
      null
    }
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
      if (questionnaireItem.isGroup) resource.recordGroupElement(anchor, item)
      anchor
    }

  if (!questionnaireItem.isGroup && definition != null) {
    val answerValues = item.responseItem.answer.mapNotNull { it.elementValue }
    if (answerValues.isNotEmpty()) {
      writeValues(
        anchor = directAnchor ?: resource.root,
        elementPath = definition.elementPath,
        values = answerValues,
        answersOf = resource,
      )
    }
  }

  applyDefinitionExtractValues(
    extractValues = item.definitionExtractValues,
    resource = resource,
    context =
      ExpressionContext(
        extraction = extraction,
        base = item.responseItem,
        questionnaireItem = questionnaireItem,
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
