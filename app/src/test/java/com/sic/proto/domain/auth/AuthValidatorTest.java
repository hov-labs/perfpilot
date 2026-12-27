package com.sic.proto.domain.auth;

import static com.sic.proto.domain.auth.AuthValidator.Problem;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AuthValidatorTest {

    @Test
    public void acceptsUsualAddresses() {
        for (String email : new String[]{"maker@example.com", "first.last@example.co.uk",
                "user+perfpilot@mail.example.org", "A_b-1@sub-domain.example.am", "x@y.io"}) {
            assertEquals(email, Problem.NONE, AuthValidator.checkEmail(email));
        }
    }

    @Test
    public void rejectsBrokenAddresses() {
        for (String email : new String[]{"maker", "maker@", "@example.com", "maker@example",
                "maker@example.", "maker@.com", "maker@example..com", "ma ker@example.com",
                "a@b@example.com", ".maker@example.com", "maker.@example.com",
                "ma..ker@example.com", "maker@-example.com", "maker@example.c",
                "мейкер@example.com", "maker@example.com\nx"}) {
            assertEquals(email, Problem.EMAIL_INVALID, AuthValidator.checkEmail(email));
        }
        StringBuilder tooLong = new StringBuilder();
        for (int i = 0; i < 250; i++) {
            tooLong.append('a');
        }
        assertEquals(Problem.EMAIL_INVALID,
                AuthValidator.checkEmail(tooLong + "@example.com"));
    }

    @Test
    public void emptyAddressHasItsOwnMessage() {
        assertEquals(Problem.EMAIL_EMPTY, AuthValidator.checkEmail(null));
        assertEquals(Problem.EMAIL_EMPTY, AuthValidator.checkEmail("   "));
    }

    @Test
    public void spacesAroundTheAddressAreDropped() {
        assertEquals("maker@example.com",
                AuthValidator.normalizeEmail("  maker@example.com \n"));
        assertEquals("", AuthValidator.normalizeEmail(null));
        assertEquals(Problem.NONE, AuthValidator.checkEmail(" maker@example.com "));
    }

    @Test
    public void newPasswordNeedsSixCharacters() {
        assertEquals(Problem.PASSWORD_EMPTY, AuthValidator.checkNewPassword(null));
        assertEquals(Problem.PASSWORD_EMPTY, AuthValidator.checkNewPassword(""));
        assertEquals(Problem.PASSWORD_TOO_SHORT, AuthValidator.checkNewPassword("12345"));
        assertEquals(Problem.NONE, AuthValidator.checkNewPassword("123456"));
        assertEquals("spaces count", Problem.NONE, AuthValidator.checkNewPassword(" 1234 "));
    }

    @Test
    public void signInOnlyNeedsSomePassword() {
        assertEquals(Problem.PASSWORD_EMPTY, AuthValidator.checkPassword(""));
        assertEquals(Problem.NONE, AuthValidator.checkPassword("123"));
    }

    @Test
    public void confirmationMustBeTheSame() {
        assertEquals(Problem.CONFIRMATION_EMPTY, AuthValidator.checkConfirmation("secret1", ""));
        assertEquals(Problem.CONFIRMATION_EMPTY, AuthValidator.checkConfirmation("secret1", null));
        assertEquals(Problem.CONFIRMATION_MISMATCH,
                AuthValidator.checkConfirmation("secret1", "Secret1"));
        assertEquals(Problem.CONFIRMATION_MISMATCH,
                AuthValidator.checkConfirmation("secret1", "secret1 "));
        assertEquals(Problem.NONE, AuthValidator.checkConfirmation("secret1", "secret1"));
    }
}
