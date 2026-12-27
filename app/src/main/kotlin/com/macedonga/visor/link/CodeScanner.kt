// SPDX-License-Identifier: AGPL-3.0-only
package com.macedonga.visor.link

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import zxingcpp.BarcodeReader

/** Read a single local computer QR image. No photo permissions, camera session or network decoder. */
internal fun readComputerCode(context: Context, uri: Uri): String? = try {
    if (uri.scheme != "content") null else {
        val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > 2048) decoder.setTargetSampleSize(1 + (longest - 1) / 2048)
        }
        try {
            val engine = BarcodeReader(BarcodeReader.Options().apply {
                formats = setOf(BarcodeReader.Format.QR_CODE)
                tryHarder = true
                tryRotate = true
                tryInvert = true
                tryDownscale = true
            })
            engine.read(image).singleOrNull()?.text
        } finally {
            image.recycle()
        }
    }
} catch (_: Exception) {
    null
} catch (_: LinkageError) {
    null
}
