package com.liskovsoft.mediaserviceinterfaces.oauth;

import org.junit.Test;

import static org.junit.Assert.*;

public class ExternalOAuthTokenTest {
    @Test
    public void defaultsTokenTypeToBearer() {
        ExternalOAuthToken token = new ExternalOAuthToken("secret", null, 10_000L);
        assertEquals("Bearer", token.getTokenType());
    }

    @Test
    public void refreshesBeforeExpiryBoundary() {
        ExternalOAuthToken token = new ExternalOAuthToken("secret", "Bearer", 120_000L);
        assertTrue(token.isExpired(60_000L));
        assertFalse(token.isExpired(59_999L));
    }

    @Test
    public void zeroExpiryMeansProviderDidNotSupplyExpiry() {
        ExternalOAuthToken token = new ExternalOAuthToken("secret", "Bearer", 0L);
        assertFalse(token.isExpired(Long.MAX_VALUE));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsEmptyAccessToken() {
        new ExternalOAuthToken(" ", "Bearer", 0L);
    }
}
