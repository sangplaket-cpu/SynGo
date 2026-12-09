package com.syngo.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.syngo.app.BuildConfig
import com.syngo.app.R
import com.syngo.domain.model.ThemeMode

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var autofillActive by remember { mutableStateOf(viewModel.isAutofillEnabled()) }
    var showLegalDialog by remember { mutableStateOf(false) }
    var showSetupGuideDialog by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                autofillActive = viewModel.isAutofillEnabled()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (showLegalDialog) {
        AlertDialog(
            onDismissRequest = { showLegalDialog = false },
            title = { Text(stringResource(R.string.view_legal_terms)) },
            text = { Text(stringResource(R.string.legal_terms_body)) },
            confirmButton = {
                Button(onClick = { showLegalDialog = false }) {
                    Text(stringResource(R.string.ok_button))
                }
            }
        )
    }

    if (showSetupGuideDialog) {
        AlertDialog(
            onDismissRequest = { showSetupGuideDialog = false },
            title = { Text(stringResource(R.string.setup_guide_title)) },
            text = {
                Text(
                    text = stringResource(R.string.setup_guide_body),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                Button(onClick = { showSetupGuideDialog = false }) {
                    Text(stringResource(R.string.ok_button))
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )

        Text(
            text = stringResource(R.string.service_status_section),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )

        ServiceStatusCard(
            title = stringResource(R.string.autofill_title),
            isActive = autofillActive,
            onConfigure = {
                val intent = Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                context.startActivity(intent)
            }
        )

        Text(
            text = stringResource(R.string.security_section),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )

        Surface(
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.biometric_lock_title), fontWeight = FontWeight.Medium)
                    Text(
                        stringResource(R.string.biometric_lock_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = prefs.biometricLockEnabled,
                    onCheckedChange = viewModel::setBiometricLock
                )
            }
        }

        Text(
            text = stringResource(R.string.theme_section),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = prefs.themeMode == ThemeMode.SYSTEM,
                onClick = { viewModel.setThemeMode(ThemeMode.SYSTEM) },
                label = { Text(stringResource(R.string.theme_system)) }
            )
            FilterChip(
                selected = prefs.themeMode == ThemeMode.LIGHT,
                onClick = { viewModel.setThemeMode(ThemeMode.LIGHT) },
                label = { Text(stringResource(R.string.theme_light)) }
            )
            FilterChip(
                selected = prefs.themeMode == ThemeMode.DARK,
                onClick = { viewModel.setThemeMode(ThemeMode.DARK) },
                label = { Text(stringResource(R.string.theme_dark)) }
            )
        }

        Text(
            text = stringResource(R.string.update_section),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )

        Surface(
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.current_version, BuildConfig.VERSION_NAME),
                    fontWeight = FontWeight.Medium
                )
                when (val u = updateState) {
                    UpdateUiState.Idle -> {
                        OutlinedButton(onClick = viewModel::checkForUpdate) {
                            Text(stringResource(R.string.check_update))
                        }
                    }
                    UpdateUiState.Checking -> {
                        Text(
                            stringResource(R.string.checking_update),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    UpdateUiState.UpToDate -> {
                        Text(
                            stringResource(R.string.up_to_date),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedButton(onClick = viewModel::checkForUpdate) {
                            Text(stringResource(R.string.check_update))
                        }
                    }
                    is UpdateUiState.Available -> {
                        Text(
                            text = stringResource(R.string.update_available, u.info.latestVersion),
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                        if (u.info.releaseNotes.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.release_notes_label),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = u.info.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(onClick = { viewModel.downloadAndInstall(u.info.downloadUrl) }) {
                            Text(stringResource(R.string.install_update))
                        }
                    }
                    UpdateUiState.Downloading -> {
                        Text(
                            stringResource(R.string.downloading_update),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    is UpdateUiState.Error -> {
                        Text(
                            text = u.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        OutlinedButton(onClick = viewModel::checkForUpdate) {
                            Text(stringResource(R.string.check_update))
                        }
                    }
                }
            }
        }

        Text(
            text = stringResource(R.string.legal_section),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )

        Surface(
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.copyright_prefix),
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = stringResource(R.string.copyright_author),
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable {
                            uriHandler.openUri("https://muam.my.id")
                        }
                    )
                }
                OutlinedButton(onClick = { showSetupGuideDialog = true }) {
                    Text(stringResource(R.string.setup_guide_button))
                }
                OutlinedButton(onClick = { showLegalDialog = true }) {
                    Text(stringResource(R.string.view_legal_terms))
                }
            }
        }
    }
}

@Composable
private fun ServiceStatusCard(
    title: String,
    isActive: Boolean,
    onConfigure: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (isActive) {
                        stringResource(R.string.status_active)
                    } else {
                        stringResource(R.string.status_inactive)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
            }
            OutlinedButton(onClick = onConfigure) {
                Text(stringResource(R.string.open_system_settings))
            }
        }
    }
}
