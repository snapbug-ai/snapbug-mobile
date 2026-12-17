package io.snapbug.recorder.capture

/** Names the broadcast extension writes; the extension renames .partial to .mp4 when done. */
const val RECORDINGS_DIR = "recordings"

fun isFinishedRecording(fileName: String): Boolean = fileName.endsWith(".mp4") && !fileName.startsWith(".")

fun finishedRecordings(fileNames: List<String>): List<String> = fileNames.filter(::isFinishedRecording).sorted()
