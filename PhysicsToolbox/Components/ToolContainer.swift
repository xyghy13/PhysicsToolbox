import SwiftUI

/// Standard frame for a tool screen: title, help button, demo-mode badge, grouped background.
struct ToolContainer<Content: View>: View {
    let tool: ToolID
    var scrolls = true
    @ViewBuilder var content: Content
    @State private var showHelp = false

    var body: some View {
        Group {
            if scrolls {
                ScrollView {
                    VStack(spacing: 16) {
                        header
                        content
                    }
                    .padding()
                }
            } else {
                VStack(spacing: 0) {
                    header.padding(.horizontal).padding(.top, 4)
                    content
                }
            }
        }
        .background(Color(.systemGroupedBackground))
        .navigationTitle(Text(tool.title))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button {
                    showHelp = true
                } label: {
                    Label("How it works", systemImage: "info.circle")
                }
            }
        }
        .sheet(isPresented: $showHelp) {
            ToolHelpSheet(tool: tool)
        }
    }

    @ViewBuilder
    private var header: some View {
        if AppEnvironment.isSimulated {
            Label("Simulated sensor data", systemImage: "wand.and.stars")
                .font(.caption.bold())
                .foregroundStyle(.purple)
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(.purple.opacity(0.12), in: Capsule())
        }
    }
}

struct ToolHelpSheet: View {
    let tool: ToolID
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Label {
                        Text(tool.title).font(.title2.bold())
                    } icon: {
                        Image(systemName: tool.symbol).foregroundStyle(tool.category.tint)
                    }
                    let help = ToolHelp.text(for: tool)
                    VStack(alignment: .leading, spacing: 6) {
                        Text("How it works").font(.headline)
                        Text(help.principle)
                    }
                    VStack(alignment: .leading, spacing: 6) {
                        Text("How to use it").font(.headline)
                        Text(help.usage)
                    }
                    VStack(alignment: .leading, spacing: 6) {
                        Text("Accuracy").font(.headline)
                        Text(help.accuracy)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding()
            }
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// A card section inside a tool.
struct Card<Content: View>: View {
    var title: LocalizedStringKey?
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let title {
                Text(title)
                    .font(.subheadline.bold())
                    .foregroundStyle(.secondary)
            }
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
    }
}
