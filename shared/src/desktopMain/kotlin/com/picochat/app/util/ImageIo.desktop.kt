package com.picochat.app.util

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import javax.imageio.ImageIO

actual fun encodePng(image: ImageBitmap): ByteArray? =
    Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes

actual fun copyImageToClipboard(bytes: ByteArray): Boolean = runCatching {
    // Skia also reads WebP, which Java does not: go through a PNG.
    val png = Image.makeFromEncoded(bytes).encodeToData(EncodedImageFormat.PNG)?.bytes ?: return false
    val picture = ImageIO.read(png.inputStream()) ?: return false
    Toolkit.getDefaultToolkit().systemClipboard.setContents(
        object : Transferable {
            override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
            override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
            override fun getTransferData(flavor: DataFlavor): Any =
                if (isDataFlavorSupported(flavor)) picture else throw UnsupportedFlavorException(flavor)
        },
        null,
    )
}.isSuccess
