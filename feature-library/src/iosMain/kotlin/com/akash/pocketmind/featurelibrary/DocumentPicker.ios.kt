package com.akash.pocketmind.featurelibrary

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UniformTypeIdentifiers.UTTypePDF
import platform.UniformTypeIdentifiers.UTTypePlainText
import platform.UniformTypeIdentifiers.UTType
import platform.Foundation.NSURL
import platform.darwin.NSObject

private class PickerDelegate(var onPicked: (String) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        (didPickDocumentsAtURLs.firstOrNull() as? NSURL)?.absoluteString?.let(onPicked)
    }
}

@Composable
actual fun rememberDocumentPicker(onPicked: (String) -> Unit): () -> Unit {
    val delegate = remember { PickerDelegate(onPicked) }
    delegate.onPicked = onPicked
    return {
        val types = listOfNotNull(UTTypePDF, UTTypePlainText, UTType.typeWithFilenameExtension("md"))
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = types, asCopy = true)
        picker.delegate = delegate
        picker.allowsMultipleSelection = false
        var top = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (top?.presentedViewController != null) top = top.presentedViewController
        top?.presentViewController(picker, animated = true, completion = null)
    }
}
