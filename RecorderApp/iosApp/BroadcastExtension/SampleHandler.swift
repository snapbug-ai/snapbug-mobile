import ReplayKit
import AVFoundation
import UIKit

/// ReplayKit Broadcast Upload Extension handler.
/// Receives screen recording frames from Control Center and saves MP4 to App Group container.
/// The main Recorder app checks this container on foreground for new recordings.
class SampleHandler: RPBroadcastSampleHandler {

    private var assetWriter: AVAssetWriter?
    private var videoInput: AVAssetWriterInput?
    private var sessionStarted = false

    private var outputURL: URL {
        let container = FileManager.default.containerURL(
            forSecurityApplicationGroupIdentifier: "group.io.snapbug.recorder"
        ) ?? FileManager.default.temporaryDirectory
        return container.appendingPathComponent("broadcast_recording.mp4")
    }

    override func broadcastStarted(withSetupInfo setupInfo: [String: NSObject]?) {
        let url = outputURL

        // Remove previous recording
        try? FileManager.default.removeItem(at: url)

        guard let writer = try? AVAssetWriter(outputURL: url, fileType: .mp4) else {
            finishBroadcastWithError(NSError(domain: "RecorderApp", code: -1,
                userInfo: [NSLocalizedDescriptionKey: "Failed to create AVAssetWriter"]))
            return
        }

        let videoSettings: [String: Any] = [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: UIScreen.main.nativeBounds.width,
            AVVideoHeightKey: UIScreen.main.nativeBounds.height,
        ]

        let input = AVAssetWriterInput(mediaType: .video, outputSettings: videoSettings)
        input.expectsMediaDataInRealTime = true
        writer.add(input)

        assetWriter = writer
        videoInput = input
        sessionStarted = false
    }

    override func broadcastPaused() {
        // No-op: keep writer open
    }

    override func broadcastResumed() {
        // No-op: continue writing
    }

    override func broadcastFinished() {
        guard let writer = assetWriter, writer.status == .writing else { return }
        videoInput?.markAsFinished()
        writer.finishWriting { [weak self] in
            self?.assetWriter = nil
            self?.videoInput = nil
            self?.sessionStarted = false

            // Notify the main app that a new recording is available
            if let defaults = UserDefaults(suiteName: "group.io.snapbug.recorder") {
                defaults.set(true, forKey: "hasNewBroadcastRecording")
                defaults.set(self?.outputURL.path, forKey: "broadcastRecordingPath")
            }
        }
    }

    override func processSampleBuffer(_ sampleBuffer: CMSampleBuffer, with sampleBufferType: RPSampleBufferType) {
        guard sampleBufferType == .video else { return }
        guard let writer = assetWriter, let input = videoInput else { return }

        if writer.status == .failed { return }

        if !sessionStarted {
            guard writer.startWriting() else { return }
            writer.startSession(atSourceTime: CMSampleBufferGetPresentationTimeStamp(sampleBuffer))
            sessionStarted = true
        }

        if writer.status == .writing && input.isReadyForMoreMediaData {
            input.append(sampleBuffer)
        }
    }
}
