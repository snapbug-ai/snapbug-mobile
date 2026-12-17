import ReplayKit
import AVFoundation
import UIKit
import UserNotifications

/// ReplayKit broadcast upload extension: writes the screen (plus mic and app audio) to
/// <App Group>/recordings/rec-<unix>.mp4. The app imports finished files when it comes to foreground.
class SampleHandler: RPBroadcastSampleHandler {

    private static let appGroup = "group.io.snapbug.recorder"

    private static let readyNotification = "io.snapbug.recorder.recordingReady"

    // All writer state is touched only on this queue (ReplayKit calls us from its own sample queue).
    private let queue = DispatchQueue(label: "io.snapbug.recorder.broadcast.writer")
    private var writer: AVAssetWriter?
    private var videoInput: AVAssetWriterInput?
    private var micInput: AVAssetWriterInput?
    private var appInput: AVAssetWriterInput?
    private var sessionStarted = false
    private var isFinishing = false
    private var reportedFailure = false
    private var partialURL: URL?
    private var finalURL: URL?

    override func broadcastStarted(withSetupInfo setupInfo: [String: NSObject]?) {
        let fm = FileManager.default
        guard let container = fm.containerURL(forSecurityApplicationGroupIdentifier: Self.appGroup) else {
            fail("App Group container is unavailable")
            return
        }
        let dir = container.appendingPathComponent("recordings", isDirectory: true)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        removeStalePartials(in: dir)

        let stamp = Int(Date().timeIntervalSince1970)
        let final = dir.appendingPathComponent("rec-\(stamp).mp4")
        let partial = dir.appendingPathComponent("rec-\(stamp).mp4.partial")
        try? fm.removeItem(at: partial)

        guard let writer = try? AVAssetWriter(outputURL: partial, fileType: .mp4) else {
            fail("Failed to create AVAssetWriter")
            return
        }

        let bounds = UIScreen.main.nativeBounds
        let video = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: bounds.width,
            AVVideoHeightKey: bounds.height,
        ])
        video.expectsMediaDataInRealTime = true

        // Mic goes first: the inspector transcribes the first audio track.
        let audioSettings: [String: Any] = [
            AVFormatIDKey: kAudioFormatMPEG4AAC,
            AVNumberOfChannelsKey: 1,
            AVSampleRateKey: 44100,
            AVEncoderBitRateKey: 64000,
        ]
        let mic = AVAssetWriterInput(mediaType: .audio, outputSettings: audioSettings)
        mic.expectsMediaDataInRealTime = true
        let app = AVAssetWriterInput(mediaType: .audio, outputSettings: audioSettings)
        app.expectsMediaDataInRealTime = true

        writer.add(video)
        writer.add(mic)
        writer.add(app)

        queue.sync {
            self.writer = writer
            videoInput = video
            micInput = mic
            appInput = app
            partialURL = partial
            finalURL = final
            sessionStarted = false
            isFinishing = false
            reportedFailure = false
        }
    }

    override func broadcastPaused() {}

    override func broadcastResumed() {}

    override func broadcastFinished() {
        // Stop appends first; AVFoundation forbids finishing while an append is in flight.
        var captured: (AVAssetWriter, URL, URL, Bool)?
        queue.sync {
            isFinishing = true
            guard let writer = writer, let partial = partialURL, let final = finalURL else { return }
            let started = sessionStarted && writer.status == .writing
            if started {
                videoInput?.markAsFinished()
                micInput?.markAsFinished()
                appInput?.markAsFinished()
            }
            captured = (writer, partial, final, started)
            self.writer = nil
            videoInput = nil
            micInput = nil
            appInput = nil
        }
        guard let (writer, partial, final, started) = captured else { return }
        let fm = FileManager.default

        // No video buffer ever arrived (or the writer already failed): nothing worth keeping.
        guard started else {
            writer.cancelWriting()
            try? fm.removeItem(at: partial)
            return
        }

        // The extension process is torn down right after this returns, so block until done.
        let done = DispatchSemaphore(value: 0)
        writer.finishWriting { done.signal() }
        guard done.wait(timeout: .now() + 10) == .success, writer.status == .completed else {
            writer.cancelWriting()
            try? fm.removeItem(at: partial)
            return
        }
        try? fm.removeItem(at: final)
        do {
            try fm.moveItem(at: partial, to: final)
        } catch {
            try? fm.removeItem(at: partial)
            return
        }

        // Wakes the app if it is in the foreground; the local notification covers the background.
        CFNotificationCenterPostNotification(
            CFNotificationCenterGetDarwinNotifyCenter(),
            CFNotificationName(Self.readyNotification as CFString), nil, nil, true)

        let content = UNMutableNotificationContent()
        content.title = NSLocalizedString("Recording ready", comment: "")
        content.body = NSLocalizedString("Tap to mark it up and send", comment: "")
        content.sound = .default
        let added = DispatchSemaphore(value: 0)
        UNUserNotificationCenter.current().add(
            UNNotificationRequest(identifier: final.lastPathComponent, content: content, trigger: nil)
        ) { _ in added.signal() }
        _ = added.wait(timeout: .now() + 2)
    }

    override func processSampleBuffer(_ sampleBuffer: CMSampleBuffer, with sampleBufferType: RPSampleBufferType) {
        var failure: String?
        queue.sync {
            guard !isFinishing, let writer = writer else { return }
            if writer.status == .failed {
                if !reportedFailure {
                    reportedFailure = true
                    failure = writer.error?.localizedDescription ?? "Recording failed"
                }
                return
            }

            switch sampleBufferType {
            case .video:
                guard let input = videoInput else { return }
                if !sessionStarted {
                    guard writer.startWriting() else { return }
                    writer.startSession(atSourceTime: CMSampleBufferGetPresentationTimeStamp(sampleBuffer))
                    sessionStarted = true
                }
                if writer.status == .writing && input.isReadyForMoreMediaData {
                    input.append(sampleBuffer)
                }
            case .audioMic:
                append(sampleBuffer, to: micInput, writer: writer)
            case .audioApp:
                append(sampleBuffer, to: appInput, writer: writer)
            @unknown default:
                break
            }
        }
        if let failure = failure { fail(failure) }
    }

    /// Audio that arrives before the first video frame is dropped: the session has no start time yet.
    private func append(_ buffer: CMSampleBuffer, to input: AVAssetWriterInput?, writer: AVAssetWriter) {
        guard sessionStarted, writer.status == .writing,
              let input = input, input.isReadyForMoreMediaData else { return }
        input.append(buffer)
    }

    /// Leftovers of a crashed broadcast; recent ones may belong to a live one, so keep them.
    private func removeStalePartials(in dir: URL) {
        let fm = FileManager.default
        let cutoff = Date().addingTimeInterval(-3600)
        let urls = (try? fm.contentsOfDirectory(at: dir, includingPropertiesForKeys: [.contentModificationDateKey])) ?? []
        for url in urls where url.pathExtension == "partial" {
            let modified = (try? url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
            if let modified = modified, modified < cutoff { try? fm.removeItem(at: url) }
        }
    }

    private func fail(_ message: String) {
        finishBroadcastWithError(NSError(domain: "RecorderApp", code: -1,
            userInfo: [NSLocalizedDescriptionKey: message]))
    }
}
