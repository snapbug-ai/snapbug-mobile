package io.snapbug.sdk.debugfeedback.platform

import androidx.core.content.FileProvider

/**
 * Провайдер файлов SDK для «Поделиться». Свой класс, а не `androidx.core.content.FileProvider`
 * напрямую: у хоста может быть свой провайдер с тем же `android:name`, и при слиянии манифестов
 * два таких узла конфликтуют. Authority — `${applicationId}.snapbug.fileprovider`
 * ([ShareManager.authority]); отдаёт только `cacheDir/snapbug_share/`.
 */
class SnapbugShareFileProvider : FileProvider()
