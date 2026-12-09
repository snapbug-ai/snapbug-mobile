Pod::Spec.new do |s|
  s.name             = 'Snapbug-lite'
  s.version          = '1.0.10'
  s.summary          = 'Release-build bug reporting for Snapbug: shake → report sheet → your cloud inbox.'
  s.description      = <<-DESC
The release alternative to Snapbug-no-op: same `import Snapbug` API, no inspector and no debug
overlay, but a shake (or `Snapbug.report()`) opens a native report sheet — screenshot,
optional arrows, a description — and sends it to your project's cloud inbox, from where the
Snapbug desktop picks it up. Configured only from Info.plist: `SnapbugKey` (the project's
`sb_pub_…` ingest key; without it the pod stays inert), optional `SnapbugServer` and
`SnapbugShake`.

    pod 'Snapbug',      :configurations => ['Debug']
    pod 'Snapbug-lite', :configurations => ['Release']
                       DESC
  s.homepage         = 'https://snapbug.ai'
  s.license          = { :type => 'Apache-2.0', :file => 'LICENSE' }
  s.author           = { 'Snapbug' => 'info@snapbug.ai' }
  s.source           = {
    :http => "https://github.com/snapbug-ai/releases/releases/download/ios-#{s.version}/Snapbug-lite-pod.zip"
  }

  s.platform         = :ios, '15.0'
  s.swift_version    = '5.9'

  # Same Swift module name as the live pod, so `import Snapbug` compiles in both
  # configurations. Without it CocoaPods would derive `Snapbug_lite` from the pod name and
  # every consumer's import would break in Release only.
  s.module_name      = 'Snapbug'

  # The very same wrapper sources as the live pod. The lite framework exports the no-op
  # surface with its own SnapbugDebugFeedbackIos — shake, screenshot and the UIKit report
  # sheet live there, in Kotlin; SNAPBUG_LITE only skips the live-only plugin setup and the
  # debug-menu shortcut in Snapbug.start().
  s.source_files     = 'Sources/Snapbug/**/*.swift'
  s.vendored_frameworks = 'SnapbugSDK.xcframework'

  s.pod_target_xcconfig = {
    'DEFINES_MODULE' => 'YES',
    'SWIFT_ACTIVE_COMPILATION_CONDITIONS' => '$(inherited) SNAPBUG_LITE',
    'EXCLUDED_ARCHS[sdk=iphonesimulator*]' => 'i386 x86_64',
  }

  # The XCFramework ships arm64 slices only, so an app target left free to build the
  # x86_64 simulator fails with "unsupported Swift architecture". Excluding it on the
  # pod target alone is not enough — the consumer's target needs it too.
  s.user_target_xcconfig = {
    'EXCLUDED_ARCHS[sdk=iphonesimulator*]' => 'i386 x86_64',
  }
end
