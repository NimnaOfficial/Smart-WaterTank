package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.BloodRed
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.OledCanvas
import com.example.ui.theme.ProPurple
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Reusable Obsidian Glass Cloud authentication form supporting both
 * Firebase Email & Password (with Forgot Password) and Credential Manager Google Sign-In.
 */
@Composable
fun CloudSignInPanel(
    isLoading: Boolean,
    authError: String?,
    infoMessage: String?,
    onEmailSignIn: (email: String, password: String) -> Unit,
    onForgotPassword: (email: String) -> Unit,
    onGoogleSignIn: () -> Unit,
    onClearFeedback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = email,
            onValueChange = {
                email = it
                if (authError != null || infoMessage != null) onClearFeedback()
            },
            label = { Text("Account Email") },
            placeholder = { Text("you@example.com") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Email,
                    contentDescription = "Email",
                    tint = LuminousCyan,
                    modifier = Modifier.size(18.dp)
                )
            },
            singleLine = true,
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
                imeAction = ImeAction.Next
            ),
            keyboardActions = KeyboardActions(
                onNext = { focusManager.moveFocus(FocusDirection.Down) }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("email_sign_in_input")
        )

        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                if (authError != null || infoMessage != null) onClearFeedback()
            },
            label = { Text("Password") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = "Password",
                    tint = ProPurple,
                    modifier = Modifier.size(18.dp)
                )
            },
            trailingIcon = {
                IconButton(
                    onClick = { passwordVisible = !passwordVisible },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("toggle_password_visibility")
                ) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (passwordVisible) "Hide password" else "Show password",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            },
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    focusManager.clearFocus()
                    if (!isLoading) onEmailSignIn(email, password)
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("password_sign_in_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(
                onClick = {
                    focusManager.clearFocus()
                    onForgotPassword(email)
                },
                enabled = !isLoading,
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .testTag("forgot_password_button")
            ) {
                Text(
                    text = "Forgot Password?",
                    style = MaterialTheme.typography.labelMedium,
                    color = LuminousCyan,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!authError.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = BloodRed.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, BloodRed.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("auth_error_banner")
            ) {
                Text(
                    text = authError,
                    style = MaterialTheme.typography.bodySmall,
                    color = BloodRed,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        if (!infoMessage.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = SuccessGreen.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("auth_info_banner")
            ) {
                Text(
                    text = infoMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = SuccessGreen,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        Button(
            onClick = {
                focusManager.clearFocus()
                onEmailSignIn(email, password)
            },
            enabled = !isLoading,
            colors = ButtonDefaults.buttonColors(
                containerColor = LuminousCyan,
                contentColor = OledCanvas
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("email_sign_in_button")
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = OledCanvas
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Signing In...", fontWeight = FontWeight.Bold)
            } else {
                Text("Sign In with Email", fontWeight = FontWeight.Bold)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HorizontalDivider(modifier = Modifier.weight(1f), color = GlassBorder)
            Text(
                text = "OR",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = TextMuted
            )
            HorizontalDivider(modifier = Modifier.weight(1f), color = GlassBorder)
        }

        OutlinedButton(
            onClick = {
                focusManager.clearFocus()
                onGoogleSignIn()
            },
            enabled = !isLoading,
            border = BorderStroke(1.dp, ProPurple.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("google_sign_in_button")
        ) {
            Text(
                text = "Sign in with Google",
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Obsidian Glass modal opened from Dashboard when Cloud Sync sign-in is required.
 */
@Composable
fun CloudSignInDialog(
    isLoading: Boolean,
    authError: String?,
    infoMessage: String?,
    onEmailSignIn: (email: String, password: String) -> Unit,
    onForgotPassword: (email: String) -> Unit,
    onGoogleSignIn: () -> Unit,
    onClearFeedback: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        GlassmorphicCard(
            accentGlow = LuminousCyan,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("cloud_sign_in_dialog")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "CLOUD SCADA SIGN IN",
                        style = MaterialTheme.typography.labelLarge,
                        color = LuminousCyan,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = "Use your IoT Email & Password or Google account",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    enabled = !isLoading,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("close_sign_in_dialog_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close sign in modal",
                        tint = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            CloudSignInPanel(
                isLoading = isLoading,
                authError = authError,
                infoMessage = infoMessage,
                onEmailSignIn = onEmailSignIn,
                onForgotPassword = onForgotPassword,
                onGoogleSignIn = onGoogleSignIn,
                onClearFeedback = onClearFeedback
            )
        }
    }
}
