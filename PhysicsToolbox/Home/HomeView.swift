import SwiftUI

struct HomeView: View {
    @State private var path: [ToolID] = AppEnvironment.initialTool.map { [$0] } ?? []
    @State private var search = ""
    @State private var showSettings = false
    @AppStorage("favoriteTools") private var favoritesRaw = ""

    private var favorites: [ToolID] {
        favoritesRaw.split(separator: ",").compactMap { ToolID(rawValue: String($0)) }
    }

    private func matches(_ tool: ToolID) -> Bool {
        guard !search.isEmpty else { return true }
        return String(localized: tool.title).localizedCaseInsensitiveContains(search)
            || String(localized: tool.subtitle).localizedCaseInsensitiveContains(search)
            || tool.rawValue.localizedCaseInsensitiveContains(search)
    }

    private func toggleFavorite(_ tool: ToolID) {
        var list = favorites
        if let i = list.firstIndex(of: tool) { list.remove(at: i) } else { list.append(tool) }
        favoritesRaw = list.map(\.rawValue).joined(separator: ",")
    }

    private let columns = [GridItem(.adaptive(minimum: 160), spacing: 12)]

    var body: some View {
        NavigationStack(path: $path) {
            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    if AppEnvironment.isSimulated {
                        SimulatedBanner()
                    }
                    let favs = favorites.filter(matches)
                    if !favs.isEmpty {
                        section(title: "Favorites", tint: .yellow, tools: favs)
                    }
                    ForEach(ToolCategory.allCases) { category in
                        let tools = ToolID.allCases.filter { $0.category == category && matches($0) }
                        if !tools.isEmpty {
                            section(title: category.title, tint: category.tint, tools: tools)
                        }
                    }
                }
                .padding()
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("Physics Toolbox")
            .searchable(text: $search, prompt: Text("Search tools"))
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        showSettings = true
                    } label: {
                        Label("Settings", systemImage: "gearshape")
                    }
                }
            }
            .sheet(isPresented: $showSettings) { SettingsView() }
            .navigationDestination(for: ToolID.self) { tool in
                tool.destination
            }
        }
    }

    private func section(title: LocalizedStringResource, tint: Color, tools: [ToolID]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(title)
                .font(.title3.bold())
                .foregroundStyle(tint)
            LazyVGrid(columns: columns, spacing: 12) {
                ForEach(tools) { tool in
                    NavigationLink(value: tool) {
                        ToolTile(tool: tool, isFavorite: favorites.contains(tool))
                    }
                    .buttonStyle(.plain)
                    .contextMenu {
                        Button {
                            toggleFavorite(tool)
                        } label: {
                            if favorites.contains(tool) {
                                Label("Remove from Favorites", systemImage: "star.slash")
                            } else {
                                Label("Add to Favorites", systemImage: "star")
                            }
                        }
                    }
                }
            }
        }
    }
}

struct ToolTile: View {
    let tool: ToolID
    let isFavorite: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Image(systemName: tool.symbol)
                    .font(.title2)
                    .foregroundStyle(tool.category.tint)
                    .frame(width: 36, height: 36)
                    .background(tool.category.tint.opacity(0.15), in: RoundedRectangle(cornerRadius: 10))
                Spacer()
                if isFavorite {
                    Image(systemName: "star.fill").foregroundStyle(.yellow).font(.caption)
                }
            }
            Text(tool.title)
                .font(.headline)
                .lineLimit(2, reservesSpace: true)
                .multilineTextAlignment(.leading)
            Text(tool.subtitle)
                .font(.caption)
                .foregroundStyle(.secondary)
                .lineLimit(2, reservesSpace: true)
                .multilineTextAlignment(.leading)
            if !tool.isAvailable {
                Text("Not available on this iPhone")
                    .font(.caption2.bold())
                    .foregroundStyle(.red)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
        .opacity(tool.isAvailable ? 1 : 0.6)
        .contentShape(RoundedRectangle(cornerRadius: 16))
    }
}

struct SimulatedBanner: View {
    var body: some View {
        Label("Demo mode: sensors are simulated", systemImage: "wand.and.stars")
            .font(.footnote.bold())
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(.purple.opacity(0.15), in: RoundedRectangle(cornerRadius: 12))
            .foregroundStyle(.purple)
    }
}
