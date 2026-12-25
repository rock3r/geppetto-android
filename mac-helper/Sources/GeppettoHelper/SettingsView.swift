// SPDX-License-Identifier: Apache-2.0
import AppKit
import HelperCore
import SwiftUI

/// What the settings window shows. `SettingsWindow` keeps it up to date.
final class SettingsModel: ObservableObject {
    struct Phone: Identifiable, Equatable {
        let id: String
        let name: String
        let pairedAt: Date
        let isConnected: Bool
    }

    @Published var version = ""
    @Published var phones: [Phone] = []
    @Published var login = LoginItem.State.off
    @Published var loginProblem: String?
    @Published var isAccessibilityAllowed = false

    var setLogin: (Bool) -> Void = { _ in }
    var openLoginItems: () -> Void = {}
    var allowAccessibility: () -> Void = {}
    var pair: () -> Void = {}
    var remove: (String) -> Void = { _ in }
}

struct SettingsView: View {
    @ObservedObject var model: SettingsModel
    @State private var leaving: SettingsModel.Phone?

    var body: some View {
        Form {
            Section { about }
            Section { login; accessibility }
            Section("Paired phones") { phones }
        }
        .formStyle(.grouped)
        .frame(width: 460)
        .fixedSize(horizontal: false, vertical: true)
        .confirmationDialog(
            "Remove \(leaving?.name ?? "this phone")?",
            isPresented: Binding(get: { leaving != nil }, set: { if !$0 { leaving = nil } }),
            presenting: leaving
        ) { phone in
            Button("Remove", role: .destructive) { model.remove(phone.id) }
        } message: { _ in
            Text("To use the helper from that phone again, pair it again.")
        }
    }

    private var about: some View {
        HStack(spacing: 14) {
            Image(nsImage: NSApp.applicationIconImage).resizable().frame(width: 64, height: 64).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 3) {
                Text("Geppetto Helper").font(.title2.bold())
                Text("Version \(model.version)").foregroundStyle(.secondary).textSelection(.enabled)
                HStack(spacing: 12) {
                    Link("Website", destination: URL(string: "https://github.com/rock3r/geppetto-android")!)
                    Link("Licence", destination: URL(string: "https://github.com/rock3r/geppetto-android/blob/main/LICENSE")!)
                }
            }
        }
        .padding(.vertical, 4)
    }

    private var login: some View {
        VStack(alignment: .leading, spacing: 8) {
            Toggle("Open at login", isOn: Binding(get: { model.login == .on }, set: { model.setLogin($0) }))
            if model.login == .blocked {
                note("macOS has this switched off. Turn on Geppetto Helper in System Settings, under Login Items.")
                Button("Open Login Items…") { model.openLoginItems() }
            } else if let problem = model.loginProblem {
                note(problem)
                Button("Open Login Items…") { model.openLoginItems() }
            }
        }
    }

    private var accessibility: some View {
        VStack(alignment: .leading, spacing: 4) {
            LabeledContent("Show the phone's keyboard automatically") {
                if model.isAccessibilityAllowed {
                    Text("Allowed")
                } else {
                    Button("Allow…") { model.allowAccessibility() }
                }
            }
            note("Opens when you select a text field on this Mac. Needs Accessibility access, but your text isn't read.")
        }
    }

    @ViewBuilder private var phones: some View {
        if model.phones.isEmpty { Text("No phone is paired yet.").foregroundStyle(.secondary) }
        ForEach(model.phones) { phone in
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(phone.name)
                    // Two phones of the same model have the same name, so the date tells them apart.
                    Text((phone.isConnected ? "Connected. " : "") + "Paired on \(phone.pairedAt.formatted(date: .abbreviated, time: .shortened))")
                        .font(.callout).foregroundStyle(.secondary)
                }
                Spacer()
                Button("Remove…") { leaving = phone }.accessibilityLabel("Remove \(phone.name)")
            }
        }
        Button("Pair a Phone…") { model.pair() }
    }

    private func note(_ text: String) -> some View {
        Text(text).font(.callout).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
    }
}
