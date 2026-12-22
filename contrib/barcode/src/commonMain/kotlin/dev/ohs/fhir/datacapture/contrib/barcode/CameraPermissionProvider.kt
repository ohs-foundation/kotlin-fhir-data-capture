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
package dev.ohs.fhir.datacapture.contrib.barcode

import androidx.compose.runtime.Composable

internal interface CameraPermissionProvider {
  /** Requests camera access. Throws if it is denied, which shows the permission message. */
  suspend fun providePermission()

  /** Opens the system settings where the user can grant camera access. */
  fun openSettings()
}

@Composable internal expect fun rememberCameraPermissionProvider(): CameraPermissionProvider
