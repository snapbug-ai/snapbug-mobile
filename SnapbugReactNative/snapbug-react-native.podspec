require "json"
package = JSON.parse(File.read(File.join(__dir__, "package.json")))

Pod::Spec.new do |s|
  s.name         = "snapbug-react-native"
  s.version      = package["version"]
  s.summary      = package["description"]
  s.homepage     = package["homepage"]
  s.license      = package["license"]
  s.author       = package["author"]
  # Consumers get this pod from node_modules by path, never from git — the source repo
  # is private, so a :git source here would be an unusable URL in the podspec.
  s.source       = { :http => "https://registry.npmjs.org/#{s.name}/-/#{s.name}-#{s.version}.tgz" }

  s.platforms    = { :ios => "15.0" }
  s.source_files = "ios/**/*.{h,m,mm}"

  s.dependency "React-Core"

  s.pod_target_xcconfig = {
    'EXCLUDED_ARCHS[sdk=iphonesimulator*]' => 'i386 x86_64',
  }
  # SnapbugSDK.xcframework ships arm64 slices only, so an app target left free to
  # build the x86_64 simulator fails with "unsupported Swift architecture".
  s.user_target_xcconfig = {
    'EXCLUDED_ARCHS[sdk=iphonesimulator*]' => 'i386 x86_64',
  }

  # Where SnapbugSDK comes from. Same switch as SnapbugDebugFeedbackSwift/Package.swift:
  #
  #   (default)                  the published Snapbug pod from CocoaPods trunk
  #   SNAPBUG_SDK_SOURCE=local   ios/Frameworks/SnapbugSDK.xcframework, built by
  #                              ./scripts/build-xcframework.sh
  #
  # The vendored path cannot be the default: ios/Frameworks is a build artefact, it is
  # gitignored and excluded from the npm tarball, so a published package with it would
  # ship without the SDK and fail to link on anyone else's machine.
  if ENV['SNAPBUG_SDK_SOURCE'] == 'local'
    s.vendored_frameworks = "ios/Frameworks/SnapbugSDK.xcframework"
  else
    s.dependency "Snapbug", "~> 1.0.8"
  end
end
