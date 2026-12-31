package com.campus.market.module.user.validation;

import java.util.Locale;

public final class AccountNames {
    private AccountNames() {}
    public static String normalize(String account) {
        return account == null ? null : account.strip().toLowerCase(Locale.ROOT);
    }
}
