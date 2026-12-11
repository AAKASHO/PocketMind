# PdfBox-Android references an optional JPEG2000 decoder (com.gemalto.jp2) that we don't ship.
# PDFs with JPX images still extract text; only those images can't be decoded.
-dontwarn com.gemalto.jp2.**
