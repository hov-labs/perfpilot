package com.sic.proto.domain.auth;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ResendCooldownTest {

    @Test
    public void countsDownFromSixtySeconds() {
        assertEquals(60, ResendCooldown.secondsLeft(5_000, 5_000));
        assertEquals(60, ResendCooldown.secondsLeft(5_001, 5_000));
        assertEquals(59, ResendCooldown.secondsLeft(6_000, 5_000));
        assertEquals(1, ResendCooldown.secondsLeft(64_999, 5_000));
        assertEquals(0, ResendCooldown.secondsLeft(65_000, 5_000));
        assertEquals(0, ResendCooldown.secondsLeft(900_000, 5_000));
    }

    @Test
    public void nothingSentMeansNoWaiting() {
        assertEquals(0, ResendCooldown.secondsLeft(5_000, -1));
    }
}
