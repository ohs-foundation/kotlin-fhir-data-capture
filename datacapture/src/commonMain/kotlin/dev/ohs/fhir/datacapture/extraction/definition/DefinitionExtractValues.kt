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

/**
 * Writes the `definitionExtractValue` extensions in [extractValues] that are for [resource]'s
 * canonical into [resource]. Each writes its fixed value, or the result of its FHIRPath expression
 * evaluated in [context], into the element its `definition` names. An extension whose value cannot
 * be written, e.g. a value of a type the element does not take, is logged and skipped, see
 * [skipOnError]; the rest of the resource is still extracted.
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
  val writer = ExtractValueWriter(directAnchor ?: parentAnchor)
  for (extractValue in extractValues) {
    val definition = extractValue.definitionFor(resource.canonical) ?: continue
    skipOnError({
      "Skipping definitionExtractValue '${extractValue.definition}' because its value could not " +
        "be written."
    }) {
      resource.requireWritable(definition)
      val values =
        extractValue.expression?.expression?.value?.let(context::evaluate)
          ?: listOfNotNull(extractValue.fixedValue?.elementValue)
      if (values.isNotEmpty()) {
        writer.write(definition.elementPath, values)
      }
    }
  }
}

/**
 * Writes the `definitionExtractValue` values of one item, starting from [startAnchor], so that
 * values below the same list element share one new element.
 *
 * An element created for an earlier value is reused by a later one below it, e.g. the Identifier
 * created for `identifier.system` takes `identifier.value`, unless a value already wrote that same
 * path through it: a second `identifier.system` gets a new Identifier.
 */
private class ExtractValueWriter(private val startAnchor: ElementAnchor) {
  private val createdAnchors = mutableListOf<ElementAnchor>()
  private val writtenPaths = mutableSetOf<Pair<ElementAnchor, List<String>>>()

  fun write(elementPath: List<String>, values: List<Any>) {
    val ancestor = startAnchor.nearestAnchorContaining(elementPath)
    val target =
      if (ancestor.path == elementPath) {
        // The anchor's own element, e.g. a fixed Identifier on a group mapped to that element.
        ancestor
      } else {
        reuseOrCreateAnchor(ancestor, elementPath)
      }
    writeValues(target, elementPath, values)
    generateSequence(target) { it.parent }
      .takeWhile { it !== ancestor }
      .forEach { writtenPaths += it to elementPath }
  }

  /** The anchor to write [elementPath] from: below [ancestor], reused or created. */
  private fun reuseOrCreateAnchor(
    ancestor: ElementAnchor,
    elementPath: List<String>,
  ): ElementAnchor {
    val anchorPath = valueAnchorPath(elementPath)
    val reusable =
      createdAnchors
        .filter {
          it.path.size > ancestor.path.size &&
            anchorPath.startsWithPath(it.path) &&
            (it to elementPath) !in writtenPaths
        }
        .maxByOrNull { it.path.size }
    val created = extendAnchor(reusable ?: ancestor, anchorPath)
    var anchor: ElementAnchor? = created
    while (anchor != null && anchor !== ancestor && anchor !in createdAnchors) {
      createdAnchors += anchor
      anchor = anchor.parent
    }
    return created
  }
}
