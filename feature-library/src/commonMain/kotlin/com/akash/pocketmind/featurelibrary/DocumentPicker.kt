package com.akash.pocketmind.featurelibrary

import androidx.compose.runtime.Composable

/**
 * System file picker for PDFs and text/Markdown. Android: Storage Access Framework
 * (OpenDocument); iOS: UIDocumentPickerViewController. Returns a function that opens it;
 * [onPicked] gets a URI string the platform DocumentImporter can read.
 */
@Composable
expect fun rememberDocumentPicker(onPicked: (String) -> Unit): () -> Unit
