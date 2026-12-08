package com.liskovsoft.youtubeapi.service;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.liskovsoft.mediaserviceinterfaces.SignInService;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.mediaserviceinterfaces.oauth.ExternalOAuthToken;
import com.liskovsoft.mediaserviceinterfaces.oauth.ExternalOAuthAccount;
import com.liskovsoft.mediaserviceinterfaces.oauth.ExternalOAuthTokenProvider;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.youtubeapi.auth.V2.AuthService;
import com.liskovsoft.googlecommon.common.models.auth.AccessToken;
import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper;
import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount;
import com.liskovsoft.youtubeapi.service.internal.YouTubeAccountManager;
import io.reactivex.Observable;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class YouTubeSignInService implements SignInService {
    private static final String TAG = YouTubeSignInService.class.getSimpleName();
    private static final long TOKEN_REFRESH_PERIOD_MS = 60 * 60 * 1_000;
    private static final List<String> YOUTUBE_SCOPES = Arrays.asList("https://www.googleapis.com/auth/youtube");
    private static YouTubeSignInService sInstance;
    private final YouTubeAccountManager mAccountManager;
    private volatile ExternalOAuthTokenProvider mExternalTokenProvider;
    private String mCachedAuthorizationHeader;
    private long mCacheUpdateTime;
    private long mExternalTokenExpiresAtMillis;

    private YouTubeSignInService() {
        mAccountManager = YouTubeAccountManager.instance(this);
        GlobalPreferences.setOnInit(() -> {
            mAccountManager.init();
            Account selected = mAccountManager.getSelectedAccount();
            if (selected instanceof YouTubeAccount
                    && ((YouTubeAccount) selected).usesExternalOAuth()) {
                // AccountManager token retrieval can block while GmsCore refreshes credentials.
                // Never perform that synchronous wait on the application startup/UI thread.
                io.reactivex.schedulers.Schedulers.io().scheduleDirect(() -> {
                    try {
                        updateAuthHeadersIfNeeded();
                    } catch (Exception e) {
                        Log.e(TAG, "External account authorization initialization failed: " + e.getMessage());
                    }
                });
                return;
            }
            try {
                updateAuthHeadersIfNeeded();
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }

    public static YouTubeSignInService instance() {
        if (sInstance == null) sInstance = new YouTubeSignInService();
        return sInstance;
    }

    /**
     * The host app supplies a provider backed by its Google/GmsCore account flow.
     * Passing null disables external OAuth without affecting legacy device-code login.
     */
    public synchronized void setExternalOAuthTokenProvider(@Nullable ExternalOAuthTokenProvider provider) {
        mExternalTokenProvider = provider;
        invalidateCache();
    }

    @Nullable
    public ExternalOAuthTokenProvider getExternalOAuthTokenProvider() {
        return mExternalTokenProvider;
    }

    public List<String> getExternalOAuthScopes() {
        return YOUTUBE_SCOPES;
    }

    @Override public Observable<String> signInObserve() { return mAccountManager.signInObserve(); }

    /** Starts enrollment after the host has selected and authorized a Google account. */
    public Observable<String> signInWithExternalAccount(ExternalOAuthAccount account) {
        return mAccountManager.signInWithExternalAccount(account);
    }
    public void checkAuth() { updateAuthHeadersIfNeeded(); }

    /** Clears only the host's non-secret mapping; Google credentials remain managed by GmsCore. */
    public void forgetExternalAccount(String accountId) {
        ExternalOAuthTokenProvider provider = mExternalTokenProvider;
        if (provider != null && accountId != null) {
            provider.forgetAccount(accountId);
        }
    }

    private synchronized void updateAuthHeadersIfNeeded() {
        if (mCachedAuthorizationHeader != null
                && Helpers.equals(mCachedAuthorizationHeader, RetrofitOkHttpHelper.getAuthHeaders().get("Authorization"))
                && System.currentTimeMillis() - mCacheUpdateTime < TOKEN_REFRESH_PERIOD_MS
                && (mExternalTokenExpiresAtMillis == 0 || System.currentTimeMillis() < mExternalTokenExpiresAtMillis - 60_000L)) return;
        updateAuthHeaders();
        mCacheUpdateTime = System.currentTimeMillis();
    }

    private void updateAuthHeaders() {
        Account account = mAccountManager.getSelectedAccount();
        YouTubeAccount youtubeAccount = account instanceof YouTubeAccount ? (YouTubeAccount) account : null;
        if (youtubeAccount != null && youtubeAccount.usesExternalOAuth()) {
            mCachedAuthorizationHeader = createExternalAuthorizationHeader(youtubeAccount.getExternalAccountId());
        } else {
            String refreshToken = youtubeAccount != null ? youtubeAccount.getRefreshToken() : null;
            mCachedAuthorizationHeader = createAuthorizationHeader(refreshToken);
        }
        syncWithRetrofit();
        mAccountManager.syncStorage();
    }

    @Nullable
    private String createExternalAuthorizationHeader(String accountId) {
        ExternalOAuthTokenProvider provider = mExternalTokenProvider;
        if (provider == null) {
            Log.e(TAG, "External OAuth account selected but host token provider is not registered.");
            return null;
        }
        try {
            // Provider must return a cached token or perform its consent flow on the host UI thread
            // before this synchronous refresh is reached.
            ExternalOAuthToken token = provider.requestToken(accountId, YOUTUBE_SCOPES).blockingGet();
            if (token == null || token.isExpired(System.currentTimeMillis())) {
                Log.e(TAG, "External OAuth provider returned an expired token.");
                return null;
            }
            mExternalTokenExpiresAtMillis = token.getExpiresAtMillis();
            return token.getTokenType() + " " + token.getAccessToken();
        } catch (Exception e) {
            Log.e(TAG, "External OAuth token request failed: " + e.getMessage());
            return null;
        }
    }

    /** Temporarily authorizes the account-list request during external account enrollment. */
    public boolean authorizeExternalAccount(String accountId) {
        String header = createExternalAuthorizationHeader(accountId);
        if (header == null) return false;
        Map<String, String> headers = RetrofitOkHttpHelper.getAuthHeaders();
        headers.clear();
        headers.put("Authorization", header);
        return true;
    }

    @Override
    public boolean isSigned() {
        Account account = mAccountManager.getSelectedAccount();
        if (account == null) return false;
        if (account instanceof YouTubeAccount && ((YouTubeAccount) account).usesExternalOAuth()) {
            // A registered provider alone does not mean the selected account is authorized.
            // During startup token restoration may still be running, or refresh may have failed.
            // Report signed-in only while a token is actually installed for this account.
            return mExternalTokenProvider != null
                    && mCachedAuthorizationHeader != null
                    && Helpers.equals(mCachedAuthorizationHeader,
                            RetrofitOkHttpHelper.getAuthHeaders().get("Authorization"));
        }
        return true;
    }
    @Override public List<Account> getAccounts() { return mAccountManager.getAccounts(); }
    @Nullable @Override public Account getSelectedAccount() { return mAccountManager.getSelectedAccount(); }
    /**
     * Invalidates the in-memory token and immediately removes headers belonging to the
     * previously selected account. Waiting for the next API call to refresh the cache
     * could otherwise send the old account's Authorization or page ID after account switch.
     */
    public synchronized void invalidateCache() {
        mCachedAuthorizationHeader = null;
        mCacheUpdateTime = 0;
        mExternalTokenExpiresAtMillis = 0;

        if (!Helpers.isJUnitTest()) {
            Map<String, String> headers = RetrofitOkHttpHelper.getAuthHeaders();
            headers.remove("Authorization");
            headers.remove("X-Goog-Pageid");
        }
    }

    @Override public synchronized void selectAccount(Account account) { mAccountManager.selectAccount(account); }
    @Override public synchronized void removeAccount(Account account) { mAccountManager.removeAccount(account); }

    @Override
    public String printDebugInfo() {
        String name = "none";
        String header = mCachedAuthorizationHeader != null ? "ok" : "none";
        String token = "none";
        Account account = getSelectedAccount();
        if (account instanceof YouTubeAccount) {
            YouTubeAccount ytAccount = (YouTubeAccount) account;
            if (account.getName() != null) name = "ok";
            if (ytAccount.usesExternalOAuth()) token = "external";
            else if (ytAccount.getRefreshToken() != null) token = "ok";
        }
        return String.format("name=%s;header=%s;token=%s", name, header, token);
    }

    private String createAuthorizationHeader(String refreshToken) {
        Log.d(TAG, "Updating authorization header...");
        AccessToken token = obtainAccessToken(refreshToken);
        if (token != null) return String.format("%s %s", token.getTokenType(), token.getAccessToken());
        Log.e(TAG, "Access token is null!");
        return null;
    }

    private AccessToken obtainAccessToken(String refreshToken) {
        if (GlobalPreferences.sInstance == null) {
            Log.e(TAG, "GlobalPreferences is null!");
            return null;
        }
        return refreshToken != null ? getAuthService().updateAccessToken(refreshToken) : null;
    }

    private void syncWithRetrofit() {
        if (Helpers.isJUnitTest()) return;
        Map<String, String> headers = RetrofitOkHttpHelper.getAuthHeaders();
        headers.clear();
        Account selectedAccount = getSelectedAccount();
        if (mCachedAuthorizationHeader != null && selectedAccount != null) {
            headers.put("Authorization", mCachedAuthorizationHeader);
            if (selectedAccount instanceof YouTubeAccount) {
                String pageIdToken = ((YouTubeAccount) selectedAccount).getPageIdToken();
                if (pageIdToken != null) headers.put("X-Goog-Pageid", pageIdToken);
            }
        }
    }

    @Override public void addOnAccountChange(OnAccountChange listener) { mAccountManager.addOnAccountChange(listener); }

    @NonNull
    private static AuthService getAuthService() { return AuthService.instance(); }
}
