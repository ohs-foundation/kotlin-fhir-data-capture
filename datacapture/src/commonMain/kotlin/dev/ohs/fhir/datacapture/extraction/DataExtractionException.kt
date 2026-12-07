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

/** Public extraction failure type for implementers to catch and handle. */
open class DataExtractionException(message: String, cause: Throwable? = null) :
  RuntimeException(message, cause)

/**
 * The Questionnaire or QuestionnaireResponse is invalid for extraction, e.g. several answers for a
 * single-value element. Unlike other extraction errors, which skip only the affected resource or
 * value, this fails the whole extraction.
 */
internal class InvalidExtractionInputException(message: String) : DataExtractionException(message)
