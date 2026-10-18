package com.oddward.app.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountValidationTest {
    @Test fun emailValidationRejectsInvalidAddresses() {
        assertEquals(AccountIssue.EmailRequired, validateEmail("  "))
        listOf("mira", "mira@", "@example.com", "mira@exam ple.com", "mira@@example.com").forEach {
            assertEquals(AccountIssue.EmailInvalid, validateEmail(it))
        }
        assertNull(validateEmail(" mira+walks@example.com "))
    }

    @Test fun signInDoesNotApplyNewAccountPasswordRules() {
        assertNull(validateSignIn("mira@example.com", "older-password"))
        assertNull(validateSignIn("mira@example.com", "123456"))
        assertEquals(AccountIssue.PasswordRequired, validateSignIn("mira@example.com", ""))
        assertEquals(AccountIssue.PasswordTooLong, validateSignIn("mira@example.com", "x".repeat(4097)))
    }

    @Test fun signUpRequiresMatchingPasswordAndExplicitConsent() {
        val email = "mira@example.com"
        assertEquals(AccountIssue.PasswordTooShort, validateSignUp(email, "short1", "short1", true))
        assertEquals(AccountIssue.PasswordNeedsNumber, validateSignUp(email, "onlyletters", "onlyletters", true))
        assertEquals(AccountIssue.PasswordNeedsNumber, validateSignUp(email, "letters    ", "letters    ", true))
        assertEquals(AccountIssue.PasswordMismatch, validateSignUp(email, "walkingday1", "different1", true))
        assertEquals(AccountIssue.TermsRequired, validateSignUp(email, "walkingday1", "walkingday1", false))
        assertEquals(AccountIssue.PasswordNeedsNumber, validateSignUp(email, "walkingday!", "walkingday!", true))
        assertNull(validateSignUp(email, "walkingday1!", "walkingday1!", true))
        assertNull(validateSignUp(email, " walkingday1 ", " walkingday1 ", true))
        assertEquals(AccountIssue.PasswordTooLong, validateSignUp(email, "x1".repeat(2049), "x1".repeat(2049), true))
    }
}
