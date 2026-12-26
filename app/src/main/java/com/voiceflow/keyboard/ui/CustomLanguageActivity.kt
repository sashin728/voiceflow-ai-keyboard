package com.voiceflow.keyboard.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.voiceflow.keyboard.data.prefs.AppPreferences
import com.voiceflow.keyboard.ui.theme.VfPrimary
import com.voiceflow.keyboard.ui.theme.VfSurface
import com.voiceflow.keyboard.ui.theme.VfTextSecondary
import com.voiceflow.keyboard.ui.theme.VoiceFlowTheme

/**
 * Lightweight translucent dialog launched from the keyboard's "+ Custom" button so users can
 * type any target language name using standard text input without IME self-recursion.
 */
class CustomLanguageActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = AppPreferences.getInstance(this)

        setContent {
            VoiceFlowTheme {
                var languageInput by remember { mutableStateOf("") }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { finish() },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {},
                        shape = RoundedCornerShape(20.dp),
                        color = VfSurface,
                        tonalElevation = 6.dp
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text(
                                text = "Custom Output Language",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Type any language or style (e.g., Nepali, Sindhi, Sanskrit, Hinglish formal, Tanglish).",
                                style = MaterialTheme.typography.bodySmall,
                                color = VfTextSecondary
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            OutlinedTextField(
                                value = languageInput,
                                onValueChange = { languageInput = it },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("e.g. Nepali or Tanglish") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = { finish() }) {
                                    Text("Cancel")
                                }
                                Button(
                                    onClick = {
                                        val cleaned = languageInput.trim()
                                        if (cleaned.isNotEmpty()) {
                                            prefs.setActiveLanguage(cleaned)
                                            finish()
                                        }
                                    },
                                    enabled = languageInput.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = VfPrimary)
                                ) {
                                    Text("Use Language")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
