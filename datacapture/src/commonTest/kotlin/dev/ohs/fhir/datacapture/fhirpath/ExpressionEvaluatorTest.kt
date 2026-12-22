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
package dev.ohs.fhir.datacapture.fhirpath

import dev.ohs.fhir.datacapture.extensions.FhirR4String
import dev.ohs.fhir.model.r4.Enumeration
import dev.ohs.fhir.model.r4.Questionnaire
import dev.ohs.fhir.model.r4.QuestionnaireResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json

class ExpressionEvaluatorTest {
  private val json = Json {
    explicitNulls = false
    encodeDefaults = false
  }

  private val questionnaire: Questionnaire =
    json.decodeFromString(
      Questionnaire.serializer(),
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "extension": [
          {
            "url": "http://hl7.org/fhir/StructureDefinition/variable",
            "valueExpression": {
              "name": "weightKg",
              "language": "text/fhirpath",
              "expression": "%resource.repeat(item).where(linkId='weight').answer.value"
            }
          }
        ],
        "item": [
          { "linkId": "weight", "type": "decimal" },
          { "linkId": "height", "type": "decimal" },
          { "linkId": "notes", "type": "string" },
          {
            "linkId": "double-weight",
            "type": "decimal",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                "valueExpression": {
                  "language": "text/fhirpath",
                  "expression": "%resource.repeat(item).where(linkId='weight').answer.value * 2"
                }
              }
            ]
          },
          {
            "linkId": "bmi",
            "type": "decimal",
            "extension": [
              {
                "url": "http://hl7.org/fhir/StructureDefinition/variable",
                "valueExpression": {
                  "name": "heightM",
                  "language": "text/fhirpath",
                  "expression": "%resource.repeat(item).where(linkId='height').answer.value / 100"
                }
              },
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                "valueExpression": {
                  "language": "text/fhirpath",
                  "expression": "%weightKg / (%heightM * %heightM)"
                }
              }
            ]
          }
        ]
      }
      """
        .trimIndent(),
    )

  private val questionnaireResponse: QuestionnaireResponse =
    json.decodeFromString(
      QuestionnaireResponse.serializer(),
      """
      {
        "resourceType": "QuestionnaireResponse",
        "status": "in-progress",
        "item": [
          { "linkId": "weight", "answer": [{ "valueDecimal": 80 }] },
          { "linkId": "height", "answer": [{ "valueDecimal": 200 }] },
          { "linkId": "notes", "answer": [{ "valueString": "unrelated" }] },
          { "linkId": "double-weight" },
          { "linkId": "bmi" }
        ]
      }
      """
        .trimIndent(),
    )

  private val expressionEvaluator = ExpressionEvaluator(questionnaire, questionnaireResponse)

  private fun affectedLinkIdsWhenUpdating(linkId: String): List<String?> =
    expressionEvaluator
      .calculatedItemsAffectedBy(questionnaire.item.single { it.linkId.value == linkId })
      .map { it.linkId.value }

  /** `quad-weight` uses `double-weight`, which uses `weight`. The dependent item comes first. */
  private val chainedQuestionnaire: Questionnaire =
    json.decodeFromString(
      Questionnaire.serializer(),
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "item": [
          {
            "linkId": "quad-weight",
            "type": "decimal",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                "valueExpression": {
                  "language": "text/fhirpath",
                  "expression": "%resource.repeat(item).where(linkId='double-weight').answer.value * 2"
                }
              }
            ]
          },
          { "linkId": "weight", "type": "decimal" },
          {
            "linkId": "double-weight",
            "type": "decimal",
            "extension": [
              {
                "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                "valueExpression": {
                  "language": "text/fhirpath",
                  "expression": "%resource.repeat(item).where(linkId='weight').answer.value * 2"
                }
              }
            ]
          }
        ]
      }
      """
        .trimIndent(),
    )

  private val chainedExpressionEvaluator =
    ExpressionEvaluator(chainedQuestionnaire, QuestionnaireResponse(status = Enumeration()))

  @Test
  fun calculatedItemsAffectedBy_updatedItemReferencedDirectlyAndThroughVariable() = runTest {
    assertEquals(listOf("double-weight", "bmi"), affectedLinkIdsWhenUpdating("weight"))
  }

  @Test
  fun calculatedItemsAffectedBy_updatedItemReferencedThroughItemVariable() = runTest {
    assertEquals(listOf("bmi"), affectedLinkIdsWhenUpdating("height"))
  }

  @Test
  fun calculatedItemsAffectedBy_updatedItemNotReferenced_shouldNotRecalculate() = runTest {
    assertEquals(emptyList(), affectedLinkIdsWhenUpdating("notes"))
  }

  @Test
  fun calculatedItemsAffectedBy_calculatedItemUsingAnAffectedCalculatedItem_shouldBeIncludedAfterIt() {
    assertEquals(
      listOf("double-weight", "quad-weight"),
      chainedExpressionEvaluator
        .calculatedItemsAffectedBy(chainedQuestionnaire.item.single { it.linkId.value == "weight" })
        .map { it.linkId.value },
    )
  }

  @Test
  fun calculatedItemsInDependencyOrder_shouldPutEachItemAfterTheItemsItUses() {
    assertEquals(
      listOf("double-weight", "quad-weight"),
      chainedExpressionEvaluator.calculatedItemsInDependencyOrder.map { it.linkId.value },
    )
  }

  /**
   * A repeated group with two instances. `qty` is read through a group variable that uses
   * `%context`, and `label` uses `%context` directly.
   */
  private val repeatedGroupQuestionnaire: Questionnaire =
    json.decodeFromString(
      Questionnaire.serializer(),
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "item": [
          {
            "linkId": "group",
            "type": "group",
            "repeats": true,
            "extension": [
              {
                "url": "http://hl7.org/fhir/StructureDefinition/variable",
                "valueExpression": {
                  "name": "qty",
                  "language": "text/fhirpath",
                  "expression": "%context.item.where(linkId='qty').answer.value"
                }
              }
            ],
            "item": [
              { "linkId": "qty", "type": "integer" },
              {
                "linkId": "doubled",
                "type": "integer",
                "extension": [
                  {
                    "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                    "valueExpression": { "language": "text/fhirpath", "expression": "%qty * 2" }
                  }
                ]
              },
              {
                "linkId": "label",
                "type": "string",
                "extension": [
                  {
                    "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                    "valueExpression": {
                      "language": "text/fhirpath",
                      "expression": "%context.linkId"
                    }
                  }
                ]
              }
            ]
          }
        ]
      }
      """
        .trimIndent(),
    )

  /** The questionnaire response as the view model holds it: one answer for each group instance. */
  private val packedRepeatedGroupResponse: QuestionnaireResponse =
    json.decodeFromString(
      QuestionnaireResponse.serializer(),
      """
      {
        "resourceType": "QuestionnaireResponse",
        "status": "in-progress",
        "item": [
          {
            "linkId": "group",
            "answer": [
              {
                "item": [
                  { "linkId": "qty", "answer": [{ "valueInteger": 1 }] },
                  { "linkId": "doubled" },
                  { "linkId": "label" }
                ]
              },
              {
                "item": [
                  { "linkId": "qty", "answer": [{ "valueInteger": 2 }] },
                  { "linkId": "doubled" },
                  { "linkId": "label" }
                ]
              }
            ]
          }
        ]
      }
      """
        .trimIndent(),
    )

  private val repeatedGroupExpressionEvaluator =
    repeatedGroupQuestionnaire.item.single().let { group ->
      ExpressionEvaluator(
        repeatedGroupQuestionnaire,
        packedRepeatedGroupResponse,
        questionnaireItemParentMap = group.item.associateWith { group },
      )
    }

  private suspend fun calculatedValuesInEachInstance(linkId: String): List<List<Any?>> {
    val questionnaireItem =
      repeatedGroupQuestionnaire.item.single().item.single { it.linkId.value == linkId }
    return packedRepeatedGroupResponse.item.single().answer.map { instance ->
      repeatedGroupExpressionEvaluator
        .evaluateCalculatedExpression(
          questionnaireItem,
          instance.item.single { it.linkId.value == linkId },
        )
        .map { if (it is FhirR4String) it.value else it }
    }
  }

  @Test
  fun evaluateCalculatedExpression_contextShouldBeTheQuestionnaireResponseItem() = runTest {
    assertEquals(listOf(listOf("label"), listOf("label")), calculatedValuesInEachInstance("label"))
  }

  @Test
  fun evaluateCalculatedExpression_ancestorVariableContextShouldBeTheGroupInstance() = runTest {
    assertEquals(listOf(listOf(2), listOf(4)), calculatedValuesInEachInstance("doubled"))
  }

  /** A questionnaire of integer items, each calculated from the expression given for its linkId. */
  private fun calculatedItemsQuestionnaire(
    vararg expressions: Pair<String, String>
  ): Questionnaire =
    json.decodeFromString(
      Questionnaire.serializer(),
      """
      {
        "resourceType": "Questionnaire",
        "status": "active",
        "item": [
          ${expressions.joinToString { (linkId, expression) ->
      """
            {
              "linkId": "$linkId",
              "type": "integer",
              "extension": [
                {
                  "url": "http://hl7.org/fhir/uv/sdc/StructureDefinition/sdc-questionnaire-calculatedExpression",
                  "valueExpression": { "language": "text/fhirpath", "expression": "$expression" }
                }
              ]
            }
            """
    }}
        ]
      }
      """,
    )

  private fun answerTo(linkId: String) =
    "%resource.repeat(item).where(linkId='$linkId').answer.value"

  @Test
  fun detectExpressionCyclicDependency_itemReferencingItself_shouldNotThrow() {
    val questionnaire =
      calculatedItemsQuestionnaire("x" to "iif(${answerTo("x")}.empty(), ${answerTo("a")} * 2, {})")

    ExpressionEvaluator(questionnaire, QuestionnaireResponse(status = Enumeration()))
      .detectExpressionCyclicDependency(questionnaire.item)
  }

  @Test
  fun detectExpressionCyclicDependency_itemsReferencingEachOther_shouldThrowWithTheirLinkIds() {
    val questionnaire =
      calculatedItemsQuestionnaire("a" to "${answerTo("b")} * 2", "b" to "${answerTo("a")} * 2")

    val exception =
      assertFailsWith<IllegalStateException> {
        ExpressionEvaluator(questionnaire, QuestionnaireResponse(status = Enumeration()))
          .detectExpressionCyclicDependency(questionnaire.item)
      }
    assertEquals("a and b have cyclic dependency in expression based extension", exception.message)
  }
}
