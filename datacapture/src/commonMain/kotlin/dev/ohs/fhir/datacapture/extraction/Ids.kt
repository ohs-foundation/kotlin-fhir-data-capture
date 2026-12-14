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

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * A new random `urn:uuid:` identifier. Extraction uses it for an entry's `Bundle.entry.fullUrl`
 * when no `fullUrl` expression gives one, and for each `extractAllocateId` variable, so that
 * resources in the same Bundle can refer to each other before the server assigns ids.
 */
@OptIn(ExperimentalUuidApi::class) internal fun newUuidUrn(): String = "urn:uuid:${Uuid.random()}"
