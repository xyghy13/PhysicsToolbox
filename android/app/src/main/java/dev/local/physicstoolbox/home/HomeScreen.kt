package dev.local.physicstoolbox.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.local.physicstoolbox.AppEnvironment
import dev.local.physicstoolbox.AppSettings
import dev.local.physicstoolbox.ui.Palette
import dev.local.physicstoolbox.ui.tr

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpen: (ToolID) -> Unit, onSettings: () -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    fun matches(tool: ToolID): Boolean {
        if (search.isBlank()) return true
        val q = search.trim()
        return tr(tool.title).contains(q, true) || tr(tool.subtitle).contains(q, true) || tool.id.contains(q, true) ||
            tool.title.contains(q, true)
    }
    val favorites = AppSettings.favorites.mapNotNull { ToolID.fromId(it) }
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(tr("Physics Toolbox")) },
                actions = { IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, tr("Settings")) } },
                scrollBehavior = scroll,
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(
                    value = search, onValueChange = { search = it }, singleLine = true,
                    placeholder = { Text(tr("Search tools")) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (search.isNotEmpty()) IconButton(onClick = { search = "" }) { Icon(Icons.Filled.Clear, tr("Clear")) } },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                )
            }
            if (AppEnvironment.isSimulated) {
                item(span = { GridItemSpan(maxLineSpan) }) { SimulatedBanner() }
            }
            val favs = favorites.filter(::matches)
            if (favs.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle(tr("Favorites"), Palette.yellow) }
                items(favs, key = { "fav-" + it.id }) { ToolTile(it, true, onOpen) }
            }
            ToolCategory.entries.forEach { category ->
                val tools = ToolID.entries.filter { it.category == category && matches(it) }
                if (tools.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = category.name) { SectionTitle(tr(category.title), category.tint) }
                    items(tools, key = { it.id }) { ToolTile(it, it in favorites, onOpen) }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, tint: Color) {
    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = tint, modifier = Modifier.padding(top = 8.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ToolTile(tool: ToolID, isFavorite: Boolean, onOpen: (ToolID) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val available = tool.isAvailable
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .combinedClickable(
                    onClick = { onOpen(tool) },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        AppSettings.toggleFavorite(tool.id)
                    },
                    onLongClickLabel = if (isFavorite) tr("Remove from Favorites") else tr("Add to Favorites"),
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.size(38.dp).background(tool.category.tint.copy(alpha = 0.15f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) { Icon(tool.icon, null, tint = tool.category.tint) }
                Spacer(Modifier.weight(1f))
                if (isFavorite) Icon(Icons.Filled.Star, tr("Favorites"), tint = Palette.yellow, modifier = Modifier.size(16.dp))
            }
            Text(tr(tool.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2)
            Text(tr(tool.subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2, maxLines = 2)
            if (!available) Text(tr("Not available on this phone"), style = MaterialTheme.typography.labelSmall, color = Palette.red, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SimulatedBanner() {
    Row(
        Modifier.fillMaxWidth().background(Palette.purple.copy(alpha = 0.15f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.AutoFixHigh, null, tint = Palette.purple, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr("Demo mode: sensors are simulated"), color = Palette.purple, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}
