package io.snapbug.sdk.utils

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

public expect val Dispatchers.IO: CoroutineDispatcher

public expect val IO: CoroutineDispatcher
