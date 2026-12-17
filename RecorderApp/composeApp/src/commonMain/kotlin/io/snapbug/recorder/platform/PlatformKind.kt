package io.snapbug.recorder.platform

enum class PlatformKind { Android, Ios }

expect val platformKind: PlatformKind
