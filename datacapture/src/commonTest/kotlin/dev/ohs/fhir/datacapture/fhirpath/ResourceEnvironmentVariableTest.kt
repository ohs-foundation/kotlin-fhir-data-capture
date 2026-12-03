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

import kotlin.test.Test
import kotlin.test.assertEquals

class ResourceEnvironmentVariableTest {
  @Test
  fun replaceResourceEnvironmentVariableShouldReplaceResourceVariable() {
    assertEquals("%qr", "%resource".replaceResourceEnvironmentVariable("qr"))
    assertEquals("%qr.id", "%resource.id".replaceResourceEnvironmentVariable("qr"))
    assertEquals("%qr.id", "%`resource`.id".replaceResourceEnvironmentVariable("qr"))
    assertEquals(
      "(%qr.author | %qr.source).first()",
      "(%resource.author | %resource.source).first()".replaceResourceEnvironmentVariable("qr"),
    )
  }

  @Test
  fun replaceResourceEnvironmentVariableShouldReplaceQuotedResourceVariable() {
    assertEquals("%qr.id", "%'resource'.id".replaceResourceEnvironmentVariable("qr"))
  }

  @Test
  fun replaceResourceEnvironmentVariableShouldSkipComments() {
    assertEquals(
      "// patient's id\n%qr.subject",
      "// patient's id\n%resource.subject".replaceResourceEnvironmentVariable("qr"),
    )
    assertEquals(
      "/* it's %resource */ %qr.id",
      "/* it's %resource */ %resource.id".replaceResourceEnvironmentVariable("qr"),
    )
  }

  @Test
  fun replaceResourceEnvironmentVariableShouldNotReplaceLongerVariableNames() {
    listOf("%resourceType", "%resourceTest", "%resource_name").forEach {
      assertEquals(it, it.replaceResourceEnvironmentVariable("qr"))
    }
  }

  @Test
  fun replaceResourceEnvironmentVariableShouldNotReplaceInsideStringLiterals() {
    listOf("'%resource'", "'QuestionnaireResponse/%resource'", "'it\\'s %resource'", "`%resource`")
      .forEach { assertEquals(it, it.replaceResourceEnvironmentVariable("qr")) }
    assertEquals(
      "'QuestionnaireResponse/' + %qr.id",
      "'QuestionnaireResponse/' + %resource.id".replaceResourceEnvironmentVariable("qr"),
    )
  }
}
