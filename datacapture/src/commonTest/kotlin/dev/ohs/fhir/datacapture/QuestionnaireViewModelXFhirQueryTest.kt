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
package dev.ohs.fhir.datacapture

import dev.ohs.fhir.model.r4.Medication
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

/**
 * Checks how many times the view model sends an x-fhir-query to the [XFhirQueryResolver] when
 * several items use the same query.
 */
class QuestionnaireViewModelXFhirQueryTest {
  private val resolved = mutableListOf<String>()
  private val config =
    DataCaptureConfig(
      xFhirQueryResolver =
        XFhirQueryResolver { query ->
          resolved += query
          listOf(Medication(), Medication())
        }
    )

  @BeforeTest
  fun setUp() {
    setTestMainDispatcher()
  }

  @AfterTest
  fun tearDown() {
    resetTestMainDispatcher()
  }

  @Test
  fun calculatedItemsUsingTheSameQuery_shouldResolveItOnce() = runTest {
    val viewModel = viewModel(CALCULATED_ITEMS_QUESTIONNAIRE)
    viewModel.questionnaireStateFlow.first { it.displayMode !is DisplayMode.InitMode }

    assertEquals(listOf("Medication?code=123"), resolved)
    assertEquals(listOf(2, 4, 6), viewModel.integerAnswers("a", "b", "c"))
  }

  @Test
  fun repeatedGroupInstancesUsingTheSameQuery_shouldResolveItOnce() = runTest {
    viewModel(REPEATED_GROUP_QUESTIONNAIRE, REPEATED_GROUP_RESPONSE).questionnaireStateFlow.first {
      it.displayMode !is DisplayMode.InitMode
    }

    assertEquals(listOf("Medication?code=123"), resolved)
  }

  @Test
  fun itemsUsingDifferentQueries_shouldResolveEachOnce() = runTest {
    viewModel(DIFFERENT_QUERIES_QUESTIONNAIRE).questionnaireStateFlow.first {
      it.displayMode !is DisplayMode.InitMode
    }

    assertEquals(listOf("Medication?code=x", "Medication?code=y"), resolved.sorted())
  }

  private fun viewModel(questionnaire: String, response: String? = null) =
    QuestionnaireViewModel(
      buildMap {
        put(EXTRA_QUESTIONNAIRE_JSON_STRING, questionnaire)
        response?.let { put(EXTRA_QUESTIONNAIRE_RESPONSE_JSON_STRING, it) }
      },
      config,
    )

  private suspend fun QuestionnaireViewModel.integerAnswers(vararg linkIds: String) =
    getQuestionnaireResponse().item.let { items ->
      linkIds.map { linkId ->
        items.single { it.linkId.value == linkId }.answer.single().value?.asInteger()?.value?.value
      }
    }

  private companion object {
    /** `a`, `b` and `c` each multiply the number of Medications found by `stock`. */
    val CALCULATED_ITEMS_QUESTIONNAIRE =
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "extension": [
          {
            "url": "http://hl7.org/fhir/StructureDefinition/variable",
            "valueExpression": { "name": "stock", "language": "application/x-fhir-query", "expression": "Medication?code=123" }
          }
        ],
        "item": [
          ${listOf("a" to 1, "b" to 2, "c" to 3).joinToString(",") { (linkId, factor) ->
        """
          {
            "linkId": "$linkId",
            "type": "integer",
            "text": "$linkId",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                "valueExpression": { "language": "text/fhirpath", "expression": "%stock.entry.count() * $factor" }
              }
            ]
          }"""
      }}
        ]
      }
      """
        .trimIndent()

    /** Each instance's `note` is shown when `stock` finds Medications. */
    val REPEATED_GROUP_QUESTIONNAIRE =
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "extension": [ { "url": "http://hl7.org/fhir/StructureDefinition/variable", "valueExpression": { "name": "stock", "language": "application/x-fhir-query", "expression": "Medication?code=123" } } ],
        "item": [
          {
            "linkId": "group",
            "type": "group",
            "repeats": true,
            "text": "Group",
            "item": [
              { "linkId": "note", "type": "string", "text": "Note", "extension": [ { "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-enableWhenExpression", "valueExpression": { "language": "text/fhirpath", "expression": "%stock.entry.exists()" } } ] }
            ]
          }
        ]
      }
      """
        .trimIndent()

    val REPEATED_GROUP_RESPONSE =
      """
      {
        "resourceType": "QuestionnaireResponse",
        "status": "in-progress",
        "item": [
          { "linkId": "group", "item": [ { "linkId": "note" } ] },
          { "linkId": "group", "item": [ { "linkId": "note" } ] },
          { "linkId": "group", "item": [ { "linkId": "note" } ] }
        ]
      }
      """
        .trimIndent()

    /** `first` and `third` are shown when `x` finds Medications, `second` when `y` does. */
    val DIFFERENT_QUERIES_QUESTIONNAIRE =
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "extension": [ { "url": "http://hl7.org/fhir/StructureDefinition/variable", "valueExpression": { "name": "x", "language": "application/x-fhir-query", "expression": "Medication?code=x" } }, { "url": "http://hl7.org/fhir/StructureDefinition/variable", "valueExpression": { "name": "y", "language": "application/x-fhir-query", "expression": "Medication?code=y" } } ],
        "item": [
          { "linkId": "first", "type": "string", "text": "First", "extension": [ { "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-enableWhenExpression", "valueExpression": { "language": "text/fhirpath", "expression": "%x.entry.exists()" } } ] },
          { "linkId": "second", "type": "string", "text": "Second", "extension": [ { "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-enableWhenExpression", "valueExpression": { "language": "text/fhirpath", "expression": "%y.entry.exists()" } } ] },
          { "linkId": "third", "type": "string", "text": "Third", "extension": [ { "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-enableWhenExpression", "valueExpression": { "language": "text/fhirpath", "expression": "%x.entry.exists()" } } ] }
        ]
      }
      """
        .trimIndent()
  }
}
