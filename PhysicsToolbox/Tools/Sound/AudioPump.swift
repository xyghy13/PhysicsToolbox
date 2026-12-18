import SwiftUI

enum AudioState: Equatable {
    case starting, running, denied, failed
}

/// Runs the microphone for as long as the calling task runs and hands every captured sample
/// to `process` on the main thread, about 30 times a second.
@MainActor
func pumpAudio(scenario: AudioScenario = .tone, state: (AudioState) -> Void, process: ([Float], Double) -> Void) async {
    let input = AudioInputService.shared
    state(.starting)
    switch await input.start(scenario: scenario) {
    case .denied:
        state(.denied)
        return
    case .failed:
        state(.failed)
        return
    case .running:
        state(.running)
    }
    while !Task.isCancelled {
        try? await Task.sleep(for: .milliseconds(33))
        let samples = input.drain()
        if !samples.isEmpty { process(samples, input.sampleRate) }
    }
    input.stop()
}

/// Shown above a sound tool while the microphone isn't delivering.
struct AudioStateNotice: View {
    let state: AudioState

    var body: some View {
        switch state {
        case .denied:
            PermissionNotice(message: "Microphone access is off. Allow it in Settings to use the sound tools.")
        case .failed:
            UnavailableNotice(message: "The microphone couldn't be started. Another app may be using it.")
        case .starting, .running:
            EmptyView()
        }
    }
}
