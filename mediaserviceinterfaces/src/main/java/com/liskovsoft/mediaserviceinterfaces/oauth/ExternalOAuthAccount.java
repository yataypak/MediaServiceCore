package com.liskovsoft.mediaserviceinterfaces.oauth;

/**
 * Non-secret identity returned by a host application's Google account picker.
 * The stable accountId is an opaque host identifier; never use an email as a key.
 */
public final class ExternalOAuthAccount {
    private final String accountId;
    private final String email;
    private final String displayName;
    private final String avatarUrl;

    public ExternalOAuthAccount(String accountId, String email, String displayName, String avatarUrl) {
        if (accountId == null || accountId.trim().isEmpty()) {
            throw new IllegalArgumentException("accountId must not be empty");
        }
        this.accountId = accountId;
        this.email = email;
        this.displayName = displayName;
        this.avatarUrl = avatarUrl;
    }

    public String getAccountId() { return accountId; }
    public String getEmail() { return email; }
    public String getDisplayName() { return displayName; }
    public String getAvatarUrl() { return avatarUrl; }
}
