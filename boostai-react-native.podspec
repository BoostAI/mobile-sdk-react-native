require 'json'

package = JSON.parse(File.read(File.join(__dir__, 'package.json')))

Pod::Spec.new do |s|
  s.name         = "boostai-react-native"
  s.version      = package['version']
  s.summary      = package['description']
  s.homepage     = "https://github.com/BoostAI/mobile-sdk-react-native"
  s.license      = package['license']
  s.authors      = package['author']

  s.platforms    = { :ios => "15.1" }
  s.source       = { :git => package['repository']['url'], :tag => "v#{s.version}" }

  s.source_files = "ios/**/*.{h,m,swift}"

  s.dependency "React-Core"
  s.dependency "BoostAI", "~> 1.3"

  s.swift_version = '5.0'

  # Native converter unit tests (XCTest). Only built when a Podfile opts in with
  # `:testspecs => ['Tests']`; `ios-tests/` is outside `source_files` and not shipped to npm.
  s.test_spec 'Tests' do |t|
    t.source_files = 'ios-tests/**/*.swift'
    t.frameworks = 'XCTest'
    # The test bundle has no app host. React Native's prebuilt React.framework (the default from RN
    # 0.89) links hermesvm.framework, which is only embedded in the bundle when it is a dependency.
    t.dependency 'hermes-engine'
  end
end
