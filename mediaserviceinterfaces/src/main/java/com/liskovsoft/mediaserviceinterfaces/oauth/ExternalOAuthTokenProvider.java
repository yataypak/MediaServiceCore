package com.liskovsoft.mediaserviceinterfaces.oauth;

import java.util.List;

import io.reactivex.Single;

/**
 * Implemented by the host app (HayTube), not by the shared media library.
 *
 * The host owns Google account selection and obtains short-lived YouTube OAuth
 * access tokens through a supported provider such as GmsCore/AccountManager.
 * The shared library must request a fresh token when needed and must not persist
 * access tokens as refresh tokens.
 */
public interface ExternalOAuthTokenProvider {
    /** Launches the host's native Google account chooser and returns the chosen non-secret identity. */
    Single<ExternalOAuthAccount> selectAccount();

    /** Returns the non-secret Google accounts available to the user. */
    Single<List<ExternalOAuthAccount>> getAccounts();

    /**
     * Obtains a fresh token for the selected host account and requested scopes.
     * Implementations must perform any required consent UI in the host layer.
     */
    Single<ExternalOAuthToken> requestToken(String accountId, List<String> scopes);
}
