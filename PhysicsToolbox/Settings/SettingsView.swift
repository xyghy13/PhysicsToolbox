import SwiftUI

/// App-wide settings and calibration storage.
enum Settings {
    static let demoModeKey = "demoMode"
    static let phoneModelKey = "phoneModel"
    static let customMassKey = "customPhoneMassGrams"

    enum PhoneModel: String, CaseIterable, Identifiable {
        case iPhone15, iPhone15Plus, custom
        var id: String { rawValue }

        var title: LocalizedStringResource {
            switch self {
            case .iPhone15: "iPhone 15 (171 g)"
            case .iPhone15Plus: "iPhone 15 Plus (201 g)"
            case .custom: "Custom"
            }
        }
    }

    /// Mass of the phone in kg (with any case, if the custom value includes it).
    static var phoneMass: Double {
        let model = PhoneModel(rawValue: UserDefaults.standard.string(forKey: phoneModelKey) ?? "") ?? .iPhone15
        switch model {
        case .iPhone15: return 0.171
        case .iPhone15Plus: return 0.201
        case .custom:
            let grams = UserDefaults.standard.double(forKey: customMassKey)
            return grams > 0 ? grams / 1000 : 0.171
        }
    }

    // Calibration values per tool.
    static func calibration(_ key: String, default value: Double) -> Double {
        UserDefaults.standard.object(forKey: "calibration.\(key)") as? Double ?? value
    }

    static func setCalibration(_ key: String, _ value: Double?) {
        if let value {
            UserDefaults.standard.set(value, forKey: "calibration.\(key)")
        } else {
            UserDefaults.standard.removeObject(forKey: "calibration.\(key)")
        }
    }

    static func resetAllCalibrations() {
        for key in UserDefaults.standard.dictionaryRepresentation().keys where key.hasPrefix("calibration.") {
            UserDefaults.standard.removeObject(forKey: key)
        }
    }
}

struct SettingsView: View {
    @Environment(\.dismiss) private var dismiss
    @AppStorage(Settings.demoModeKey) private var demoMode = false
    @AppStorage(Settings.phoneModelKey) private var phoneModel = Settings.PhoneModel.iPhone15.rawValue
    @AppStorage(Settings.customMassKey) private var customMass = 200.0
    @State private var confirmReset = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("Phone", selection: $phoneModel) {
                        ForEach(Settings.PhoneModel.allCases) { model in
                            Text(model.title).tag(model.rawValue)
                        }
                    }
                    if phoneModel == Settings.PhoneModel.custom.rawValue {
                        Stepper(value: $customMass, in: 100...400, step: 1) {
                            LabeledContent("Mass") {
                                Text(verbatim: "\(customMass.fixed(0)) g")
                            }
                        }
                    }
                } header: {
                    Text("Phone")
                } footer: {
                    Text("The spring lab uses the phone's mass. Include the case if you leave it on.")
                }

                Section {
                    Toggle("Demo mode", isOn: $demoMode)
                        .disabled(AppEnvironment.isSimulator)
                } footer: {
                    Text("Replaces the sensors with generated signals, to try the tools without an experiment. Always on in the simulator.")
                }

                Section {
                    Button("Reset all calibrations", role: .destructive) { confirmReset = true }
                } footer: {
                    Text("Zero points of the level and protractor, the sound meter offset and the light meter factor.")
                }

                Section("What the iPhone can't measure") {
                    Text("Temperature and humidity: the iPhone has no sensor apps can read. Use a Bluetooth thermometer.")
                    Text("Light: the ambient light sensor is private, so the light meter estimates lux from the camera.")
                    Text("Weight: 3D Touch was removed, so the screen can't be used as a scale.")
                }
                .font(.footnote)
            }
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
            .confirmationDialog("Reset all calibrations?", isPresented: $confirmReset, titleVisibility: .visible) {
                Button("Reset", role: .destructive) { Settings.resetAllCalibrations() }
            }
        }
    }
}
