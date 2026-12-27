package com.sic.proto.data.sync;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

/** The account whose projects are shown and synchronized. Works without internet. */
public final class CurrentAccount {

    private CurrentAccount() {
    }

    /** Firebase {@code uid}; {@code null} if nobody is signed in or the email is not confirmed. */
    @Nullable
    public static String uid() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return user != null && user.isEmailVerified() ? user.getUid() : null;
    }
}
