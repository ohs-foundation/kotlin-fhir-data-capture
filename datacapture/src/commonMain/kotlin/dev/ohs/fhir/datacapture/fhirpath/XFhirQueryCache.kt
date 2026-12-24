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
import dev.ohs.fhir.model.r4.Resource
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Keeps the x-fhir-query results of one pass, so that each distinct query goes to the
 * [XFhirQueryResolver] once per pass.
 *
 * A pass is one recalculation of the calculated answers, or one build of the questionnaire state.
 * For example, the calculated items `a`, `b` and `c` all use the variable `stock`, which is the
 * x-fhir-query `Medication?code=123`. `a` sends the query to the resolver, and `b` and `c` reuse
 * the result.
 *
 * Each pass gets a new cache, so the next pass sends the query again and gets fresh results. The
 * cache is a coroutine context element: every evaluator called inside [withXFhirQueryCache] finds
 * the cache in the current coroutine context, and two passes running at the same time each use
 * their own cache.
 */
internal class XFhirQueryCache : AbstractCoroutineContextElement(Key) {
  companion object Key : CoroutineContext.Key<XFhirQueryCache>

  /**
   * The result of each query, by query text. A query still waiting for the resolver is stored too,
   * so that a second request for the same query waits for the first request instead of sending the
   * query again. A failed query is removed, so that the next request sends the query again.
   */
  private val results = mutableMapOf<String, CompletableDeferred<List<Resource>>>()

  /**
   * Returns the resources that [resolver] finds for [query]. Sends [query] to [resolver] only when
   * this cache has no result for [query] yet, or when the earlier request for [query] failed.
   */
  suspend fun resolve(query: String, resolver: XFhirQueryResolver): List<Resource> {
    results[query]?.let { pending ->
      val shared = runCatching { pending.await() }
      // runCatching also catches the cancellation of this coroutine, so rethrow the cancellation.
      currentCoroutineContext().ensureActive()
      shared.getOrNull()?.let {
        return it
      }
      // The earlier request for this query failed. Send the query again, as each request would
      // without the cache.
    }
    val result = CompletableDeferred<List<Resource>>()
    results[query] = result
    return try {
      resolver.resolve(query).also { result.complete(it) }
    } catch (e: Throwable) {
      results.remove(query)
      result.completeExceptionally(e)
      throw e
    }
  }
}

/**
 * Runs [block] as one pass with a new [XFhirQueryCache], so that [block] sends each distinct
 * x-fhir-query to the resolver once.
 */
internal suspend fun <T> withXFhirQueryCache(block: suspend () -> T): T =
  withContext(XFhirQueryCache()) { block() }

/**
 * Resolves [query] through the [XFhirQueryCache] of the current pass. Outside a pass, sends [query]
 * to this resolver every time.
 */
internal suspend fun XFhirQueryResolver.resolveInPass(query: String): List<Resource> =
  currentCoroutineContext()[XFhirQueryCache]?.resolve(query, this) ?: resolve(query)
