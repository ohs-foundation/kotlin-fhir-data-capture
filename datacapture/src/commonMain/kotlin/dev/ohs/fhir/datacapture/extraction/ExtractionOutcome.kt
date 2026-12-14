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
package dev.ohs.fhir.datacapture.extraction

import dev.ohs.fhir.model.r4.Bundle

/**
 * The result of an extraction: the transaction [bundle], and the conditional request headers that
 * were left out of its entries.
 *
 * SDC leaves out an `ifMatch`, `ifNoneMatch` or `ifNoneExist` header whose expression has no value
 * or fails to evaluate, and still extracts the entry. Its request is then unconditional: a create
 * without `ifNoneExist` can duplicate a resource, and an update without `ifMatch` can overwrite a
 * change made since the version it was meant for. Check [omittedConditions] before submitting
 * [bundle] when that matters.
 */
data class ExtractionOutcome(val bundle: Bundle, val omittedConditions: List<OmittedCondition>)

/**
 * A conditional request header that a `templateExtract` or `definitionExtract` extension declares,
 * but that was left out of the entry with [fullUrl] because its [expression] has no value or fails
 * to evaluate. The failure is logged.
 *
 * @property header The `Bundle.entry.request` property: `ifMatch`, `ifNoneMatch` or `ifNoneExist`.
 */
data class OmittedCondition(val fullUrl: String, val header: String, val expression: String)
