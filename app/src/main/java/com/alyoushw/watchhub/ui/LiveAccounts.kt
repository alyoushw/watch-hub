package com.alyoushw.watchhub.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Live channels with the saved IPTV accounts as chips on top (or beside the search when held sideways). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountLiveChannels() {
    val settings = appContainer().settings
    val accounts by settings.xtreamAccounts.collectAsStateWithLifecycle()
    val active by settings.xtream.collectAsStateWithLifecycle()
    val usable = accounts.filter { it.isComplete }
    val sideways = isWideShort()
    val chips: @Composable () -> Unit = {
        LazyRow(
            if (sideways) Modifier.widthIn(max = 300.dp) else Modifier,
            contentPadding = PaddingValues(horizontal = if (sideways) 0.dp else 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(usable, key = { it.id }) { acc ->
                FilterChip(selected = active.id == acc.id,
                    onClick = { settings.setActiveXtream(acc.id) },
                    label = { Text(acc.label) }, modifier = Modifier.focusFrame())
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (!sideways) chips()
        Box(Modifier.weight(1f)) {
            LiveChannels(showAccounts = false, accountOverride = null, leading = if (sideways) chips else null)
        }
    }
}
