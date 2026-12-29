package com.voiceflow.keyboard.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.voiceflow.keyboard.BuildConfig
import com.voiceflow.keyboard.data.gemini.GeminiApiClient
import com.voiceflow.keyboard.data.gemini.GeminiKeyTestResult
import com.voiceflow.keyboard.data.model.OutputModes
import com.voiceflow.keyboard.data.model.OutputTone
import com.voiceflow.keyboard.data.prefs.AppPreferences
import com.voiceflow.keyboard.data.prefs.AppSettingsSnapshot
import com.voiceflow.keyboard.ime.KeyboardMode
import com.voiceflow.keyboard.updater.UpdatePolicy
import com.voiceflow.keyboard.ui.theme.VfAccentCyan
import com.voiceflow.keyboard.ui.theme.VfBorder
import com.voiceflow.keyboard.ui.theme.VfPrimary
import com.voiceflow.keyboard.ui.theme.VfRecordingRed
import com.voiceflow.keyboard.ui.theme.VfSuccess
import com.voiceflow.keyboard.ui.theme.VfSurface
import com.voiceflow.keyboard.ui.theme.VfSurfaceElevated
import com.voiceflow.keyboard.ui.theme.VfTextSecondary
import kotlinx.coroutines.launch

data class TranslatorPermissionStatus(
    val overlayGranted: Boolean,
    val accessibilityGranted: Boolean,
    val notificationListenerGranted: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    prefs: AppPreferences,
    settings: AppSettingsSnapshot,
    translatorStatus: TranslatorPermissionStatus,
    isCheckingUpdate: Boolean,
    updateStatusMessage: String?,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onToggleFloatingBubble: (Boolean) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val geminiClient = remember { GeminiApiClient() }

    var apiKeyText by remember { mutableStateOf(prefs.getApiKey()) }
    var showApiKey by remember { mutableStateOf(false) }
    var isTestingKey by remember { mutableStateOf(false) }
    var keyTestResult by remember { mutableStateOf<GeminiKeyTestResult?>(null) }

    val isPresetModel = OutputModes.MODEL_PRESETS.contains(settings.selectedModel)
    var modelDropdownExpanded by remember { mutableStateOf(false) }
    var useCustomModel by remember { mutableStateOf(!isPresetModel) }
    var customModelInput by remember {
        mutableStateOf(if (isPresetModel) "" else settings.selectedModel)
    }

    var customDefaultLang by remember {
        mutableStateOf(
            if (OutputModes.ALL_PRESETS.any { it.id.equals(settings.defaultOutputLanguage, true) }) ""
            else settings.defaultOutputLanguage
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Gemini API Key Card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = VfSurface,
            border = BorderStroke(1.dp, VfBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Gemini Developer API Key",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = if (settings.apiKeyConfigured) VfSuccess else VfTextSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (settings.apiKeyConfigured) "Keystore Encrypted" else "Not Set",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (settings.apiKeyConfigured) VfSuccess else VfTextSecondary
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Encrypted with Android Keystore AES-256-GCM. Sent only to generativelanguage.googleapis.com.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VfTextSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = apiKeyText,
                    onValueChange = {
                        apiKeyText = it
                        keyTestResult = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("API Key") },
                    placeholder = { Text("AIza…") },
                    singleLine = true,
                    visualTransformation = if (showApiKey) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showApiKey) "Hide key" else "Show key"
                            )
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VfPrimary,
                        unfocusedBorderColor = VfBorder,
                        focusedContainerColor = VfSurfaceElevated,
                        unfocusedContainerColor = VfSurfaceElevated
                    )
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            prefs.setApiKey(apiKeyText)
                            onShowMessage(
                                if (apiKeyText.isBlank()) "API key cleared."
                                else "API key saved securely."
                            )
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = VfPrimary),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Save Key", color = Color.White)
                    }
                    OutlinedButton(
                        onClick = {
                            val activeModel = if (useCustomModel && customModelInput.isNotBlank()) {
                                customModelInput.trim()
                            } else {
                                settings.selectedModel
                            }
                            prefs.setApiKey(apiKeyText)
                            isTestingKey = true
                            keyTestResult = null
                            scope.launch {
                                keyTestResult = geminiClient.testApiKey(apiKeyText, activeModel)
                                isTestingKey = false
                            }
                        },
                        enabled = !isTestingKey && apiKeyText.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, VfAccentCyan.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (isTestingKey) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = VfAccentCyan
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Testing…", color = VfAccentCyan)
                        } else {
                            Text("Test API Key", color = VfAccentCyan)
                        }
                    }
                }

                keyTestResult?.let { result ->
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (result.success) {
                            VfSuccess.copy(alpha = 0.14f)
                        } else {
                            VfRecordingRed.copy(alpha = 0.14f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (result.success) VfSuccess.copy(alpha = 0.5f) else VfRecordingRed.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (result.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (result.success) VfSuccess else VfRecordingRed,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = result.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (result.success) Color(0xFFBBF7D0) else Color(0xFFFECACA)
                            )
                        }
                    }
                }
            }
        }

        // 2. Gemini Model Selector Card
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = VfSurface,
            border = BorderStroke(1.dp, VfBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Gemini Model",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Default is gemini-3.5-flash-lite for fast, low-cost audio conversion. Switch to gemini-3.8-flash or any custom ID.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VfTextSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))

                ExposedDropdownMenuBox(
                    expanded = modelDropdownExpanded,
                    onExpandedChange = { modelDropdownExpanded = !modelDropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = if (useCustomModel) "Custom Model ID" else settings.selectedModel,
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth(),
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = modelDropdownExpanded)
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = VfPrimary,
                            unfocusedBorderColor = VfBorder,
                            focusedContainerColor = VfSurfaceElevated,
                            unfocusedContainerColor = VfSurfaceElevated
                        )
                    )
                    ExposedDropdownMenu(
                        expanded = modelDropdownExpanded,
                        onDismissRequest = { modelDropdownExpanded = false }
                    ) {
                        OutputModes.MODEL_PRESETS.forEach { preset ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(preset, fontWeight = FontWeight.Medium)
                                        Text(
                                            text = if (preset == OutputModes.DEFAULT_MODEL) {
                                                "Recommended • Fastest & lowest cost"
                                            } else {
                                                "Higher reasoning accuracy"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = VfTextSecondary
                                        )
                                    }
                                },
                                onClick = {
                                    useCustomModel = false
                                    prefs.setSelectedModel(preset)
                                    modelDropdownExpanded = false
                                    keyTestResult = null
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Custom Model ID…", fontWeight = FontWeight.Medium) },
                            onClick = {
                                useCustomModel = true
                                modelDropdownExpanded = false
                                keyTestResult = null
                            }
                        )
                    }
                }

                if (useCustomModel) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customModelInput,
                            onValueChange = { customModelInput = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("e.g. gemini-3.5-flash-lite") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = VfPrimary,
                                unfocusedBorderColor = VfBorder,
                                focusedContainerColor = VfSurfaceElevated,
                                unfocusedContainerColor = VfSurfaceElevated
                            )
                        )
                        Button(
                            onClick = {
                                if (customModelInput.isNotBlank()) {
                                    prefs.setSelectedModel(customModelInput.trim())
                                    onShowMessage("Model updated to ${customModelInput.trim()}")
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = VfPrimary),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Apply", color = Color.White)
                        }
                    }
                }
            }
        }

        // 3. Default Output Mode & Tone
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = VfSurface,
            border = BorderStroke(1.dp, VfBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Default Output Mode",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Input speech is always Auto-Detected. Pick your default output language and tone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VfTextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutputModes.PRIMARY_CHIPS.forEach { option ->
                        val selected = settings.defaultOutputLanguage.equals(option.id, true)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                customDefaultLang = ""
                                prefs.setDefaultOutputLanguage(option.id)
                            },
                            label = { Text(option.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = VfPrimary,
                                selectedLabelColor = Color.White
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customDefaultLang,
                        onValueChange = { customDefaultLang = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Or custom default language") },
                        placeholder = { Text("Gujarati, Spanish, Tamil…") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = VfPrimary,
                            unfocusedBorderColor = VfBorder,
                            focusedContainerColor = VfSurfaceElevated,
                            unfocusedContainerColor = VfSurfaceElevated
                        )
                    )
                    OutlinedButton(
                        onClick = {
                            if (customDefaultLang.isNotBlank()) {
                                prefs.setDefaultOutputLanguage(customDefaultLang.trim())
                                onShowMessage("Default mode set to ${customDefaultLang.trim()}")
                            }
                        },
                        enabled = customDefaultLang.isNotBlank(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Set")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Default Tone",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutputTone.entries.forEach { tone ->
                        val selected = settings.defaultTone.equals(tone.key, true)
                        FilterChip(
                            selected = selected,
                            onClick = { prefs.setDefaultTone(tone.key) },
                            label = { Text(tone.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = VfAccentCyan.copy(alpha = 0.25f),
                                selectedLabelColor = VfAccentCyan
                            )
                        )
                    }
                }
            }
        }

        // 3b. Default Keyboard View (Voice vs QWERTY)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = VfSurface,
            border = BorderStroke(1.dp, VfBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Default Keyboard View",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Choose which view VaaniFlow opens in when you tap any text field.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VfTextSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = settings.defaultKeyboardView == KeyboardMode.VOICE,
                        onClick = { prefs.setDefaultKeyboardView(KeyboardMode.VOICE) },
                        label = { Text("Voice (Mic)") },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = VfPrimary,
                            selectedLabelColor = Color.White
                        )
                    )
                    FilterChip(
                        selected = settings.defaultKeyboardView == KeyboardMode.TYPING,
                        onClick = { prefs.setDefaultKeyboardView(KeyboardMode.TYPING) },
                        label = { Text("QWERTY Keyboard") },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = VfPrimary,
                            selectedLabelColor = Color.White
                        )
                    )
                }
            }
        }

        // 3c. Screen Translator (Floating Bubble + Incoming Notification Auto-Translate)
        var customReadingLang by remember {
            mutableStateOf(
                if (listOf("Hindi", "Hinglish", "Marathi", "English").any { it.equals(settings.readingLanguage, true) }) ""
                else settings.readingLanguage
            )
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = VfSurface,
            border = BorderStroke(1.dp, VfBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Screen Translator",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Translate messages directly over WhatsApp, Instagram, Messenger, or Chrome — plus optional incoming notification previews.",
                    style = MaterialTheme.typography.bodySmall,
                    color = VfTextSecondary
                )

                Text(
                    text = "Reading Language (Default: Hindi)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Hindi", "Hinglish", "Marathi", "English").forEach { lang ->
                        val selected = settings.readingLanguage.equals(lang, true)
                        FilterChip(
                            selected = selected,
                            onClick = {
                                customReadingLang = ""
                                prefs.setReadingLanguage(lang)
                            },
                            label = { Text(lang) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = VfAccentCyan.copy(alpha = 0.25f),
                                selectedLabelColor = VfAccentCyan
                            )
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customReadingLang,
                        onValueChange = { customReadingLang = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Or custom reading language") },
                        placeholder = { Text("Gujarati, Tamil, Urdu…") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = VfPrimary,
                            unfocusedBorderColor = VfBorder,
                            focusedContainerColor = VfSurfaceElevated,
                            unfocusedContainerColor = VfSurfaceElevated
                        )
                    )
                    OutlinedButton(
                        onClick = {
                            if (customReadingLang.isNotBlank()) {
                                prefs.setReadingLanguage(customReadingLang.trim())
                                onShowMessage("Reading language set to ${customReadingLang.trim()}")
                            }
                        },
                        enabled = customReadingLang.isNotBlank(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Set")
                    }
                }

                ToggleRow(
                    title = "Enable Floating Translate Bubble",
                    subtitle = "Shows a draggable 🌐 bubble over any app to read and translate visible messages.",
                    checked = settings.screenTranslateBubbleEnabled,
                    onCheckedChange = onToggleFloatingBubble
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onRequestOverlayPermission,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(
                            1.dp,
                            if (translatorStatus.overlayGranted) VfSuccess.copy(alpha = 0.6f) else VfBorder
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = if (translatorStatus.overlayGranted) "Overlay ✓" else "Grant Overlay",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (translatorStatus.overlayGranted) VfSuccess else VfAccentCyan
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenAccessibilitySettings,
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(
                            1.dp,
                            if (translatorStatus.accessibilityGranted) VfSuccess.copy(alpha = 0.6f) else VfBorder
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = if (translatorStatus.accessibilityGranted) "Accessibility ✓" else "Accessibility",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (translatorStatus.accessibilityGranted) VfSuccess else VfAccentCyan
                        )
                    }
                }

                ToggleRow(
                    title = "Auto-Translate Incoming Notifications",
                    subtitle = "Optional previews for WhatsApp, WhatsApp Business, Instagram & Messenger.",
                    checked = settings.notificationTranslateEnabled,
                    onCheckedChange = { enable ->
                        prefs.setNotificationTranslateEnabled(enable)
                        if (enable && !translatorStatus.notificationListenerGranted) {
                            onOpenNotificationListenerSettings()
                        }
                    }
                )
                OutlinedButton(
                    onClick = onOpenNotificationListenerSettings,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(
                        1.dp,
                        if (translatorStatus.notificationListenerGranted) VfSuccess.copy(alpha = 0.6f) else VfBorder
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = if (translatorStatus.notificationListenerGranted) {
                            "Notification Access Enabled ✓"
                        } else {
                            "Grant Notification Access"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (translatorStatus.notificationListenerGranted) VfSuccess else VfAccentCyan
                    )
                }
            }
        }

        // 4. Reliability & Fallback Toggles
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = VfSurface,
            border = BorderStroke(1.dp, VfBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Reliability & Delivery",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                ToggleRow(
                    title = "Auto-Retry when internet returns",
                    subtitle = "Schedules WorkManager with NetworkType.CONNECTED for failed/pending recordings.",
                    checked = settings.autoRetryEnabled,
                    onCheckedChange = { prefs.setAutoRetryEnabled(it) }
                )
                ToggleRow(
                    title = "Auto-Copy to Clipboard",
                    subtitle = "Always copies finished transcripts as a backup even if you switch apps.",
                    checked = settings.autoCopyToClipboard,
                    onCheckedChange = { prefs.setAutoCopyToClipboardEnabled(it) }
                )
                ToggleRow(
                    title = "Whisper Mode Boost (Dheemi Aawaz)",
                    subtitle = "Uses AudioRecord with AGC, NoiseSuppressor, and soft gain boost to amplify very quiet speech cleanly.",
                    checked = settings.defaultWhisperBoost,
                    onCheckedChange = { prefs.setDefaultWhisperBoostEnabled(it) }
                )
            }
        }

        // 5. App Updates (Permanent Release Signing + Auto-Updater)
        val availableUpdate = settings.availableUpdate?.takeIf {
            UpdatePolicy.isUpdateAvailable(it.versionCode, BuildConfig.VERSION_CODE)
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = VfSurface,
            border = BorderStroke(1.dp, if (availableUpdate != null) VfAccentCyan.copy(alpha = 0.6f) else VfBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "App Updates",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelMedium,
                        color = VfAccentCyan
                    )
                }
                Text(
                    text = if (availableUpdate != null) {
                        "VaaniFlow v${availableUpdate.versionName} is ready — updates in place without losing your API key or history."
                    } else {
                        updateStatusMessage ?: "Auto-checks every 24 hours via GitHub Releases (zero API rate limits)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (availableUpdate != null) VfSuccess else VfTextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onCheckForUpdates,
                        enabled = !isCheckingUpdate,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (isCheckingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = VfAccentCyan
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Checking…")
                        } else {
                            Text("Check for Updates")
                        }
                    }
                    if (availableUpdate != null) {
                        Button(
                            onClick = onOpenUpdateDialog,
                            colors = ButtonDefaults.buttonColors(containerColor = VfPrimary),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Update v${availableUpdate.versionName}", color = Color.White)
                        }
                    }
                }
            }
        }

        // Technical specs footer
        Text(
            text = "Audio: M4A / AAC • 16 kHz • 32 kbps mono (~5 MB per 20 min)\n" +
                "API: Inline Base64 ≤ 20 MB • Gemini Files API resumable upload > 20 MB (auto-cleaned)",
            style = MaterialTheme.typography.labelSmall,
            color = VfTextSecondary,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = VfTextSecondary
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = VfPrimary
            )
        )
    }
}
