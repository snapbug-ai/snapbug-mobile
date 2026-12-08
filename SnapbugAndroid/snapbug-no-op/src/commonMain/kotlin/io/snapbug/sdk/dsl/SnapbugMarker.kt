package io.snapbug.sdk.dsl

@RequiresOptIn(
    message = "Used to mark internal Snapbug APIs",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(
    AnnotationTarget.CLASS,
    AnnotationTarget.FUNCTION,
    AnnotationTarget.FIELD,
    AnnotationTarget.PROPERTY,
)
annotation class SnapbugMarker
