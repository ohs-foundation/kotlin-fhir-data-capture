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
package dev.ohs.fhir.catalog

import co.touchlab.kermit.Logger
import dev.ohs.fhir.datacapture.XFhirQueryResolver
import dev.ohs.fhir.engine.FhirEngine
import dev.ohs.fhir.engine.FhirEngineConfiguration
import dev.ohs.fhir.engine.FhirEngineProvider
import dev.ohs.fhir.engine.search.search
import dev.ohs.fhir.model.r4.Bundle
import dev.ohs.fhir.model.r4.Resource
import kotlin_fhir_data_capture.catalog.generated.resources.Res
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/**
 * The resources that the catalog's x-fhir-query expressions search, such as in "Answer Expression".
 */
private const val CATALOG_DATA_FILE = "files/resource_data_bundle.json"

fun catalogXFhirQueryResolver(context: Any = Unit): XFhirQueryResolver {
  val engine =
    runCatching {
        if (FhirEngineProvider.isNotInitialized()) {
          FhirEngineProvider.init(FhirEngineConfiguration(), context)
        }
        FhirEngineProvider.getInstance(context)
      }
      .onFailure { throwable ->
        Logger.e(
          "Failed to initialize FhirEngine: ${throwable.message ?: "Unknown error"}",
          throwable,
        )
      }
      .getOrNull()
  val catalogDataMutex = Mutex()
  var isCatalogDataCreated = false
  return XFhirQueryResolver { query ->
    if (engine == null) return@XFhirQueryResolver emptyList()
    // Created before the first search, so that it cannot run on an empty database.
    catalogDataMutex.withLock {
      if (!isCatalogDataCreated) {
        runCatching { engine.createCatalogData() }
          .onFailure { Logger.e("Failed to create the catalog data: ${it.message}", it) }
        isCatalogDataCreated = true
      }
    }
    engine.search(query).map { it.resource }
  }
}

/**
 * Creates the resources in [CATALOG_DATA_FILE]. A resource that already exists, for example from an
 * earlier launch, is replaced.
 */
private suspend fun FhirEngine.createCatalogData() {
  val bundle =
    Json.decodeFromString<Resource>(Res.readBytes(CATALOG_DATA_FILE).decodeToString()) as Bundle
  create(*bundle.entry.mapNotNull { it.resource }.toTypedArray())
}
