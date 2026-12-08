package com.liskovsoft.mediaserviceinterfaces.oauth;

/**
 * Short-lived OAuth credential. This value is deliberately not serializable and
 * must never be written to account preferences or logs.
 */
public final class ExternalOAuthToken {
    private final String accessToken;
    private final String tokenType;
    private final long expiresAtMillis;

    public ExternalOAuthToken(String accessToken, String tokenType, long expiresAtMillis) {
        if (accessToken == null || accessToken.trim().isEmpty()) {
            throw new IllegalArgumentException("accessToken must not be empty");
        }
        this.accessToken = accessToken;
        this.tokenType = tokenType == null || tokenType.trim().isEmpty() ? "Bearer" : tokenType;
        this.expiresAtMillis = expiresAtMillis;
    }

    public String getAccessToken() { return accessToken; }
    public String getTokenType() { return tokenType; }
    public long getExpiresAtMillis() { return expiresAtMillis; }

    public boolean isExpired(long nowMillis) {
        // Refresh 60 seconds early to avoid using a token at the expiry boundary.
        return expiresAtMillis > 0 && nowMillis >= expiresAtMillis - 60_000L;
    }
}
