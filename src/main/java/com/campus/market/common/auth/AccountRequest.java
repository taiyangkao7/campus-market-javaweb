package com.campus.market.common.auth;

import java.util.Comparator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpSession;

/** The URL selects an account context; authentication still requires its browser cookie. */
final class AccountRequest extends HttpServletRequestWrapper {
    private final String key;
    private final String context;
    private final String servletPath;
    private AccountSession account;

    AccountRequest(HttpServletRequest request, String key, String prefix, String servletPath) {
        super(request);
        this.key = key;
        this.context = request.getContextPath() + prefix;
        this.servletPath = servletPath;
    }

    @Override public String getContextPath() { return context; }
    @Override public String getServletPath() { return servletPath; }
    @Override public String getPathInfo() { return null; }
    @Override public HttpSession getSession() { return getSession(true); }

    @Override public HttpSession getSession(boolean create) {
        if (account != null && account.valid()) { return account; }
        HttpSession browser = super.getSession(create);
        if (browser == null) { return null; }
        AccountSession.Registry registry;
        synchronized (browser) {
            registry = (AccountSession.Registry) browser.getAttribute(AccountSession.REGISTRY_KEY);
            if (registry == null) {
                if (!create) { return null; }
                registry = new AccountSession.Registry();
                browser.setAttribute(AccountSession.REGISTRY_KEY, registry);
            }
        }
        synchronized (registry) {
            long now = System.currentTimeMillis();
            registry.accounts.entrySet().removeIf(entry -> entry.getValue().expired(now));
            if (registry.accounts.values().stream()
                    .noneMatch(state -> state.attributes.get(SessionKeys.CURRENT_USER) instanceof SessionUser)) {
                registry.authenticated = false;
            }
            AccountSession.State state = registry.accounts.get(key);
            boolean fresh = state == null;
            if (fresh) {
                if (!create) { return null; }
                if (registry.accounts.size() >= AccountSession.MAX_ACCOUNTS) {
                    var anonymous = registry.accounts.entrySet().stream()
                            .filter(entry -> !(entry.getValue().attributes.get(SessionKeys.CURRENT_USER) instanceof SessionUser))
                            .min(Comparator.comparingLong(entry -> entry.getValue().accessedAt)).orElse(null);
                    if (anonymous == null) { throw new AccountLimitException(); }
                    anonymous.getValue().invalid = true;
                    registry.accounts.remove(anonymous.getKey());
                }
                state = new AccountSession.State(browser.getMaxInactiveInterval());
                registry.accounts.put(key, state);
            }
            account = new AccountSession(browser, registry, key, state, fresh);
            return account;
        }
    }

    @Override public String changeSessionId() {
        getSession(true);
        HttpSession browser = super.getSession(false);
        var registry = (AccountSession.Registry) browser.getAttribute(AccountSession.REGISTRY_KEY);
        synchronized (registry) {
            // Rotate on the browser's anonymous -> authenticated transition.
            // Later account logins retain the same cookie, including concurrent tabs.
            if (!registry.authenticated) {
                String id = super.changeSessionId();
                registry.authenticated = true;
                return id;
            }
            return browser.getId();
        }
    }

    static final class AccountLimitException extends IllegalStateException {}
}
