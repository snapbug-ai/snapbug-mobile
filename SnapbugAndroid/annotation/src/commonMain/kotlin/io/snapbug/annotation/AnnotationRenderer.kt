package io.snapbug.annotation

/**
 * Renders annotations onto an image and returns the result as JPEG bytes.
 * Annotation coordinates are in image-pixel-space (0..imageWidth, 0..imageHeight).
 *
 * @param imageBytes Source image as JPEG/PNG bytes
 * @param annotations List of annotations to render
 * @return Annotated image as JPEG bytes, or null on failure
 */
expect fun renderAnnotations(
    imageBytes: ByteArray,
    annotations: List<Annotation>,
): ByteArray?
