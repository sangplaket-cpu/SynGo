package com.syngo.app

import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPasteGo
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.syngo.app.ui.binding.AppBindingScreen
import com.syngo.app.ui.bridge.BridgeScreen
import com.syngo.app.ui.scanner.ScannerScreen
import com.syngo.app.ui.settings.SettingsScreen
import com.syngo.app.ui.theme.SynGoTheme
import com.syngo.app.ui.vault.VaultScreen
import com.syngo.domain.repository.PreferencesRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Protect vault & TOTP codes from screenshots / screen recording (R-SEC-03)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        enableEdgeToEdge()

        setContent {
            val prefs by preferencesRepository.preferences.collectAsStateWithLifecycle(
                initialValue = com.syngo.domain.model.AppPreferences()
            )
            var isUnlocked by remember { mutableStateOf(!prefs.biometricLockEnabled) }

            LaunchedEffect(prefs.biometricLockEnabled) {
                if (!prefs.biometricLockEnabled) {
                    isUnlocked = true
                } else if (!isUnlocked) {
                    promptBiometricUnlock(
                        onSuccess = { isUnlocked = true }
                    )
                }
            }

            SynGoTheme(themeMode = prefs.themeMode) {
                if (!isUnlocked && prefs.biometricLockEnabled) {
                    LockGateScreen(
                        onUnlockClick = {
                            promptBiometricUnlock(onSuccess = { isUnlocked = true })
                        }
                    )
                } else {
                    SynGoRootNav()
                }
            }
        }
    }

    private fun promptBiometricUnlock(onSuccess: () -> Unit) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            onSuccess()
            return
        }

        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.unlock_prompt_title))
            .setSubtitle(getString(R.string.unlock_prompt_subtitle))
            .setAllowedAuthenticators(authenticators)
            .build()

        prompt.authenticate(info)
    }
}

@Composable
private fun LockGateScreen(onUnlockClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.Lock,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.unlock_prompt_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.unlock_prompt_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onUnlockClick) {
            Text(stringResource(R.string.unlock_button))
        }
    }
}

private object Routes {
    const val BRIDGE = "bridge"
    const val VAULT = "vault"
    const val SETTINGS = "settings"
    const val SCANNER = "scanner"
    const val BINDING = "binding/{accountId}/{issuer}"
}

@Composable
private fun SynGoRootNav() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute == Routes.BRIDGE || currentRoute == Routes.VAULT || currentRoute == Routes.SETTINGS

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    NavigationBarItem(
                        selected = currentRoute == Routes.BRIDGE,
                        onClick = {
                            navController.navigate(Routes.BRIDGE) {
                                popUpTo(Routes.BRIDGE) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(Icons.Outlined.ContentPasteGo, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_bridge)) }
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.VAULT,
                        onClick = {
                            navController.navigate(Routes.VAULT) {
                                popUpTo(Routes.BRIDGE)
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(Icons.Outlined.Shield, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_vault)) }
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.SETTINGS,
                        onClick = {
                            navController.navigate(Routes.SETTINGS) {
                                popUpTo(Routes.BRIDGE)
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_settings)) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.BRIDGE,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Routes.BRIDGE) {
                BridgeScreen(
                    onAddTargetApp = { accountId, label ->
                        navController.navigate("binding/$accountId/${Uri.encode(label)}")
                    }
                )
            }
            composable(Routes.VAULT) {
                VaultScreen(
                    onNavigateToScanner = { navController.navigate(Routes.SCANNER) },
                    onNavigateToBindApp = { accountId, issuer ->
                        navController.navigate("binding/$accountId/${Uri.encode(issuer)}")
                    }
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen()
            }
            composable(Routes.SCANNER) {
                ScannerScreen(onBack = { navController.popBackStack() })
            }
            composable(
                route = Routes.BINDING,
                arguments = listOf(
                    navArgument("accountId") { type = NavType.StringType },
                    navArgument("issuer") { type = NavType.StringType }
                )
            ) { entry ->
                val accountId = entry.arguments?.getString("accountId").orEmpty()
                val issuer = Uri.decode(entry.arguments?.getString("issuer").orEmpty())
                AppBindingScreen(
                    accountId = accountId,
                    issuer = issuer,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
