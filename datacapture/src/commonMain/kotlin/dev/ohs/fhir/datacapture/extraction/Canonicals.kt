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

/** The URL of this canonical reference, without its `|version` suffix. */
internal val String.canonicalUrl: String
  get() = substringBefore('|')

/** The version of this canonical reference (`url|version`), or null when it has none. */
internal val String.canonicalVersion: String?
  get() = substringAfter('|', missingDelimiterValue = "").ifEmpty { null }

/** True when two canonicals refer to the same resource, ignoring their versions. */
internal fun canonicalMatches(left: String, right: String): Boolean =
  left.canonicalUrl == right.canonicalUrl
