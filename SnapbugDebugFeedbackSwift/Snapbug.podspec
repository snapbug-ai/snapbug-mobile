Pod::Spec.new do |s|
  s.name             = 'Snapbug'
  s.version          = '1.0.10'
  s.summary          = 'Snapbug SDK for iOS — debug inspection tool for mobile apps.'
  s.description      = <<-DESC
Snapbug SDK for iOS. Connect your app to the Snapbug Desktop app to inspect
network requests, analytics events, crashes, database queries and more in real time.
                       DESC
  s.homepage         = 'https://snapbug.ai'
  s.license          = { :type => 'Apache-2.0', :file => 'LICENSE' }
  s.author           = { 'Snapbug' => 'info@snapbug.ai' }
  # Not SnapbugSDK.xcframework.zip: that archive is the SPM binary target and holds
  # nothing but the framework, so `source_files` and the license below would resolve to
  # nothing and the pod would ship without the Swift wrapper — `import Snapbug` would
  # not give you `Snapbug.start()`. Snapbug-pod.zip carries the framework, the wrapper
  # sources and LICENSE together. Built by .github/workflows/publish_ios.yml.
  s.source           = {
    :http => "https://github.com/snapbug-ai/releases/releases/download/ios-#{s.version}/Snapbug-pod.zip"
  }

  s.platform         = :ios, '15.0'
  s.swift_version    = '5.9'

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
