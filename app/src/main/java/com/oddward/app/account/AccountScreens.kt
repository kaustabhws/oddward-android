package com.oddward.app.account

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oddward.app.R
import com.oddward.app.BuildConfig
import com.oddward.app.ui.*
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassScene

@Composable
fun AccountScreen(
    mode: AccountMode,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onSignUp: () -> Unit,
    onReset: () -> Unit,
    model: AccountViewModel = viewModel(),
) {
    val state = model.state
    val signIn = mode == AccountMode.SignIn
    val signUp = mode == AccountMode.SignUp
    val keyboard = LocalSoftwareKeyboardController.current
    val activity = LocalActivity.current
    val uriHandler = LocalUriHandler.current
    val google = {
        model.googleSignIn {
            FirebaseGateway.googleToken(activity ?: throw AccountException(AccountFailure.Unavailable), BuildConfig.GOOGLE_WEB_CLIENT_ID)
        }
    }
    var policy by remember { mutableStateOf<Int?>(null) }
    val messageAnchor = remember { BringIntoViewRequester() }
    val scroll = rememberScrollState()
    LaunchedEffect(mode) { model.clearForm(); scroll.scrollTo(0); if (signUp) model.loadPolicies() }
    LaunchedEffect(state.issue, state.notice) {
        if (state.issue != null || state.notice != null) messageAnchor.bringIntoView()
    }
    val submit = { keyboard?.hide(); model.submit(mode) }
    GlassScene(Modifier.fillMaxSize(), background = {
        if (signIn) {
            Photo(R.drawable.signin_stair, Modifier.fillMaxWidth().height(310.dp))
            Box(Modifier.fillMaxWidth().height(310.dp).background(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent))))
        }
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            val gap = if (signIn) 248.dp else 88.dp
            val minimumHeight = (maxHeight - gap).coerceAtLeast(0.dp)
            Column(Modifier.widthIn(max = 560.dp).fillMaxSize().align(Alignment.TopCenter).verticalScroll(scroll)) {
                Spacer(Modifier.height(gap))
                Column(Modifier.fillMaxWidth().heightIn(min = minimumHeight)
                    .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .background(C.Porcelain).padding(start = 24.dp, end = 24.dp, top = if (signIn) 28.dp else 0.dp, bottom = 14.dp)) {
                    if (signIn) {
                        Eyebrow(stringResource(R.string.good_to_see_you))
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(stringResource(when (mode) {
                        AccountMode.SignIn -> R.string.welcome_back
                        AccountMode.SignUp -> R.string.signup_title
                        AccountMode.Reset -> R.string.reset_title
                    }), fontFamily = Editorial, fontWeight = FontWeight.Medium,
                        fontSize = if (signUp) 34.sp else 36.sp, lineHeight = 40.sp, color = C.Ink,
                        modifier = Modifier.semantics { heading() })
                    if (!signIn) {
                        Text(stringResource(if (signUp) R.string.signup_body else R.string.reset_body),
                            Modifier.padding(top = 8.dp), fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 22.sp, color = C.Muted)
                    }
                    Spacer(Modifier.height(20.dp))
                    if (signUp) {
                        GoogleButton(stringResource(R.string.google_continue), google, !state.busy)
                        DividerLabel(stringResource(R.string.email_divider), Modifier.padding(vertical = 16.dp))
                    }
                    AccountField(stringResource(R.string.email_label), state.email, model::emailChanged,
                        stringResource(R.string.email_hint), isError = state.issue in listOf(AccountIssue.EmailRequired, AccountIssue.EmailInvalid),
                        imeAction = if (mode == AccountMode.Reset) ImeAction.Done else ImeAction.Next, onDone = submit, enabled = !state.busy)
                    if (mode != AccountMode.Reset) {
                        Spacer(Modifier.height(14.dp))
                        AccountField(stringResource(R.string.password_label), state.password, model::passwordChanged,
                            stringResource(R.string.password_hint), password = true,
                            isError = state.issue in listOf(AccountIssue.PasswordRequired, AccountIssue.PasswordTooShort, AccountIssue.PasswordTooLong, AccountIssue.PasswordNeedsNumber),
                            imeAction = if (signIn) ImeAction.Done else ImeAction.Next, onDone = submit, enabled = !state.busy)
                    }
                    if (signUp) {
                        Row(Modifier.padding(top = 8.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PasswordHint(stringResource(R.string.password_length_hint), state.password.length >= 10, Modifier.weight(1f))
                            PasswordHint(stringResource(R.string.password_number_hint), state.password.any {
                                it in '0'..'9'
                            }, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(14.dp))
                        AccountField(stringResource(R.string.confirm_label), state.confirmation, model::confirmationChanged,
                            stringResource(R.string.confirm_hint), password = true, isError = state.issue == AccountIssue.PasswordMismatch,
                            imeAction = ImeAction.Done, onDone = submit, enabled = !state.busy)
                        if (state.config?.policies_required != false) {
                            Row(Modifier.padding(top = 12.dp).heightIn(min = 48.dp)
                                .semantics(mergeDescendants = true) {}
                                .toggleable(state.agreed, enabled = !state.busy, role = Role.Checkbox, onValueChange = model::agreementChanged),
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(state.agreed, onCheckedChange = null,
                                    colors = CheckboxDefaults.colors(checkedColor = C.Moss),
                                    modifier = Modifier.testTag("consent-checkbox"),
                                )
                                Text(stringResource(R.string.terms_consent), Modifier.weight(1f).testTag("consent-label"),
                                    fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 20.sp, color = C.Muted)
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TextAction(stringResource(R.string.terms), {
                                    state.config?.terms_url?.let { runCatching { uriHandler.openUri(it) } } ?: run { policy = R.string.terms }
                                },
                                    Modifier.weight(1f).testTag("terms-link"))
                                TextAction(stringResource(R.string.community_guidelines), {
                                    state.config?.community_url?.let { runCatching { uriHandler.openUri(it) } } ?: run { policy = R.string.community_guidelines }
                                },
                                    Modifier.weight(1f).testTag("guidelines-link"))
                            }
                        }
                    }
                    if (signUp && state.config?.policies_required != false) TextAction(stringResource(R.string.privacy_policy), {
                        state.config?.privacy_url?.let { runCatching { uriHandler.openUri(it) } } ?: run { policy = R.string.privacy_policy }
                    }, Modifier.align(Alignment.CenterHorizontally))
                    if (signIn) {
                        TextAction(stringResource(R.string.forgot_password), onReset, Modifier.align(Alignment.End), C.Ink, enabled = !state.busy)
                    }
                    val message = state.issue?.let { issueText(it) } ?: state.notice?.let { noticeText(it) }
                    if (message != null) {
                        Text(stringResource(message), Modifier.fillMaxWidth().padding(vertical = 12.dp)
                            .bringIntoViewRequester(messageAnchor).semantics { liveRegion = LiveRegionMode.Polite },
                            color = if (state.issue != null) Color(0xFF9A3324) else C.Moss,
                            fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 20.sp)
                    }
                    Spacer(Modifier.height(if (signUp) 24.dp else 8.dp))
                    SolidButton(if (state.busy) stringResource(R.string.please_wait) else stringResource(when (mode) {
                        AccountMode.SignIn -> R.string.sign_in
                        AccountMode.SignUp -> R.string.create_account
                        AccountMode.Reset -> R.string.reset_button
                    }), submit, enabled = !state.busy)
                    if (signUp && state.config == null && !state.busy) {
                        TextAction(stringResource(R.string.retry_policies), model::loadPolicies, Modifier.align(Alignment.CenterHorizontally))
                    }
                    if (signIn) {
                        DividerLabel(stringResource(R.string.or_divider), Modifier.padding(vertical = 14.dp))
                        GoogleButton(stringResource(R.string.google_signin), google, !state.busy)
                    }
                    Spacer(Modifier.weight(1f).heightIn(min = 8.dp))
                    if (mode == AccountMode.Reset) {
                        TextAction(stringResource(R.string.return_signin), onBack, Modifier.align(Alignment.CenterHorizontally))
                    } else {
                        FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center) {
                            Text(stringResource(if (signIn) R.string.new_account else R.string.already_account),
                                fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = C.Muted)
                            TextAction(stringResource(if (signIn) R.string.create_account else R.string.sign_in),
                                if (signIn) onSignUp else onSignIn, enabled = !state.busy)
                        }
                    }
                }
            }
        }
    }, controls = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            GlassBack(onBack, dark = signIn)
            Spacer(Modifier.weight(1f))
            Brand(light = signIn)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.size(48.dp))
        }
    })
    policy?.let { title ->
        AlertDialog(onDismissRequest = { policy = null },
            title = { Text(stringResource(title)) },
            text = { Text(stringResource(R.string.policies_pending)) },
            confirmButton = { TextAction(stringResource(R.string.close), { policy = null }) })
    }
}

@Composable
private fun PasswordHint(text: String, fulfilled: Boolean, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Glyph(GlyphKind.Check, Modifier.size(14.dp), if (fulfilled) C.Moss else C.Muted)
        Text(text, fontFamily = Interface, fontSize = 11.sp, color = if (fulfilled) C.Moss else C.Muted,
            fontWeight = if (fulfilled) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun GoogleButton(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    SolidButton(text, onClick, background = C.Paper, color = C.Ink, outline = true,
        enabled = enabled, leading = { Image(painterResource(R.drawable.ic_google), null, Modifier.size(18.dp)) })
}

@StringRes
private fun issueText(issue: AccountIssue): Int = when (issue) {
    AccountIssue.EmailRequired -> R.string.email_required
    AccountIssue.EmailInvalid -> R.string.email_invalid
    AccountIssue.PasswordRequired -> R.string.password_required
    AccountIssue.PasswordTooShort -> R.string.password_too_short
    AccountIssue.PasswordNeedsNumber -> R.string.password_needs_number
    AccountIssue.PasswordTooLong -> R.string.password_too_long
    AccountIssue.PasswordMismatch -> R.string.password_mismatch
    AccountIssue.TermsRequired -> R.string.terms_required
}

@StringRes
fun noticeText(notice: AccountNotice): Int = when (notice) {
    AccountNotice.AliasTaken -> R.string.alias_taken
    AccountNotice.PoliciesNotConfigured -> R.string.account_policies_unavailable
    AccountNotice.Unavailable -> R.string.account_unavailable
    AccountNotice.ResetSent -> R.string.reset_sent
    AccountNotice.VerificationSent -> R.string.verification_sent
    AccountNotice.StillUnverified -> R.string.still_unverified
    AccountNotice.Credentials -> R.string.credentials_error
    AccountNotice.Network -> R.string.network_error
    AccountNotice.RateLimited -> R.string.rate_limited
    AccountNotice.WeakPassword -> R.string.weak_password
    AccountNotice.SessionExpired -> R.string.session_expired
    AccountNotice.Disabled -> R.string.account_disabled
    AccountNotice.Conflict -> R.string.profile_conflict
    AccountNotice.AliasInvalid -> R.string.alias_invalid
}
