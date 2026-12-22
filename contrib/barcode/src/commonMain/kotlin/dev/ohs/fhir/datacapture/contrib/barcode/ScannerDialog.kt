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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin_fhir_data_capture.contrib.barcode.generated.resources.Res
import kotlin_fhir_data_capture.contrib.barcode.generated.resources.cancel
import org.jetbrains.compose.resources.stringResource
import org.ncgroup.kscan.BarcodeFormat
import org.ncgroup.kscan.BarcodeResult
import org.ncgroup.kscan.ScannerView

/** Draws the camera preview and calls `onResult` when a scan succeeds or fails. */
internal typealias CameraPreview =
  @Composable (modifier: Modifier, onResult: (BarcodeResult) -> Unit) -> Unit

@Composable
internal fun KScanCameraPreview(modifier: Modifier, onResult: (BarcodeResult) -> Unit) {
  ScannerView(
    codeTypes = listOf(BarcodeFormat.FORMAT_ALL_FORMATS),
    modifier = modifier,
    result = onResult,
  )
}

/**
 * A full-screen dialog that shows the camera preview and reports the first barcode scanned.
 *
 * KScan only draws the camera preview, so the cancel button sits below it rather than on top of it:
 * on web the preview is an HTML element that the browser stacks above the Compose canvas.
 */
@Composable
internal fun ScannerDialog(
  cameraPreview: CameraPreview,
  onDismiss: () -> Unit,
  onBarcodeResult: (BarcodeResult) -> Unit,
) {
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(modifier = Modifier.fillMaxSize()) {
      Column(modifier = Modifier.fillMaxSize()) {
        cameraPreview(Modifier.weight(1f).fillMaxWidth()) { result ->
          onBarcodeResult(result)
          onDismiss()
        }
        TextButton(
          onClick = onDismiss,
          modifier = Modifier.align(Alignment.CenterHorizontally).padding(16.dp),
        ) {
          Text(stringResource(Res.string.cancel))
        }
      }
    }
  }
}
