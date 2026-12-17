package io.snapbug.recorder.auth

import io.snapbug.recorder.platform.isDebugBuild
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import io.snapbug.recorder.designsystem.RecorderButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.jan.supabase.compose.auth.composable.rememberSignInWithGoogle
import io.github.jan.supabase.compose.auth.composeAuth
import io.snapbug.recorder.connection.EnvironmentDropdown
import io.snapbug.recorder.connection.RelayEnvironment
import org.jetbrains.compose.resources.stringResource
import recorderapp.composeapp.generated.resources.Res
import recorderapp.composeapp.generated.resources.login_back
import recorderapp.composeapp.generated.resources.login_google
import recorderapp.composeapp.generated.resources.login_optional_subtitle
import recorderapp.composeapp.generated.resources.login_subtitle
import recorderapp.composeapp.generated.resources.login_title

/**
 * Optional Google sign-in (shown only if the Supabase project is configured). The recorder
 * works fully without an account (see [io.snapbug.recorder.App]) — this screen is opened on
 * demand from Home; signing in only attaches the user's identity to the relay connection.
 * When [onDismiss] is non-null a back affordance is shown and the "optional" subtitle is used.
 */
@Composable
fun LoginScreen(
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    var busy by remember { mutableStateOf(false) }

    val supabase = SupabaseAuth.clientOrNull(RelayEnvironment.current)

    Box(modifier = modifier.fillMaxSize()) {
        if (onDismiss != null) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopStart).systemBarsPadding().padding(4.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(Res.string.login_back),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(Res.string.login_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(
                if (onDismiss != null) Res.string.login_optional_subtitle else Res.string.login_subtitle,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))

        // Dev is for us; release builds stay on production.
        if (isDebugBuild) {
            EnvironmentDropdown(
                selected = RelayEnvironment.current,
                onSelected = { RelayEnvironment.current = it },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
        }

        if (supabase != null) {
            val googleSignIn = supabase.composeAuth.rememberSignInWithGoogle(
                onResult = { busy = false },
            )
            RecorderButton(
                text = stringResource(Res.string.login_google),
                onClick = {
                    busy = true
                    googleSignIn.startFlow()
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
        }

        if (busy) {
            Spacer(Modifier.height(16.dp))
            CircularProgressIndicator(modifier = Modifier.height(24.dp))
        }

    }
    }
}
