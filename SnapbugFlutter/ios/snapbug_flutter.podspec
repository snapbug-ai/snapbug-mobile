Pod::Spec.new do |s|
  s.name             = 'snapbug_flutter'
  # Keep in step with pubspec.yaml `version:`.
  s.version          = '1.0.11'
  s.summary          = 'Snapbug SDK for Flutter — debug inspection tool for mobile apps.'
  s.description      = <<-DESC
Snapbug SDK for Flutter. Inspect network requests, analytics events, crashes
and more in the Snapbug Desktop app.
                       DESC
  s.homepage         = 'https://snapbug.ai'
  s.license          = { :file => '../LICENSE' }
  s.author           = { 'Snapbug' => 'info@snapbug.ai' }
  s.source           = { :path => '.' }
  s.source_files     = 'Classes/**/*'
  s.dependency 'Flutter'
  s.platform         = :ios, '15.0'

  s.pod_target_xcconfig = {
    'DEFINES_MODULE' => 'YES',
    'EXCLUDED_ARCHS[sdk=iphonesimulator*]' => 'i386 x86_64',
  }
  # SnapbugSDK.xcframework ships arm64 slices only, so an app target left free to
  # build the x86_64 simulator fails with "unsupported Swift architecture".
  s.user_target_xcconfig = {
    'EXCLUDED_ARCHS[sdk=iphonesimulator*]' => 'i386 x86_64',
  }
  s.swift_version = '5.9'

  # Where SnapbugSDK comes from. Same switch as SnapbugDebugFeedbackSwift/Package.swift:
  #
  #   (default)                  the published Snapbug pod from CocoaPods trunk
  #   SNAPBUG_SDK_SOURCE=local   ios/Frameworks/SnapbugSDK.xcframework, built by
  #                              ./scripts/build-xcframework.sh
  #
  # The vendored path cannot be the default: ios/Frameworks is a build artefact, it is
  # gitignored and untracked, so a package published to pub.dev with it would ship
  # without the SDK and fail to link on anyone else's machine.
  if ENV['SNAPBUG_SDK_SOURCE'] == 'local'
    s.vendored_frameworks = 'Frameworks/SnapbugSDK.xcframework'
  else
    s.dependency 'Snapbug', '~> 1.0.8'
  end
end
