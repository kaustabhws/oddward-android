package com.oddward.app.account

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oddward.app.R
import com.oddward.app.ui.*
import com.oddward.core.designsystem.Editorial
import com.oddward.core.designsystem.Interface
import com.oddward.core.designsystem.R as DesignR
import com.oddward.core.designsystem.OddwardColors as C
import com.oddward.core.designsystem.glass.GlassScene

@Composable
fun AccountJourneyScreen(model: AccountViewModel, onBack: () -> Unit, onSignOut: () -> Unit, onBrowse: () -> Unit) {
    val state = model.state
    if (state.stage == AccountStage.Checking) {
        val loading = stringResource(R.string.loading_oddward)
        Box(Modifier.fillMaxSize().background(C.Porcelain).testTag("account-startup")
            .semantics { contentDescription = loading; liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
            Image(painterResource(DesignR.drawable.oddward_mark), null, Modifier.size(192.dp))
            CircularProgressIndicator(Modifier.offset(y = 112.dp).size(20.dp), color = C.Moss, strokeWidth = 2.dp)
        }
        return
    }
    val uri = LocalUriHandler.current
    val title = when (state.stage) {
        AccountStage.VerifyEmail -> R.string.verify_title
        AccountStage.Consent -> R.string.consent_title
        AccountStage.Profile -> R.string.profile_title
        AccountStage.Ready -> R.string.account_ready
        AccountStage.Connection -> if (state.notice == AccountNotice.PoliciesNotConfigured) R.string.account_setup_unavailable_title else R.string.connection_title
        else -> R.string.checking_account
    }
    GlassScene(Modifier.fillMaxSize(), background = {
        Column(Modifier.fillMaxSize().background(C.Porcelain).safeDrawingPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(112.dp))
            Eyebrow(stringResource(R.string.your_account))
            Text(stringResource(title), Modifier.padding(top = 8.dp).semantics { heading() },
                fontFamily = Editorial, fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Medium, color = C.Ink)
            Spacer(Modifier.height(16.dp))
            val body = when (state.stage) {
                AccountStage.VerifyEmail -> stringResource(R.string.verify_body, state.identity?.email.orEmpty())
                AccountStage.Consent -> stringResource(R.string.consent_body)
                AccountStage.Profile -> stringResource(R.string.profile_body)
                AccountStage.Ready -> stringResource(R.string.ready_body, state.account?.display_name.orEmpty())
                AccountStage.Connection -> stringResource(if (state.notice == AccountNotice.PoliciesNotConfigured)
                    R.string.account_setup_unavailable_body else R.string.connection_body)
                else -> stringResource(R.string.checking_body)
            }
            Text(body, fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 23.sp, color = C.Muted)
            Spacer(Modifier.height(28.dp))
            when (state.stage) {
                AccountStage.VerifyEmail -> {
                    SolidButton(stringResource(R.string.verified_button), model::checkVerification, enabled = !state.busy)
                    Spacer(Modifier.height(12.dp))
                    SolidButton(if (state.resendSeconds > 0) pluralStringResource(R.plurals.resend_countdown, state.resendSeconds, state.resendSeconds)
                        else stringResource(R.string.resend_verification), model::resendVerification,
                        background = C.Paper, color = C.Ink, outline = true, enabled = !state.busy && state.resendSeconds == 0)
                }
                AccountStage.Consent -> {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(state.agreed, enabled = !state.busy,
                        role = Role.Checkbox, onValueChange = model::agreementChanged), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(state.agreed, null, colors = CheckboxDefaults.colors(checkedColor = C.Moss))
                        Text(stringResource(R.string.terms_consent), fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = C.Ink)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextAction(stringResource(R.string.terms), { state.config?.terms_url?.let { runCatching { uri.openUri(it) } } }, Modifier.weight(1f))
                        TextAction(stringResource(R.string.community_guidelines), { state.config?.community_url?.let { runCatching { uri.openUri(it) } } }, Modifier.weight(1f))
                    }
                    if (state.config == null) TextAction(stringResource(R.string.retry_policies), model::loadPolicies)
                    TextAction(stringResource(R.string.privacy_policy), { state.config?.privacy_url?.let { runCatching { uri.openUri(it) } } }, Modifier.align(Alignment.CenterHorizontally))
                    Spacer(Modifier.height(12.dp))
                    SolidButton(stringResource(R.string.accept_continue), model::acceptPolicies, enabled = !state.busy && state.config != null)
                    if (state.issue == AccountIssue.TermsRequired) Text(stringResource(R.string.terms_required), color = C.Moss, fontFamily = Interface)
                }
                AccountStage.Profile -> {
                    AccountField(stringResource(R.string.alias_label), state.alias, model::aliasChanged, stringResource(R.string.alias_hint),
                        keyboardType = KeyboardType.Text, enabled = !state.busy, imeAction = ImeAction.Done, onDone = model::saveProfile,
                        isError = state.notice in listOf(AccountNotice.AliasInvalid, AccountNotice.AliasTaken), trailing = {
                            val label = stringResource(R.string.randomize_name)
                            Box(Modifier.size(48.dp).clip(CircleShape).semantics { contentDescription = label }
                                .clickable(enabled = !state.busy, role = Role.Button, onClick = model::randomizeName),
                                contentAlignment = Alignment.Center) {
                                Glyph(GlyphKind.Shuffle, Modifier.size(21.dp), C.Moss)
                            }
                        })
                    Box(Modifier.fillMaxWidth().height(with(LocalDensity.current) { 48.sp.toDp() }), contentAlignment = Alignment.CenterStart) {
                        val availabilityText = if (state.busy && !state.savingProfile) R.string.generating_name else when (state.nameAvailability) {
                            NameAvailability.Available -> R.string.name_available
                            NameAvailability.Taken -> R.string.name_unavailable
                            NameAvailability.Checking -> R.string.name_checking
                            NameAvailability.Unavailable -> R.string.name_check_failed
                            NameAvailability.Unknown -> R.string.name_check_hint
                        }
                        Text(stringResource(availabilityText), Modifier.testTag("name-availability").semantics { liveRegion = LiveRegionMode.Polite },
                            fontFamily = Interface, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 18.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = when (state.nameAvailability) {
                                NameAvailability.Available -> C.Moss
                                NameAvailability.Taken -> C.Clay
                                else -> C.Muted
                            })
                    }
                    SolidButton(stringResource(if (state.savingProfile) R.string.saving_profile else R.string.save_profile), model::saveProfile,
                        Modifier.testTag("save-public-name").semantics { liveRegion = LiveRegionMode.Polite },
                        background = if (!state.busy && state.nameAvailability == NameAvailability.Available) C.Ink else C.Line,
                        color = if (!state.busy && state.nameAvailability == NameAvailability.Available) C.Porcelain else C.Muted,
                        enabled = !state.busy && state.nameAvailability == NameAvailability.Available)
                }
                AccountStage.Ready -> {
                    SolidButton(stringResource(R.string.browse_places), onBrowse, enabled = !state.busy)
                    TextAction(stringResource(R.string.edit_profile), model::editProfile, Modifier.align(Alignment.CenterHorizontally))
                }
                AccountStage.Connection -> SolidButton(stringResource(R.string.retry), model::refresh, enabled = !state.busy)
                else -> Unit
            }
            if (state.busy && state.stage != AccountStage.Profile) CircularProgressIndicator(
                Modifier.testTag("account-progress").padding(20.dp).size(24.dp).align(Alignment.CenterHorizontally), color = C.Moss)
            state.notice?.takeUnless { state.stage == AccountStage.Profile && it == AccountNotice.AliasTaken }?.let {
                Text(stringResource(noticeText(it)), Modifier.padding(vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    fontFamily = Interface, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 21.sp, color = C.Moss)
            }
            if (state.stage !in listOf(AccountStage.Checking, AccountStage.Profile)) TextAction(stringResource(R.string.sign_out), onSignOut,
                Modifier.align(Alignment.CenterHorizontally).padding(vertical = 12.dp))
            Spacer(Modifier.height(24.dp))
        }
    }, controls = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.stage == AccountStage.Ready || (state.stage == AccountStage.Profile && state.account?.display_name != null))
                GlassBack(onBack)
            else Spacer(Modifier.size(48.dp))
            Spacer(Modifier.weight(1f)); Brand(); Spacer(Modifier.weight(1f)); Spacer(Modifier.size(48.dp))
        }
    })
}
