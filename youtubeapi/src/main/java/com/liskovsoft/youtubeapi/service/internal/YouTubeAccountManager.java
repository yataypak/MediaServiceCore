package com.liskovsoft.youtubeapi.service.internal;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.models.auth.AccessToken;
import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper;
import com.liskovsoft.mediaserviceinterfaces.SignInService.OnAccountChange;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.mediaserviceinterfaces.oauth.ExternalOAuthAccount;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.misc.WeakHashSet;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.youtubeapi.app.AppService;
import com.liskovsoft.youtubeapi.auth.V2.AuthService;
import com.liskovsoft.googlecommon.common.models.auth.UserCode;
import com.liskovsoft.googlecommon.common.models.auth.info.AccountInt;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount;

import io.reactivex.Observable;

import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

public class YouTubeAccountManager {
    private static final String TAG = YouTubeAccountManager.class.getSimpleName();
    private static YouTubeAccountManager sInstance;
    private boolean mStorageSynced;
    private final YouTubeSignInService mSignInService;
    private final WeakHashSet<OnAccountChange> mListeners = new WeakHashSet<>();
    /**
     * Fix ConcurrentModificationException when using {@link #getSelectedAccount()}
     */
    private final List<Account> mAccounts = new CopyOnWriteArrayList<Account>() {
        @Override
        public boolean add(Account account) {
            if (account == null) {
                return false;
            }

            mergeAndRemove(account);

            return super.add(account);
        }

        private void mergeAndRemove(Account account) {
            int index = indexOf(account);

            if (index != -1) {
                Account matched = get(index);

                // Don't remove these lines or you won't be able to enter to the account.
                while (contains(account)) {
                    remove(account);
                }

                // Do merge after the remove not before!!!
                ((YouTubeAccount) account).merge(matched);
            }
        }
    };

    private YouTubeAccountManager(YouTubeSignInService signInService) {
        mSignInService = signInService;
    }

    public static YouTubeAccountManager instance(YouTubeSignInService signInService) {
        if (sInstance == null) {
            sInstance = new YouTubeAccountManager(signInService);
        }

        return sInstance;
    }

    public Observable<String> signInObserve() {
        return RxHelper.createLong(emitter -> {
            UserCode userCodeResult = getAuthService().getUserCode();

            if (userCodeResult == null) {
                RxHelper.onError(emitter, "User code result is empty");
                return;
            }

            emitter.onNext(userCodeResult.getUserCode());

            try {
                AccessToken token = getAuthService().getAccessTokenWait(userCodeResult.getDeviceCode());

                persistRefreshToken(token.getRefreshToken());

                emitter.onComplete();
            } catch (InterruptedException e) {
                // NOP
            }
        });
    }

    /**
     * Imports YouTube channels visible to an externally authorized Google account.
     * The short-lived access token is used for the request only; only the stable account ID
     * and YouTube channel metadata are persisted.
     */
    public Observable<String> signInWithExternalAccount(ExternalOAuthAccount externalAccount) {
        return Observable.create(emitter -> {
            Map<String, String> authHeaders = RetrofitOkHttpHelper.getAuthHeaders();
            Map<String, String> previousHeaders = new HashMap<>(authHeaders);
            boolean accountActivated = false;
            try {
                if (externalAccount == null) {
                    emitter.onError(new IllegalArgumentException("Google hesabı seçilmedi."));
                    return;
                }
                if (!mSignInService.authorizeExternalAccount(externalAccount.getAccountId())) {
                    restoreAuthHeaders(authHeaders, previousHeaders);
                    emitter.onError(new IllegalStateException("Google hesabı için YouTube yetkilendirmesi alınamadı."));
                    return;
                }

                List<AccountInt> accountsInt = getAuthService().getAccounts();
                if (accountsInt == null || accountsInt.isEmpty()) {
                    restoreAuthHeaders(authHeaders, previousHeaders);
                    emitter.onError(new IllegalStateException("Bu Google hesabında kullanılabilir YouTube kanalı bulunamadı."));
                    return;
                }

                boolean hasServerSelectedChannel = false;
                YouTubeAccount firstImportedAccount = null;
                for (AccountInt accountInt : accountsInt) {
                    YouTubeAccount account = YouTubeAccount.fromExternal(accountInt, externalAccount);
                    if (firstImportedAccount == null) firstImportedAccount = account;
                    // Preserve the active channel reported by YouTube instead of
                    // silently selecting the first item returned by the account list.
                    account.setSelected(accountInt.isSelected());
                    if (accountInt.isSelected()) hasServerSelectedChannel = true;
                    addAccount(account);
                }

                // Some responses omit the active marker. In that case the newly
                // connected Google account must still become the active session.
                if (!hasServerSelectedChannel && firstImportedAccount != null) {
                    for (Account existing : mAccounts) {
                        ((YouTubeAccount) existing).setSelected(false);
                    }
                    firstImportedAccount.setSelected(true);
                }
                persistAccounts();
                onAccountChanged();
                mSignInService.checkAuth();
                accountActivated = true;

                if (!emitter.isDisposed()) {
                    String label = externalAccount.getEmail() != null
                            ? externalAccount.getEmail() : externalAccount.getDisplayName();
                    emitter.onNext(label != null ? label : "Google hesabı bağlandı");
                    emitter.onComplete();
                }
            } catch (Exception e) {
                if (!accountActivated) {
                    restoreAuthHeaders(authHeaders, previousHeaders);
                }
                Log.e(TAG, "External Google sign-in failed: " + e.getMessage());
                if (!emitter.isDisposed()) emitter.onError(e);
            }
        });
    }

    @Nullable
    public List<Account> getAccounts() {
        return mAccounts;
    }

    /**
     * Set selected account token
     */
    private void persistRefreshToken(String refreshToken) {
        if (refreshToken == null) {
            Log.e(TAG, "Refresh token is null");
            return;
        }

        // Create initial account (with only refresh key)
        YouTubeAccount tempAccount = YouTubeAccount.fromToken(refreshToken);
        addAccount(tempAccount);

        // Use initial account to create auth header and fetch the accounts below
        mSignInService.invalidateCache();
        mSignInService.checkAuth();

        // Remove initial account (with only refresh key)
        mAccounts.remove(tempAccount); // multi thread fix

        List<AccountInt> accountsInt = getAuthService().getAccounts(); // runs under auth header from above

        if (accountsInt != null) {
            for (AccountInt accountInt : accountsInt) {
                YouTubeAccount account = YouTubeAccount.from(accountInt);
                account.setRefreshToken(refreshToken);
                addAccount(account);
            }
        }

        fixSelectedAccount();

        // Apply merged tokens
        mSignInService.checkAuth();

        persistAccounts();
        onAccountChanged();
    }

    private static void restoreAuthHeaders(Map<String, String> target, Map<String, String> snapshot) {
        target.clear();
        target.putAll(snapshot);
    }

    private void addAccount(Account newAccount) {
        if (newAccount.isSelected()) {
            for (Account account : mAccounts) {
                ((YouTubeAccount) account).setSelected(false);
            }
        }

        mAccounts.add(newAccount);
    }

    public void selectAccount(Account newAccount) {
        if (Helpers.equals(newAccount, getSelectedAccount())) {
            return;
        }

        for (Account account : mAccounts) {
            ((YouTubeAccount) account).setSelected(newAccount != null && newAccount.equals(account));
        }

        persistAccounts();

        onAccountChanged();
    }

    public void removeAccount(Account account) {
        if (account != null && mAccounts.contains(account)) {
            mAccounts.remove(account);

            // Removing the selected channel must not leave the remaining channels
            // signed out. Select a surviving profile before persisting the list.
            if (getSelectedAccount() == null && !mAccounts.isEmpty()) {
                ((YouTubeAccount) mAccounts.get(0)).setSelected(true);
            }
            persistAccounts();

            if (account instanceof YouTubeAccount && ((YouTubeAccount) account).usesExternalOAuth()) {
                String externalId = ((YouTubeAccount) account).getExternalAccountId();
                boolean stillReferenced = false;
                for (Account remaining : mAccounts) {
                    if (remaining instanceof YouTubeAccount
                            && ((YouTubeAccount) remaining).usesExternalOAuth()
                            && Helpers.equals(externalId, ((YouTubeAccount) remaining).getExternalAccountId())) {
                        stillReferenced = true;
                        break;
                    }
                }
                if (!stillReferenced) {
                    mSignInService.forgetExternalAccount(externalId);
                }
            }

            onAccountChanged();
        }
    }

    public Account getSelectedAccount() {
        for (Account account : mAccounts) {
            if (account != null && account.isSelected()) {
                return account;
            }
        }

        return null;
    }

    private void persistAccounts() {
        setAccountManagerData(Helpers.mergeArray(mAccounts.toArray()));
    }

    private void restoreAccounts() {
        String data = getAccountManagerData();

        if (data != null) {
            String[] split = Helpers.splitArray(data);
            mAccounts.clear();

            for (String spec : split) {
                mAccounts.add(YouTubeAccount.from(spec));
            }
        }

        //notifyListeners();
    }

    private void setAccountManagerData(String data) {
        // We don't have context, so can't create instance here.
        // Let's hope someone already created one for us.
        if (GlobalPreferences.sInstance == null) {
            Log.e(TAG, "GlobalPreferences is null!");
            return;
        }

        GlobalPreferences.sInstance.setMediaServiceAccountData(data);
    }

    private String getAccountManagerData() {
        // We don't have context, so can't create instance here.
        // Let's hope someone already created one for us.
        if (GlobalPreferences.sInstance == null) {
            Log.e(TAG, "GlobalPreferences is null!");
            return null;
        }

        return GlobalPreferences.sInstance.getMediaServiceAccountData();
    }

    public void init() {
        restoreAccounts();
    }

    public void addOnAccountChange(OnAccountChange listener) {
        if (!mListeners.contains(listener)) {
            if (listener instanceof MediaServicePrefs) {
                mListeners.add(0, listener);
            } else {
                mListeners.add(listener);
            }
        }
    }

    /**
     * Fix situations when there is no selected account<br/>
     * Mark first one as selected.
     */
    private void fixSelectedAccount() {
        if (mAccounts.isEmpty()) {
            return;
        }

        if (getSelectedAccount() == null) {
            selectAccount(mAccounts.get(0));
        }
    }

    private void onAccountChanged() {
        mSignInService.invalidateCache();
        AppService.instance().invalidateCache(); // regenerate visitor data
        FormatInfoWrapper.resetClient();

        notifyListeners();
    }

    /**
     * Sync avatars, names and emails
     */
    public void syncStorage() {
        if (mStorageSynced)
            return;

        List<Account> storedAccounts = getAccounts();

        if (storedAccounts != null && !storedAccounts.isEmpty()) {
            Account selectedAccount = getSelectedAccount();
            // External OAuth accounts already carry host-owned identity and channel metadata.
            // Never import them again as legacy refresh-token accounts.
            if (selectedAccount instanceof YouTubeAccount
                    && ((YouTubeAccount) selectedAccount).usesExternalOAuth()) {
                mStorageSynced = true;
                return;
            }

            List<AccountInt> newAccounts = getAuthService().getAccounts();

            if (newAccounts != null) {
                for (AccountInt newAccount : newAccounts) {
                    YouTubeAccount account = YouTubeAccount.from(newAccount);
                    account.setSelected(account.equals(selectedAccount));
                    addAccount(account);
                }
                persistAccounts();
            }
        }

        mStorageSynced = true;
    }

    private void notifyListeners() {
        Account account = getSelectedAccount();

        // Fix sign in bug
        mListeners.forEach(listener -> {
            if (listener instanceof MediaServicePrefs) {
                listener.onAccountChanged(account);
            } else {
                RxHelper.runUser(() -> listener.onAccountChanged(account));
            }
        });
    }

    @NonNull
    private static AuthService getAuthService() {
        return AuthService.instance();
    }
}
