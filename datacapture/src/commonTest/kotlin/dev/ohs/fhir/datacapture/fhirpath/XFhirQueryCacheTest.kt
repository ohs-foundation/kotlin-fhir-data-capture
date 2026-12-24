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

import dev.ohs.fhir.datacapture.XFhirQueryResolver
import dev.ohs.fhir.model.r4.Medication
import dev.ohs.fhir.model.r4.Resource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield

class XFhirQueryCacheTest {
  private val resolved = mutableListOf<String>()
  private val resolver = XFhirQueryResolver { query ->
    resolved += query
    listOf(Medication())
  }

  @Test
  fun resolveInPass_sameQueryInAPass_shouldResolveOnce() = runTest {
    val (first, second) =
      withXFhirQueryCache { resolver.resolveInPass("a") to resolver.resolveInPass("a") }

    assertEquals(listOf("a"), resolved)
    assertEquals(first, second)
  }

  @Test
  fun resolveInPass_differentQueriesInAPass_shouldResolveEach() = runTest {
    withXFhirQueryCache {
      resolver.resolveInPass("a")
      resolver.resolveInPass("b")
      resolver.resolveInPass("a")
    }

    assertEquals(listOf("a", "b"), resolved)
  }

  @Test
  fun resolveInPass_eachPass_shouldResolveAgain() = runTest {
    withXFhirQueryCache { resolver.resolveInPass("a") }
    withXFhirQueryCache { resolver.resolveInPass("a") }

    assertEquals(listOf("a", "a"), resolved)
  }

  @Test
  fun resolveInPass_outsideAPass_shouldResolveEveryTime() = runTest {
    resolver.resolveInPass("a")
    resolver.resolveInPass("a")

    assertEquals(listOf("a", "a"), resolved)
  }

  @Test
  fun resolveInPass_failedQuery_shouldBeResolvedAgain() = runTest {
    var attempts = 0
    val flakyResolver = XFhirQueryResolver {
      attempts++
      if (attempts == 1) error("offline")
      listOf<Resource>(Medication())
    }

    withXFhirQueryCache {
      assertFailsWith<IllegalStateException> { flakyResolver.resolveInPass("a") }
      assertEquals(1, flakyResolver.resolveInPass("a").size)
    }

    assertEquals(2, attempts)
  }

  @Test
  fun resolveInPass_pendingQuery_shouldBeAwaitedAndNotResolvedAgain() = runTest {
    val gate = CompletableDeferred<Unit>()
    val slowResolver = XFhirQueryResolver { query ->
      resolved += query
      gate.await()
      listOf<Resource>(Medication())
    }

    withXFhirQueryCache {
      coroutineScope {
        val first = async { slowResolver.resolveInPass("a") }
        val second = async { slowResolver.resolveInPass("a") }
        yield() // both are now waiting for the same query
        gate.complete(Unit)

        assertEquals(first.await(), second.await())
      }
    }
    assertEquals(listOf("a"), resolved)
  }

  @Test
  fun resolveInPass_pendingQueryThatFails_shouldBeResolvedAgainByTheWaiter() = runTest {
    val gate = CompletableDeferred<Unit>()
    var attempts = 0
    val flakyResolver = XFhirQueryResolver {
      attempts++
      if (attempts == 1) {
        gate.await()
        error("offline")
      }
      listOf<Resource>(Medication())
    }

    withXFhirQueryCache {
      coroutineScope {
        val first = async { runCatching { flakyResolver.resolveInPass("a") } }
        val second = async { flakyResolver.resolveInPass("a") }
        yield() // the second is now waiting for the first
        gate.complete(Unit)

        assertEquals(true, first.await().isFailure)
        assertEquals(1, second.await().size)
      }
    }
    assertEquals(2, attempts)
  }

  @Test
  fun resolveInPass_overlappingPasses_shouldNotShareResults() = runTest {
    val gate = CompletableDeferred<Unit>()
    val slowResolver = XFhirQueryResolver { query ->
      resolved += query
      gate.await()
      listOf<Resource>(Medication())
    }

    val first = async { withXFhirQueryCache { slowResolver.resolveInPass("a") } }
    val second = async { withXFhirQueryCache { slowResolver.resolveInPass("a") } }
    gate.complete(Unit)
    first.await()
    second.await()

    assertEquals(listOf("a", "a"), resolved)
  }
}
