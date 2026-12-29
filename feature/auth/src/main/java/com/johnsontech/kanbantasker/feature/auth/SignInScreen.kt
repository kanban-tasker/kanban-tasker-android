@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerLogo

@Composable
fun SignInScreen(
    state: AuthUiState,
    googleSignInEnabled: Boolean,
    actions: AuthProviderActions,
    onServerSignIn: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    microsoftEnabled: Boolean = true,
    appleEnabled: Boolean = true,
    independent: Boolean = onServerSignIn != null,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .safeDrawingPadding()
                .padding(horizontal = 28.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        KanbanTaskerLogo()
        Text(
            "Kanban Tasker",
            Modifier.padding(top = 18.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            if (independent) "Sign in to your own server." else "Your boards, lists, calendar, and Kora workspace—securely synchronized through Kanban Cloud.",
            Modifier.padding(top = 10.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(28.dp))
        if (onServerSignIn != null) {
            Button(onClick = onServerSignIn, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
                Text("Continue with single sign-on")
            }
        } else {
            if (microsoftEnabled) {
                Button(onClick = actions.onMicrosoftSignIn, enabled = !state.loading, modifier = Modifier.fillMaxWidth()) {
                    Text("Continue with Microsoft")
                }
            }
            if (appleEnabled) {
                OutlinedButton(
                    onClick = actions.onAppleSignIn,
                    enabled = !state.loading,
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                ) {
                    Text("Continue with Apple")
                }
            }
            if (!googleSignInEnabled && !microsoftEnabled && !appleEnabled) {
                Text(
                    "Apple sign-in needs Android 12 or newer and a verified link to your server. " +
                        "Reopen the app after verification or contact your server administrator.",
                    textAlign = TextAlign.Center,
                )
            }
            if (googleSignInEnabled) {
                GoogleSignInButton(
                    image = painterResource(R.drawable.google_sign_in_button),
                    enabled = !state.loading,
                    onClick = actions.onGoogleSignIn,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        if (state.loading) CircularProgressIndicator(Modifier.padding(top = 20.dp))
        state.error?.let {
            Text(it, Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
        state.notice?.let {
            Text(it, Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        }
    }
}

data class AuthProviderActions(
    val onMicrosoftSignIn: () -> Unit,
    val onAppleSignIn: () -> Unit,
    val onGoogleSignIn: () -> Unit,
)

@Composable
private fun GoogleSignInButton(
    image: Painter,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = image,
        contentDescription = "Sign in with Google",
        modifier =
            modifier
                .width(240.dp)
                .aspectRatio(4.5f)
                .alpha(if (enabled) 1f else 0.38f)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                ),
    )
}
