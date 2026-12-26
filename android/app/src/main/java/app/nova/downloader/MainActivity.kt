package app.nova.downloader

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.nova.downloader.data.AppLanguage
import app.nova.downloader.data.SettingsRepo
import app.nova.downloader.ui.screens.AppRoot
import app.nova.downloader.ui.screens.BackupLauncher
import app.nova.downloader.ui.screens.LanguageSwitch
import app.nova.downloader.ui.screens.ShareText
import app.nova.downloader.ui.screens.ToastFlow
import app.nova.downloader.ui.theme.NovaTheme
import app.nova.downloader.ui.theme.systemReducedMotion
import java.util.Locale

class MainActivity : FragmentActivity() {
    private val vm: AppViewModel by viewModels()

    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { vm.exportBackup(it) } }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importBackup(it) } }
    private val pickForVault = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { u ->
            val name = contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "file"
            vm.importToVault(u, name)
        }
    }
    private val askPerms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun attachBaseContext(base: Context) {
        val tag = SettingsRepo.languageTag(base)
        if (tag.isBlank()) { super.attachBaseContext(base); return }
        val cfg = Configuration(base.resources.configuration)
        val loc = Locale.forLanguageTag(tag)
        Locale.setDefault(loc)
        cfg.setLocale(loc); cfg.setLayoutDirection(loc)
        super.attachBaseContext(base.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)

        BackupLauncher.export = { createBackup.launch("nova-backup.json") }
        BackupLauncher.import = { openBackup.launch(arrayOf("application/json", "text/plain", "*/*")) }
        BackupLauncher.vaultPick = { pickForVault.launch(arrayOf("*/*")) }
        LanguageSwitch.apply = { l -> vm.updateSettings { it.copy(language = l) }; getSharedPreferences("nova_lang", MODE_PRIVATE).edit().putString("lang", l.tag).commit(); recreate() }
        ShareText.send = { s -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s), null)) }

        // Re-lock the vault whenever the app goes to the background.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { vm.lockVault() }
        })

        if (savedInstanceState == null) vm.handleIncoming(intent)
        requestRuntimePermissions()

        setContent {
            val s by vm.settings.collectAsState()
            NovaTheme(
                s.theme, s.palette,
                reducedMotion = s.reduceMotion || systemReducedMotion(),
                grain = s.grain, haptics = s.haptics,
                fontScale = s.fontScale, cornerScale = s.corners.scale,
                amoled = s.amoled, numerals = s.numerals, language = s.language, dynamicColor = s.dynamicColor,
                accentArgb = s.accentArgb(),
            ) {
                LaunchedEffect(Unit) { vm.effects.collect { handle(it) } }
                AppRoot(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from the battery-optimisation screen: refresh the status shown in Settings.
        vm.refreshBattery()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        vm.handleIncoming(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android 10+ allows reading the clipboard only while focused.
        if (hasFocus) runCatching {
            val cm = getSystemService(ClipboardManager::class.java)
            vm.onClipboard(cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString())
        }
    }

    private fun requestRuntimePermissions() {
        val need = buildList {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT < 29 && ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (need.isNotEmpty()) askPerms.launch(need.toTypedArray())
    }

    private fun handle(e: Effect) {
        when (e) {
            is Effect.Toast -> ToastFlow.value = if (e.arg != null) getString(e.res, e.arg) else getString(e.res)
            is Effect.ToastText -> ToastFlow.value = e.text
            is Effect.OpenExternal -> runCatching {
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(e.uri, e.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }.onFailure { ToastFlow.value = getString(R.string.no_app) }
            is Effect.Share -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(e.mime ?: "*/*").putExtra(Intent.EXTRA_STREAM, e.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
            is Effect.Intent_ -> runCatching { startActivity(e.intent) }.onFailure { ToastFlow.value = getString(R.string.no_app) }
            Effect.Authenticate -> authenticate()
            Effect.RequestStoragePermission -> requestRuntimePermissions()
        }
    }

    private fun authenticate() {
        val auth = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        when (BiometricManager.from(this).canAuthenticate(auth)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Unit
            else -> {
                // No screen lock at all: the vault cannot be protected, so it stays closed.
                ToastFlow.value = getString(R.string.vault_need_lock)
                runCatching { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                return
            }
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = vm.onAuthResult(true)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = vm.onAuthResult(false)
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle(getString(R.string.vault)).setSubtitle(getString(R.string.vault_prompt)).setAllowedAuthenticators(auth).build(),
        )
    }

    @Suppress("unused") private fun unusedLang() = AppLanguage.SYSTEM
}
