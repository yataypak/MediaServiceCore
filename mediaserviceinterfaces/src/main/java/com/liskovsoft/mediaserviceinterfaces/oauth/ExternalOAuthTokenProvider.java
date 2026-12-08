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
    /**
     * Launches account selection and completes any required user consent for the requested scopes
     * while a foreground Activity is available. Once this Single succeeds, requestToken() must
     * be able to return a valid token without showing UI; the media layer requests tokens on IO.
     */
    Single<ExternalOAuthAccount> selectAccount(List<String> scopes);

    /** Returns the non-secret Google accounts available to the user. */
    Single<List<ExternalOAuthAccount>> getAccounts();

    /**
     * Obtains a fresh token for the selected host account and requested scopes.
     * Implementations must be non-interactive: any required consent UI must have completed
     * during selectAccount(scopes), because media requests may call this method on an IO thread.
     */
    Single<ExternalOAuthToken> requestToken(String accountId, List<String> scopes);

    /** Removes the host-side non-secret account handle when the user removes their last channel. */
    void forgetAccount(String accountId);
}
