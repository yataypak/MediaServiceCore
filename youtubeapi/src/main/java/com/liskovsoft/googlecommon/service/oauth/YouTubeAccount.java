package com.liskovsoft.googlecommon.service.oauth;

import androidx.annotation.NonNull;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.mediaserviceinterfaces.oauth.ExternalOAuthAccount;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.googlecommon.common.models.auth.info.AccountInt;
import com.liskovsoft.googlecommon.common.helpers.YouTubeHelper;

public class YouTubeAccount implements Account {
    private int mId;
    private String mName;
    private String mEmail;
    private String mImageUrl;
    private boolean mIsSelected;
    private String mRefreshToken;
    private boolean mHasChannel;
    private String mPageIdToken;
    private String mChannelName;
    // Stable host-side Google account key. Never contains an OAuth token.
    private String mExternalAccountId;

    public static YouTubeAccount from(AccountInt accountInt) {
        YouTubeAccount account = new YouTubeAccount();
        account.mName = accountInt.getName();
        account.mEmail = accountInt.getEmail();
        account.mImageUrl = YouTubeHelper.findOptimalResThumbnailUrl(accountInt.getThumbnails());
        account.mIsSelected = accountInt.isSelected();
        account.mHasChannel = accountInt.hasChannel();
        account.mPageIdToken = accountInt.getPageIdToken();
        account.mChannelName = accountInt.getChannelName();
        return account;
    }

    public static YouTubeAccount fromExternal(AccountInt accountInt, ExternalOAuthAccount externalAccount) {
        YouTubeAccount account = from(accountInt);
        account.mExternalAccountId = externalAccount.getAccountId();
        if (account.mEmail == null) account.mEmail = externalAccount.getEmail();
        if (account.mName == null) account.mName = externalAccount.getDisplayName();
        if (account.mImageUrl == null) account.mImageUrl = externalAccount.getAvatarUrl();
        return account;
    }

    public static YouTubeAccount from(String spec) {
        if (spec == null) return null;
        String[] split = Helpers.splitData(spec);
        YouTubeAccount account = new YouTubeAccount();
        account.mId = Helpers.parseInt(split, 0);
        account.mName = Helpers.parseStr(split, 1);
        account.mImageUrl = Helpers.parseStr(split, 2);
        account.mIsSelected = Helpers.parseBoolean(split, 3);
        account.mRefreshToken = Helpers.parseStr(split, 4);
        account.mEmail = Helpers.parseStr(split, 5);
        account.mHasChannel = Helpers.parseBoolean(split, 6, true);
        account.mPageIdToken = Helpers.parseStr(split, 7);
        account.mChannelName = Helpers.parseStr(split, 8);
        // Fields 0..8 are the legacy format; appended fields remain backward compatible.
        account.mExternalAccountId = Helpers.parseStr(split, 9);
        account.mImageUrl = YouTubeHelper.avatarBlockFix(account.mImageUrl);
        if (account.mRefreshToken == null && account.mExternalAccountId == null) return null;
        return account;
    }

    public static YouTubeAccount fromToken(String token) {
        YouTubeAccount account = new YouTubeAccount();
        account.mRefreshToken = token;
        account.mIsSelected = true;
        return account;
    }

    @NonNull
    @Override
    public String toString() {
        return Helpers.mergeData(mId, mName, mImageUrl, mIsSelected, mRefreshToken, mEmail,
                mHasChannel, mPageIdToken, mChannelName, mExternalAccountId);
    }

    @Override public int getId() { return mId; }
    @Override public String getName() { return mName; }
    @Override public String getEmail() { return mEmail; }
    @Override public String getAvatarImageUrl() { return mImageUrl; }
    @Override public boolean isSelected() { return mIsSelected; }
    @Override public boolean isEmpty() { return getName() == null && getEmail() == null; }
    public String getChannelName() { return mChannelName; }
    public String getRefreshToken() { return mRefreshToken; }
    public void setRefreshToken(String token) { mRefreshToken = token; }
    public void setSelected(boolean selected) { mIsSelected = selected; }
    public boolean hasChannel() { return mHasChannel; }
    public String getPageIdToken() { return mPageIdToken; }
    public String getExternalAccountId() { return mExternalAccountId; }
    public boolean usesExternalOAuth() { return mExternalAccountId != null; }

    @Override
    public boolean equals(Object obj) {
        if (obj instanceof YouTubeAccount) {
            YouTubeAccount account = (YouTubeAccount) obj;
            if (mExternalAccountId != null || account.mExternalAccountId != null) {
                if (!Helpers.equals(mExternalAccountId, account.mExternalAccountId)) return false;
                // External Google accounts may expose several YouTube channels.
                // Never merge profiles by display name/email: those values can be
                // identical across channels and would silently hide one of them.
                if (mPageIdToken != null && account.mPageIdToken != null) {
                    return Helpers.equals(mPageIdToken, account.mPageIdToken);
                }
                if (mChannelName != null && account.mChannelName != null) {
                    return Helpers.equals(mChannelName, account.mChannelName);
                }
                // Without a stable channel identity, prefer a visible duplicate over
                // accidentally merging two distinct channel profiles.
                return false;
            }
            String token = account.getRefreshToken();
            String pageId = account.getPageIdToken();
            String name = account.getName();
            String email = account.getEmail();
            String channel = account.getChannelName();
            boolean tokenEquals = Helpers.equals(token, getRefreshToken());
            boolean pageIdEquals = Helpers.equals(pageId, getPageIdToken());
            boolean nameEquals = Helpers.equals(name, getName());
            boolean emailEquals = email == null || getEmail() == null || Helpers.equals(email, getEmail());
            boolean channelEquals = channel == null || getChannelName() == null || Helpers.equals(channel, getChannelName());
            return (tokenEquals && pageIdEquals) || (nameEquals && emailEquals && channelEquals);
        }
        return super.equals(obj);
    }

    public void merge(Account account) {
        if (!equals(account)) return;
        YouTubeAccount originAccount = (YouTubeAccount) account;
        if (mRefreshToken == null) mRefreshToken = originAccount.getRefreshToken();
        if (mExternalAccountId == null) mExternalAccountId = originAccount.getExternalAccountId();
        if (mPageIdToken == null) mPageIdToken = originAccount.getPageIdToken();
        if (mEmail == null) mEmail = originAccount.getEmail();
    }
}
