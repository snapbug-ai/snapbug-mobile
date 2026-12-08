@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.annotation

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.useContents
import platform.CoreGraphics.*
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.create
import platform.UIKit.*
import platform.posix.memcpy
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

actual fun renderAnnotations(
    imageBytes: ByteArray,
    annotations: List<Annotation>,
): ByteArray? {
    val nsData = imageBytes.usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = imageBytes.size.toULong())
    }
    val image = UIImage.imageWithData(nsData) ?: return null
    val imageScale = image.scale
    val bw = (image.size.useContents { width } * imageScale).toFloat()
    val bh = (image.size.useContents { height } * imageScale).toFloat()

    // Scale visual elements relative to image size
    val ref = max(bw, bh).toDouble()
    val strokeW = ref * 0.011
    val arrowHeadLength = ref * 0.057
    val arrowHeadAngle = 28.0 * kotlin.math.PI / 180.0
    val format = UIGraphicsImageRendererFormat().apply { scale = 1.0 }
    val pixelSize = CGSizeMake(
        image.size.useContents { width } * image.scale,
        image.size.useContents { height } * image.scale,
    )
    val renderer = UIGraphicsImageRenderer(size = pixelSize, format = format)
    val result = renderer.imageWithActions { _ ->
        image.drawInRect(CGRectMake(0.0, 0.0, bw.toDouble(), bh.toDouble()))

        val ctx = UIGraphicsGetCurrentContext() ?: return@imageWithActions

        for (annotation in annotations) {
            when (annotation) {
                is Annotation.Arrow -> {
                    val arrowColor = if (annotation.colorArgb != 0) {
                        argbToUIColor(annotation.colorArgb).CGColor
                    } else {
                        UIColor.redColor.CGColor
                    }
                    val fx = annotation.fromX.toDouble()
                    val fy = annotation.fromY.toDouble()
                    val tx = annotation.toX.toDouble()
                    val ty = annotation.toY.toDouble()

                    CGContextSetStrokeColorWithColor(ctx, arrowColor)
                    CGContextSetLineWidth(ctx, strokeW)
                    CGContextMoveToPoint(ctx, fx, fy)
                    CGContextAddLineToPoint(ctx, tx, ty)
                    CGContextStrokePath(ctx)

                    val angle = atan2(ty - fy, tx - fx)
                    CGContextSetFillColorWithColor(ctx, arrowColor)
                    CGContextMoveToPoint(ctx, tx, ty)
                    CGContextAddLineToPoint(
                        ctx,
                        tx - arrowHeadLength * cos(angle - arrowHeadAngle),
                        ty - arrowHeadLength * sin(angle - arrowHeadAngle),
                    )
                    CGContextAddLineToPoint(
                        ctx,
                        tx - arrowHeadLength * cos(angle + arrowHeadAngle),
                        ty - arrowHeadLength * sin(angle + arrowHeadAngle),
                    )
                    CGContextClosePath(ctx)
                    CGContextFillPath(ctx)
                }

                is Annotation.Rect -> {
                    val left = annotation.x.toDouble()
                    val top = annotation.y.toDouble()
                    val width = annotation.width.toDouble()
                    val height = annotation.height.toDouble()
                    CGContextSetStrokeColorWithColor(ctx, UIColor.redColor.CGColor)
                    CGContextSetLineWidth(ctx, strokeW)
                    CGContextStrokeRect(ctx, CGRectMake(left, top, width, height))
                }

                is Annotation.Blur -> {
                    val left = annotation.x.toDouble()
                    val top = annotation.y.toDouble()
                    val width = annotation.width.toDouble()
                    val height = annotation.height.toDouble()
                    CGContextSetFillColorWithColor(ctx, UIColor.grayColor.colorWithAlphaComponent(0.5).CGColor)
                    CGContextFillRect(ctx, CGRectMake(left, top, width, height))
                }

                is Annotation.TextLabel -> {
                    // Text labels are not rendered on the image;
                    // they are sent as separate description metadata.
                }
            }
        }

        val badgeRadius = ref * BADGE_RADIUS_RATIO
        annotations.forEachIndexed { index, annotation ->
            val number = markNumberAt(annotations, index) ?: return@forEachIndexed
            val (cx, cy) = markBadgeAnchor(annotation) ?: return@forEachIndexed
            val fillArgb = markBadgeFillArgb(annotation)
            CGContextSetFillColorWithColor(ctx, argbToUIColor(fillArgb).CGColor)
            CGContextFillEllipseInRect(
                ctx,
                CGRectMake(cx.toDouble() - badgeRadius, cy.toDouble() - badgeRadius, badgeRadius * 2, badgeRadius * 2),
            )
            val text = NSString.create(string = number.toString())
            val attrs = mapOf<Any?, Any?>(
                NSFontAttributeName to UIFont.boldSystemFontOfSize(badgeRadius * 1.2),
                NSForegroundColorAttributeName to argbToUIColor(badgeDigitArgb(fillArgb)),
            )
            val size = text.sizeWithAttributes(attrs)
            val w = size.useContents { width }
            val h = size.useContents { height }
            text.drawAtPoint(CGPointMake(cx.toDouble() - w / 2, cy.toDouble() - h / 2), withAttributes = attrs)
        }
    }

    val jpegData = UIImageJPEGRepresentation(result, 0.85) ?: return null
    return jpegData.toByteArray()
}

private fun argbToUIColor(argb: Int): UIColor {
    val a = ((argb shr 24) and 0xFF) / 255.0
    val r = ((argb shr 16) and 0xFF) / 255.0
    val g = ((argb shr 8) and 0xFF) / 255.0
    val b = (argb and 0xFF) / 255.0
    return UIColor.colorWithRed(r, green = g, blue = b, alpha = a)
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val bytes = ByteArray(size)
    if (size > 0) {
        bytes.usePinned { pinned ->
            memcpy(pinned.addressOf(0), this@toByteArray.bytes, length)
        }
    }
    return bytes
}
