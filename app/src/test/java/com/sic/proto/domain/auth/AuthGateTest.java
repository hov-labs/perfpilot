package com.sic.proto.domain.auth;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class AuthGateTest {

    @Test
    public void nobodySignedInGoesToLogin() {
        assertEquals(AuthGate.Screen.LOGIN, AuthGate.screenFor(false, false));
        assertEquals(AuthGate.Screen.LOGIN, AuthGate.screenFor(false, true));
    }

    @Test
    public void unconfirmedEmailGoesToVerification() {
        assertEquals(AuthGate.Screen.VERIFY_EMAIL, AuthGate.screenFor(true, false));
    }

    @Test
    public void confirmedAccountOpensProjects() {
        assertEquals(AuthGate.Screen.MAIN, AuthGate.screenFor(true, true));
    }
}
