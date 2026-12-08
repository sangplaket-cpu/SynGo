package com.syngo.app.ui.binding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syngo.app.R
import com.syngo.domain.model.InputMode
import com.syngo.domain.model.InstalledAppInfo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBindingScreen(
    accountId: String,
    issuer: String,
    onBack: () -> Unit,
    viewModel: AppBindingViewModel = hiltViewModel()
) {
    LaunchedEffect(accountId) {
        viewModel.init(accountId)
    }

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingBrowserApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var browserUrlInput by remember { mutableStateOf("") }
    var showBankingBlockedDialog by remember { mutableStateOf(false) }

    if (showBankingBlockedDialog) {
        AlertDialog(
            onDismissRequest = { showBankingBlockedDialog = false },
            title = { Text(stringResource(R.string.banking_blocked_title)) },
            text = { Text(stringResource(R.string.banking_blocked_body)) },
            confirmButton = {
                Button(onClick = { showBankingBlockedDialog = false }) {
                    Text(stringResource(R.string.ok_button))
                }
            }
        )
    }

    pendingBrowserApp?.let { browserApp ->
        val urlValid = browserUrlInput.trim().contains(".") && browserUrlInput.trim().length >= 4
        AlertDialog(
            onDismissRequest = { pendingBrowserApp = null },
            title = { Text(stringResource(R.string.url_filter_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.url_filter_dialog_subtitle, browserApp.label),
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = browserUrlInput,
                        onValueChange = { browserUrlInput = it },
                        label = { Text(stringResource(R.string.url_filter_label)) },
                        placeholder = { Text(stringResource(R.string.url_filter_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = urlValid,
                    onClick = {
                        pendingBrowserApp = null
                        viewModel.bindToApp(
                            app = browserApp,
                            targetUrlFilter = browserUrlInput,
                            onDone = onBack
                        )
                    }
                ) {
                    Text(stringResource(R.string.save_rule))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingBrowserApp = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${stringResource(R.string.binding_title)}: $issuer") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = stringResource(R.string.input_mode_label),
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.selectedMode == InputMode.BOTH,
                        onClick = { viewModel.onModeChange(InputMode.BOTH) },
                        label = { Text(stringResource(R.string.mode_both)) }
                    )
                    FilterChip(
                        selected = state.selectedMode == InputMode.AUTOFILL,
                        onClick = { viewModel.onModeChange(InputMode.AUTOFILL) },
                        label = { Text(stringResource(R.string.mode_autofill)) }
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.auto_submit_label))
                    Switch(
                        checked = state.autoSubmit,
                        onCheckedChange = viewModel::onAutoSubmitChange
                    )
                }

                OutlinedTextField(
                    value = state.authLabelFilter,
                    onValueChange = viewModel::onAuthFilterChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.auth_filter_label)) },
                    placeholder = { Text(stringResource(R.string.auth_filter_hint)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = viewModel::onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.search_apps_hint)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
            }

            if (state.isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.apps, key = { it.packageName }) { app ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (viewModel.isBankingPackage(app.packageName)) {
                                        showBankingBlockedDialog = true
                                    } else if (viewModel.isBrowserPackage(app.packageName)) {
                                        browserUrlInput = ""
                                        pendingBrowserApp = app
                                    } else {
                                        viewModel.bindToApp(app = app, onDone = onBack)
                                    }
                                },
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(app.label, fontWeight = FontWeight.Medium)
                                Text(
                                    text = app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
