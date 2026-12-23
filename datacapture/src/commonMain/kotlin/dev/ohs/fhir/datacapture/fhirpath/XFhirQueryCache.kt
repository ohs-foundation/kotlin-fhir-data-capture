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
 * The x-fhir-query results of one pass over the questionnaire, by query. A pass is a recalculation
 * of calculated answers, or a build of the questionnaire state. The cache travels with the pass's
 * coroutine, so every evaluator called in the pass shares it, and overlapping passes don't.
 */
internal class XFhirQueryCache : AbstractCoroutineContextElement(Key) {
  companion object Key : CoroutineContext.Key<XFhirQueryCache>

  /**
   * Pending and completed results, so that a query asked again while pending waits for it. A failed
   * attempt is removed, so that the query is asked again.
   */
  private val results = mutableMapOf<String, CompletableDeferred<List<Resource>>>()

  suspend fun resolve(query: String, resolver: XFhirQueryResolver): List<Resource> {
    results[query]?.let { pending ->
      val shared = runCatching { pending.await() }
      currentCoroutineContext().ensureActive()
      shared.getOrNull()?.let {
        return it
      }
      // The shared attempt failed. Ask again, as each request would without the cache.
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

/** Runs [block] as one pass, resolving each distinct x-fhir-query in it once. */
internal suspend fun <T> withXFhirQueryCache(block: suspend () -> T): T =
  withContext(XFhirQueryCache()) { block() }

/** Resolves [query] through the current pass's [XFhirQueryCache], if there is one. */
internal suspend fun XFhirQueryResolver.resolveInPass(query: String): List<Resource> =
  currentCoroutineContext()[XFhirQueryCache]?.resolve(query, this) ?: resolve(query)
