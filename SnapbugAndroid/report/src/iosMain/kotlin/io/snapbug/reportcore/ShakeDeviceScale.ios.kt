package io.snapbug.reportcore

import platform.UIKit.UIDevice
import platform.UIKit.UIUserInterfaceIdiomPad

@InternalSnapbugApi
actual fun deviceShakeThresholdScale(): Double =
    if (UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad) TABLET_SHAKE_THRESHOLD_SCALE else 1.0
