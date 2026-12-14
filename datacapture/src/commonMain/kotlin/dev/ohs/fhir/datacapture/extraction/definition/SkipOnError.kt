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
import dev.ohs.fhir.datacapture.extraction.InvalidExtractionInputException

/**
 * Runs [block], or logs its exception with [message] and returns null.
 *
 * SDC asks for extraction errors to be logged and for processing to continue as if the failed part
 * produced no data, so each resource, item and `definitionExtractValue` is extracted through this.
 * An [InvalidExtractionInputException] still fails the whole extraction, and an [Error] (e.g.
 * OutOfMemoryError) is not caught.
 */
internal inline fun <T> skipOnError(message: () -> String, block: () -> T): T? =
  try {
    block()
  } catch (exception: InvalidExtractionInputException) {
    throw exception
  } catch (exception: Exception) {
    Logger.w(message(), exception)
    null
  }
