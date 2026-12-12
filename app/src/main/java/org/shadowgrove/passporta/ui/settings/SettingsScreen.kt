package org.shadowgrove.passporta.ui.settings

import android.content.Intent
import android.net.Uri

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.shadowgrove.passporta.R
import org.shadowgrove.passporta.data.settings.AppThemeColor
import org.shadowgrove.passporta.data.settings.AppThemeMode
import org.shadowgrove.passporta.data.backup.BackupFailure
import org.shadowgrove.passporta.data.backup.BackupResult
import org.shadowgrove.passporta.data.security.BackupPasswordStore
import org.shadowgrove.passporta.ui.model.PassPalette
import org.shadowgrove.passporta.ui.toUserMessage
import androidx.documentfile.provider.DocumentFile
import kotlin.math.roundToInt

/** Size of a color swatch in the color picker. */
private val SwatchSize = 44.dp

/** Size of the checkmark in the selected color swatch. */
private val SwatchCheckSize = 20.dp

/** Suggested file name for an exported backup; the user can still change it in the picker. */
private const val BACKUP_FILE_NAME = "passporta-backup.zip"

/**
 * MIME types accepted when picking a backup to import.
 *
 * Many file apps hand out `.zip` files with a generic type, so `application/octet-stream` is
 * accepted too - [org.shadowgrove.passporta.data.backup.BackupManager] itself detects whether the
 * archive is actually a valid backup.
 */
private val BACKUP_MIME_TYPES = arrayOf("application/zip", "application/octet-stream")

/**
 * App settings.
 *
 * Deliberately without a save button: every change applies immediately and is instantly
 * visible - for color and appearance, that is exactly the best feedback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val folderSuggestions by viewModel.folderSuggestions.collectAsStateWithLifecycle()
    val backupPasswordConfigured by viewModel.backupPasswordConfigured.collectAsStateWithLifecycle()

    // Not part of `settings`: the language is governed by AppCompatDelegate, not by our own
    // SharedPreferences store (see [AppLanguage]). A locale change recreates the activity almost
    // immediately, so plain `remember` is enough to reflect the choice until then.
    var language by remember { mutableStateOf(AppLanguage.current()) }
    var showBackupPasswordDialog by remember { mutableStateOf(false) }
    var backupPassword by remember { mutableStateOf("") }
    var backupPasswordConfirmation by remember { mutableStateOf("") }
    var backupPasswordError by remember { mutableStateOf<String?>(null) }
    // Saveable: the file picker or a rotation may recreate the activity in between.
    var importPasswordUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var importPassword by remember { mutableStateOf("") }
    var showImportPasswordDialog by rememberSaveable { mutableStateOf(false) }

    val resources = LocalResources.current
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val backupPasswordTooShortMessage = stringResource(R.string.settings_backup_password_too_short)
    val backupPasswordMismatchMessage = stringResource(R.string.settings_backup_password_mismatch)

    val automaticBackupFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
                .onSuccess { viewModel.setAutomaticBackupFolderUri(uri.toString()) }
        }
    }

    val automaticBackupFolderName = remember(settings.automaticBackupFolderUri) {
        settings.automaticBackupFolderUri
            ?.let(Uri::parse)
            ?.let { DocumentFile.fromTreeUri(context, it)?.name }
            ?.takeIf { it.isNotBlank() }
    }

    LaunchedEffect(viewModel, resources) {
        viewModel.backupResults.collect { result ->
            val reason = (result as? BackupResult.Failure)?.reason
            val needsPassword = importPasswordUri != null &&
                (reason == BackupFailure.PASSWORD_REQUIRED || reason == BackupFailure.INVALID_PASSWORD)
            if (needsPassword) {
                importPassword = ""
                showImportPasswordDialog = true
            }
            if (result is BackupResult.ImportSuccess) importPasswordUri = null
            // "Password required" is answered by the dialog itself; everything else is reported.
            if (reason != BackupFailure.PASSWORD_REQUIRED || !needsPassword) {
                snackbarHostState.showSnackbar(result.toUserMessage(resources))
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> uri?.let(viewModel::exportBackup) }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            importPasswordUri = uri
            importPassword = ""
            viewModel.importBackup(uri)
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.detail_back),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            SectionTitle(stringResource(R.string.settings_section_language))

            Column(modifier = Modifier.selectableGroup()) {
                AppLanguage.entries.forEach { option ->
                    ThemeModeOption(
                        label = stringResource(option.labelRes),
                        selected = language == option,
                        onSelect = {
                            language = option
                            viewModel.setLanguage(option)
                        },
                    )
                }
            }

            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_appearance))

            ColorPicker(
                selected = settings.themeColor,
                enabled = !settings.useDynamicColor,
                onSelect = viewModel::setThemeColor,
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_dynamic_color)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_dynamic_color_hint))
                },
                trailingContent = {
                    Switch(
                        checked = settings.useDynamicColor,
                        onCheckedChange = viewModel::setUseDynamicColor,
                    )
                },
                modifier = Modifier.clickable {
                    viewModel.setUseDynamicColor(!settings.useDynamicColor)
                },
            )

            SectionTitle(stringResource(R.string.settings_section_mode))

            Column(modifier = Modifier.selectableGroup()) {
                ThemeModeOption(
                    label = stringResource(R.string.settings_mode_system),
                    selected = settings.themeMode == AppThemeMode.SYSTEM,
                    onSelect = { viewModel.setThemeMode(AppThemeMode.SYSTEM) },
                )
                ThemeModeOption(
                    label = stringResource(R.string.settings_mode_light),
                    selected = settings.themeMode == AppThemeMode.LIGHT,
                    onSelect = { viewModel.setThemeMode(AppThemeMode.LIGHT) },
                )
                ThemeModeOption(
                    label = stringResource(R.string.settings_mode_dark),
                    selected = settings.themeMode == AppThemeMode.DARK,
                    onSelect = { viewModel.setThemeMode(AppThemeMode.DARK) },
                )
            }

            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_behaviour))

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_fullscreen)) },
                supportingContent = { Text(stringResource(R.string.settings_fullscreen_hint)) },
                trailingContent = {
                    Switch(
                        checked = settings.openBarcodeFullscreen,
                        onCheckedChange = viewModel::setOpenBarcodeFullscreen,
                    )
                },
                modifier = Modifier.clickable {
                    viewModel.setOpenBarcodeFullscreen(!settings.openBarcodeFullscreen)
                },
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_expired_in_folders)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_expired_in_folders_hint))
                },
                trailingContent = {
                    Switch(
                        checked = settings.showExpiredInFolders,
                        onCheckedChange = viewModel::setShowExpiredInFolders,
                    )
                },
                modifier = Modifier.clickable {
                    viewModel.setShowExpiredInFolders(!settings.showExpiredInFolders)
                },
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_upcoming_in_folders)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_upcoming_in_folders_hint))
                },
                trailingContent = {
                    Switch(
                        checked = settings.showUpcomingInFolders,
                        onCheckedChange = viewModel::setShowUpcomingInFolders,
                    )
                },
                modifier = Modifier.clickable {
                    viewModel.setShowUpcomingInFolders(!settings.showUpcomingInFolders)
                },
            )

            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_defaults))

            OutlinedTextField(
                value = settings.defaultOwnerName,
                onValueChange = viewModel::setDefaultOwnerName,
                label = { Text(stringResource(R.string.settings_default_owner_name)) },
                supportingText = { Text(stringResource(R.string.settings_default_owner_name_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )

            DefaultFolderPicker(
                selected = settings.defaultFolderName,
                folders = folderSuggestions,
                onSelect = viewModel::setDefaultFolderName,
            )

            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_backup))

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_backup_export)) },
                supportingContent = { Text(stringResource(R.string.settings_backup_export_hint)) },
                modifier = Modifier.clickable {
                    exportBackupLauncher.launch(BACKUP_FILE_NAME)
                },
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_backup_import)) },
                supportingContent = { Text(stringResource(R.string.settings_backup_import_hint)) },
                modifier = Modifier.clickable {
                    importBackupLauncher.launch(BACKUP_MIME_TYPES)
                },
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_backup_password)) },
                supportingContent = {
                    Text(
                        stringResource(
                            if (backupPasswordConfigured) {
                                R.string.settings_backup_password_enabled
                            } else {
                                R.string.settings_backup_password_disabled
                            },
                        ),
                    )
                },
                modifier = Modifier.clickable {
                    backupPassword = ""
                    backupPasswordConfirmation = ""
                    backupPasswordError = null
                    showBackupPasswordDialog = true
                },
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_backup_folder)) },
                supportingContent = {
                    Text(
                        automaticBackupFolderName
                            ?: stringResource(R.string.settings_backup_folder_none),
                    )
                },
                trailingContent = {
                    Row {
                        TextButton(onClick = { automaticBackupFolderLauncher.launch(null) }) {
                            Text(stringResource(R.string.settings_backup_folder_choose))
                        }
                        if (settings.automaticBackupFolderUri != null) {
                            TextButton(onClick = {
                                settings.automaticBackupFolderUri?.let(Uri::parse)?.let { uri ->
                                    runCatching {
                                        context.contentResolver.releasePersistableUriPermission(
                                            uri,
                                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                                        )
                                    }
                                }
                                viewModel.setAutomaticBackupFolderUri(null)
                            }) {
                                Text(stringResource(R.string.settings_backup_folder_remove))
                            }
                        }
                    }
                },
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.settings_backup_rolling_count,
                        settings.rollingBackupCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = settings.rollingBackupCount.toFloat(),
                    onValueChange = { viewModel.setRollingBackupCount(it.roundToInt()) },
                    valueRange = 1f..7f,
                    steps = 5,
                    enabled = settings.automaticBackupFolderUri != null,
                )
            }

            HorizontalDivider()
            SectionTitle(stringResource(R.string.settings_section_about))

            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_offline)) },
                supportingContent = { Text(stringResource(R.string.settings_offline_hint)) },
            )
        }
    }

    if (showBackupPasswordDialog) {
        AlertDialog(
            onDismissRequest = { showBackupPasswordDialog = false },
            title = { Text(stringResource(R.string.settings_backup_password_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.settings_backup_password_hint))
                    OutlinedTextField(
                        value = backupPassword,
                        onValueChange = {
                            backupPassword = it
                            backupPasswordError = null
                        },
                        label = { Text(stringResource(R.string.settings_backup_password_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = backupPasswordConfirmation,
                        onValueChange = {
                            backupPasswordConfirmation = it
                            backupPasswordError = null
                        },
                        label = { Text(stringResource(R.string.settings_backup_password_confirm_label)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    backupPasswordError?.let { error ->
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when {
                        backupPassword.length < BackupPasswordStore.MIN_PASSWORD_LENGTH ->
                            backupPasswordError = backupPasswordTooShortMessage
                        backupPassword != backupPasswordConfirmation ->
                            backupPasswordError = backupPasswordMismatchMessage
                        else -> {
                            viewModel.setBackupPassword(backupPassword.toCharArray())
                            backupPassword = ""
                            backupPasswordConfirmation = ""
                            showBackupPasswordDialog = false
                        }
                    }
                }) {
                    Text(stringResource(R.string.settings_backup_password_save))
                }
            },
            dismissButton = {
                Row {
                    if (backupPasswordConfigured) {
                        TextButton(onClick = {
                            viewModel.clearBackupPassword()
                            backupPassword = ""
                            backupPasswordConfirmation = ""
                            showBackupPasswordDialog = false
                        }) {
                            Text(stringResource(R.string.settings_backup_password_remove))
                        }
                    }
                    TextButton(onClick = { showBackupPasswordDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            },
        )
    }

    if (showImportPasswordDialog && importPasswordUri != null) {
        val dismissImport = {
            showImportPasswordDialog = false
            importPassword = ""
            importPasswordUri = null
        }
        AlertDialog(
            onDismissRequest = dismissImport,
            title = { Text(stringResource(R.string.settings_backup_import_password_title)) },
            text = {
                OutlinedTextField(
                    value = importPassword,
                    onValueChange = { importPassword = it },
                    label = { Text(stringResource(R.string.settings_backup_password_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = importPassword.isNotEmpty(),
                    onClick = {
                        val uri = importPasswordUri ?: return@TextButton
                        showImportPasswordDialog = false
                        viewModel.importBackup(uri, importPassword.toCharArray())
                        importPassword = ""
                    },
                ) {
                    Text(stringResource(R.string.settings_backup_import))
                }
            },
            dismissButton = {
                TextButton(onClick = dismissImport) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun ThemeModeOption(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = {
            // The button itself gets no onClick: the whole row is selectable, a second click
            // target in it would only be confusing for accessibility.
            RadioButton(selected = selected, onClick = null)
        },
        modifier = Modifier.clickable(role = Role.RadioButton, onClick = onSelect),
    )
}

/** Color selection as a row of round swatches. */
@Composable
private fun ColorPicker(
    selected: AppThemeColor,
    enabled: Boolean,
    onSelect: (AppThemeColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppThemeColor.entries.forEach { option ->
            ColorSwatch(
                color = option.previewColor(),
                selected = option == selected,
                enabled = enabled,
                contentDescription = option.label(),
                onClick = { onSelect(option) },
            )
        }
    }
}

@Composable
private fun ColorSwatch(
    color: Color,
    selected: Boolean,
    enabled: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val border = if (selected) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Box(
        modifier = Modifier
            .size(SwatchSize)
            .clip(CircleShape)
            .background(if (enabled) color else color.copy(alpha = 0.35f))
            .border(width = if (selected) 3.dp else 1.dp, color = border, shape = CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = contentDescription,
                // Contrast color instead of a fixed white: on amber, a white checkmark would
                // be barely visible. Same rule as for the pass colors.
                tint = PassPalette.from(color.toArgb()).content,
                modifier = Modifier.size(SwatchCheckSize),
            )
        }
    }
}

/** Vivid version of the base color - only for the preview in the selection. */
private fun AppThemeColor.previewColor(): Color = when (this) {

    AppThemeColor.INDIGO -> Color(0xFF3F51B5)
    AppThemeColor.TEAL -> Color(0xFF00796B)
    AppThemeColor.GREEN -> Color(0xFF2E7D32)
    AppThemeColor.AMBER -> Color(0xFFF9A825)
    AppThemeColor.ORANGE -> Color(0xFFE65100)
    AppThemeColor.RED -> Color(0xFFC62828)
    AppThemeColor.VIOLET -> Color(0xFF6A1B9A)
    AppThemeColor.SLATE -> Color(0xFF37474F)
}

@Composable
private fun AppThemeColor.label(): String = stringResource(
    when (this) {
        AppThemeColor.INDIGO -> R.string.settings_color_indigo
        AppThemeColor.TEAL -> R.string.settings_color_teal
        AppThemeColor.GREEN -> R.string.settings_color_green
        AppThemeColor.AMBER -> R.string.settings_color_amber
        AppThemeColor.ORANGE -> R.string.settings_color_orange
        AppThemeColor.RED -> R.string.settings_color_red
        AppThemeColor.VIOLET -> R.string.settings_color_violet
        AppThemeColor.SLATE -> R.string.settings_color_slate
    },
)

/**
 * Picker for the default folder of newly created passes.
 *
 * A closed dropdown instead of a free-text field: the value only makes sense as one of the
 * already existing folders (or the built-in default), so typos that would silently create a
 * stray new folder are ruled out entirely.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DefaultFolderPicker(
    selected: String,
    folders: List<String>,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.settings_default_folder_name)) },
            supportingText = { Text(stringResource(R.string.settings_default_folder_name_hint)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )

        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            folders.forEach { folder ->
                DropdownMenuItem(
                    text = { Text(folder) },
                    onClick = {
                        onSelect(folder)
                        expanded = false
                    },
                )
            }
        }
    }
}

/**
 * Label for a selectable display language.
 *
 * Kept next to the enum's usage instead of inside [AppLanguage] so the ViewModel layer stays free
 * of resource ids; the `when` is exhaustive, so a newly added language cannot be forgotten here.
 */
@get:StringRes
private val AppLanguage.labelRes: Int
    get() = when (this) {
        AppLanguage.SYSTEM -> R.string.settings_language_system
        AppLanguage.GERMAN -> R.string.settings_language_german
        AppLanguage.ENGLISH -> R.string.settings_language_english
    }


