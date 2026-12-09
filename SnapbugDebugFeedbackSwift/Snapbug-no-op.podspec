Pod::Spec.new do |s|
  s.name             = 'Snapbug-no-op'
  s.version          = '1.0.10'
  s.summary          = 'Inert build of the Snapbug SDK for Release configurations.'
  s.description      = <<-DESC
The release twin of the Snapbug pod: same `import SnapbugSDK` / `import Snapbug` API, every
call a no-op. Link it in Release and the live pod in Debug, and shipping builds neither carry
the inspector UI nor show the debug overlay to end users.

    pod 'Snapbug',       :configurations => ['Debug']
    pod 'Snapbug-no-op', :configurations => ['Release']
                       DESC
  s.homepage         = 'https://snapbug.ai'
  s.license          = { :type => 'Apache-2.0', :file => 'LICENSE' }
  s.author           = { 'Snapbug' => 'info@snapbug.ai' }
  s.source           = {
    :http => "https://github.com/snapbug-ai/releases/releases/download/ios-#{s.version}/Snapbug-no-op-pod.zip"
  }

  s.platform         = :ios, '15.0'
  s.swift_version    = '5.9'

  # Same Swift module name as the live pod, so `import Snapbug` compiles in both
  # configurations. Without it CocoaPods would derive `Snapbug_no_op` from the pod name and
  # every consumer's import would break in Release only.
  s.module_name      = 'Snapbug'

  # The very same wrapper sources as the live pod — they compile against either framework
  # because the no-op exports an identical Objective-C surface.
  s.source_files     = 'Sources/Snapbug/**/*.swift'
  s.vendored_frameworks = 'SnapbugSDK.xcframework'

  s.pod_target_xcconfig = {
    'DEFINES_MODULE' => 'YES',
    'EXCLUDED_ARCHS[sdk=iphonesimulator*]' => 'i386 x86_64',
  }

  # The XCFramework ships arm64 slices only, so an app target left free to build the
  # x86_64 simulator fails with "unsupported Swift architecture". Excluding it on the
  # pod target alone is not enough — the consumer's target needs it too.
  s.user_target_xcconfig = {
    'EXCLUDED_ARCHS[sdk=iphonesimulator*]' => 'i386 x86_64',
  }
end
