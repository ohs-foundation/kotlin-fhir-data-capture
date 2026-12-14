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

import dev.ohs.fhir.datacapture.extensions.allocateIdVariableNames
import dev.ohs.fhir.model.r4.Questionnaire
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * A new random `urn:uuid:` identifier. Extraction uses it for an entry's `Bundle.entry.fullUrl`
 * when no `fullUrl` expression gives one, and for each `extractAllocateId` variable, so that
 * resources in the same Bundle can refer to each other before the server assigns ids.
 */
@OptIn(ExperimentalUuidApi::class) internal fun newUuidUrn(): String = "urn:uuid:${Uuid.random()}"

/**
 * A new [newUuidUrn] for each `extractAllocateId` variable declared on the Questionnaire, by
 * variable name. Allocated once per extraction.
 */
internal fun Questionnaire.allocateIds(): Map<String, String> =
  allocateIdVariableNames.associateWith { newUuidUrn() }

/**
 * A new [newUuidUrn] for each `extractAllocateId` variable declared on this item, by variable name.
 * Allocated once per item instance: per repetition of a repeating group, per answer of a repeating
 * question.
 */
internal fun Questionnaire.Item.allocateIds(): Map<String, String> =
  allocateIdVariableNames.associateWith { newUuidUrn() }
