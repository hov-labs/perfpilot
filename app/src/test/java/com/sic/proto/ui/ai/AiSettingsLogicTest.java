package com.sic.proto.ui.ai;

import static org.junit.Assert.assertEquals;

import com.sic.proto.domain.ai.GeminiLayoutAdvisor;

import org.junit.Test;

/** Which Gemini key is used, and how fallback reasons are grouped for the AI card. */
public class AiSettingsLogicTest {

    @Test
    public void userKeyOverridesTheBuildKey() {
        assertEquals(ApiKeySource.USER_PREFS, ApiKeySource.of(" AIzaUser ", "AIzaBuild"));
        assertEquals("AIzaUser", ApiKeySource.effectiveKey(" AIzaUser\n", "AIzaBuild"));
        assertEquals(ApiKeySource.BUILD_CONFIG, ApiKeySource.of("   ", "AIzaBuild"));
        assertEquals("AIzaBuild", ApiKeySource.effectiveKey(null, " AIzaBuild "));
        assertEquals(ApiKeySource.NONE, ApiKeySource.of(null, ""));
        assertEquals(ApiKeySource.NONE, ApiKeySource.of("", " \t"));
        assertEquals("", ApiKeySource.effectiveKey("", null));
        assertEquals("AIzaSyAB12", ApiKeySource.clean(" AIza SyAB\n12 "));
    }

    @Test
    public void userModelFallsBackToDefaultWhenEmptyOrInvalid() {
        assertEquals("gemini-flash-latest", GeminiLayoutAdvisor.resolveModel(null));
        assertEquals("gemini-flash-latest", GeminiLayoutAdvisor.resolveModel(""));
        assertEquals("gemini-flash-latest", GeminiLayoutAdvisor.resolveModel("   "));
        assertEquals("gemini-flash-latest", GeminiLayoutAdvisor.resolveModel("../bad?x=1"));
        assertEquals("gemini-2.5-pro", GeminiLayoutAdvisor.resolveModel(" gemini-2.5-pro "));
    }

    @Test
    public void fallbackReasonsAreGrouped() {
        assertEquals(FallbackKind.NONE, FallbackKind.of(null));
        assertEquals(FallbackKind.NONE, FallbackKind.of(""));
        assertEquals(FallbackKind.NO_KEY, FallbackKind.of(GeminiLayoutAdvisor.REASON_NO_API_KEY));
        assertEquals(FallbackKind.CANCELLED,
                FallbackKind.of(GeminiLayoutAdvisor.REASON_CANCELLED));
        assertEquals(FallbackKind.TIMEOUT, FallbackKind.of(GeminiLayoutAdvisor.REASON_TIMEOUT));
        assertEquals(FallbackKind.NO_NETWORK,
                FallbackKind.of(GeminiLayoutAdvisor.REASON_NETWORK_ERROR));
        assertEquals(FallbackKind.BAD_ANSWER,
                FallbackKind.of(GeminiLayoutAdvisor.REASON_PARSE_ERROR));
        assertEquals(FallbackKind.NO_RULES,
                FallbackKind.of(GeminiLayoutAdvisor.REASON_NO_VALID_RULES));
        assertEquals(FallbackKind.KEY_REJECTED, FallbackKind.of("HTTP_403"));
        assertEquals(FallbackKind.KEY_REJECTED, FallbackKind.of("HTTP_401"));
        assertEquals(FallbackKind.REQUEST_REJECTED, FallbackKind.of("HTTP_400"));
        assertEquals(FallbackKind.RATE_LIMITED, FallbackKind.of("HTTP_429"));
        assertEquals(FallbackKind.SERVER_ERROR, FallbackKind.of("HTTP_503"));
        assertEquals(503, FallbackKind.httpCode("HTTP_503"));
        assertEquals(-1, FallbackKind.httpCode("HTTP_abc"));
        assertEquals(-1, FallbackKind.httpCode("TIMEOUT"));
        assertEquals(FallbackKind.UNKNOWN, FallbackKind.of("HTTP_"));
        assertEquals(FallbackKind.UNKNOWN, FallbackKind.of("SOMETHING_NEW"));
    }
}
