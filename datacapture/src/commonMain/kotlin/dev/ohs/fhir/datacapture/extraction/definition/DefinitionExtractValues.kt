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

/**
 * Writes the `definitionExtractValue` extensions in [extractValues] that are for [resource]'s
 * canonical into [resource]. Each writes its fixed value, or the result of its FHIRPath expression
 * evaluated in [context], into the element its `definition` names. An extension whose value cannot
 * be written, e.g. a value of a type the element does not take, is logged and skipped; the rest of
 * the resource is still extracted.
 *
 * Each value is written from the nearest element that contains its path: [directAnchor] (the
 * element of the item that declares the extensions), else [parentAnchor] or an element above it.
 * Extensions of one item that write different properties below the same list element, e.g.
 * `Patient.identifier.system` and `Patient.identifier.value`, share one new element.
 */
internal fun applyDefinitionExtractValues(
  extractValues: List<DefinitionExtractValue>,
  resource: ExtractedResource,
  context: ExpressionContext,
  parentAnchor: ElementAnchor,
  directAnchor: ElementAnchor?,
) {
  // Elements created for earlier extensions of this item, and the paths each of them was written
  // through: a later extension reuses such an element, e.g. the Identifier created for
  // `identifier.system` takes `identifier.value`, unless it already wrote that same path.
  val createdAnchors = mutableListOf<ElementAnchor>()
  val writtenPaths = mutableSetOf<Pair<ElementAnchor, List<String>>>()
  extractValues.forEach { extractValue ->
    val definition = extractValue.definitionFor(resource.canonical) ?: return@forEach
    val elementPath = definition.elementPath
    try {
      resource.requireWritable(definition)
      val values =
        extractValue.expression?.expression?.value?.let(context::evaluate)
          ?: listOfNotNull(extractValue.fixedValue?.elementValue)
      if (values.isEmpty()) {
        return@forEach
      }
      val ancestor = (directAnchor ?: parentAnchor).nearestAnchorContaining(elementPath)
      val targetAnchor =
        if (ancestor.path == elementPath) {
          // The anchor's own element, e.g. a fixed Identifier on a group mapped to that element.
          ancestor
        } else {
          val anchorPath = valueAnchorPath(elementPath)
          val reusable =
            createdAnchors
              .filter {
                it.path.size > ancestor.path.size &&
                  anchorPath.startsWithPath(it.path) &&
                  (it to elementPath) !in writtenPaths
              }
              .maxByOrNull { it.path.size }
          extendAnchor(reusable ?: ancestor, anchorPath).also { created ->
            var anchor: ElementAnchor? = created
            while (anchor != null && anchor !== ancestor && anchor !in createdAnchors) {
              createdAnchors += anchor
              anchor = anchor.parent
            }
          }
        }
      writeValues(targetAnchor, elementPath, values)
      generateSequence(targetAnchor) { it.parent }
        .takeWhile { it !== ancestor }
        .forEach { writtenPaths += it to elementPath }
    } catch (exception: InvalidExtractionInputException) {
      throw exception
    } catch (exception: Exception) {
      // SDC: log the error and continue as if the extension produced no data.
      Logger.w(
        "Skipping definitionExtractValue '${extractValue.definition}' because its value could " +
          "not be written.",
        exception,
      )
    }
  }
}
