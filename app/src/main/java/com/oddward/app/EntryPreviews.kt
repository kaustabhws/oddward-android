@file:android.annotation.SuppressLint("ViewModelConstructorInComposable")

package com.oddward.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.oddward.app.account.AccountMode
import com.oddward.app.account.AccountScreen
import com.oddward.app.account.AccountViewModel
import com.oddward.app.onboarding.OnboardingScreen
import com.oddward.app.onboarding.WelcomeScreen
import com.oddward.core.designsystem.OddwardTheme

@Preview(name = "Welcome", widthDp = 393, heightDp = 852, showBackground = true)
@Composable
private fun WelcomePreview() = OddwardTheme { WelcomeScreen({}, {}, {}) }

@Preview(name = "Discover", widthDp = 393, heightDp = 852, showBackground = true)
@Composable
private fun DiscoverPreview() = OddwardTheme { OnboardingScreen(0, {}, {}) }

@Preview(name = "Stories", widthDp = 393, heightDp = 852, showBackground = true)
@Composable
private fun StoriesPreview() = OddwardTheme { OnboardingScreen(1, {}, {}) }

@Preview(name = "Sign in", widthDp = 393, heightDp = 852, showBackground = true)
@Composable
private fun SignInPreview() = OddwardTheme {
    AccountScreen(AccountMode.SignIn, {}, {}, {}, {}, model = AccountViewModel())
}

@Preview(name = "Sign up", widthDp = 393, heightDp = 852, showBackground = true)
@Composable
private fun SignUpPreview() = OddwardTheme {
    AccountScreen(AccountMode.SignUp, {}, {}, {}, {}, model = AccountViewModel())
}

@Preview(name = "Small phone · large text", widthDp = 320, heightDp = 640, fontScale = 2f, showBackground = true)
@Composable
private fun LargeTextPreview() = OddwardTheme {
    AccountScreen(AccountMode.SignUp, {}, {}, {}, {}, model = AccountViewModel())
}
