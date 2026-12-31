package com.campus.market.common.auth;

import java.io.Serializable;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpSession;

/** An account's attributes within the browser's HttpOnly servlet session. */
public final class AccountSession implements HttpSession {
    static final String REGISTRY_KEY = AccountSession.class.getName() + ".registry";
    static final int MAX_ACCOUNTS = 32;

    static final class Registry implements Serializable {
        final Map<String, State> accounts = new HashMap<>();
        boolean authenticated;
    }

    static final class State implements Serializable {
        final Map<String, Object> attributes = new HashMap<>();
        final long createdAt = System.currentTimeMillis();
        long accessedAt = createdAt;
        int timeout;
        boolean invalid;

        State(int timeout) { this.timeout = timeout; }

        boolean expired(long now) {
            return invalid || timeout > 0 && now - accessedAt >= timeout * 1000L;
        }
    }

    private final HttpSession browser;
    private final Registry registry;
    private final String key;
    private final State state;
    private final boolean fresh;
    private final long previousAccess;

    AccountSession(HttpSession browser, Registry registry, String key, State state, boolean fresh) {
        this.browser = browser;
        this.registry = registry;
        this.key = key;
        this.state = state;
        this.fresh = fresh;
        this.previousAccess = state.accessedAt;
        state.accessedAt = System.currentTimeMillis();
    }

    public Object authenticationMonitor() { return registry; }

    boolean valid() {
        synchronized (registry) {
            try { browser.getCreationTime(); }
            catch (IllegalStateException expired) { return false; }
            return !state.invalid && registry.accounts.get(key) == state;
        }
    }

    private void checkValid() {
        if (!valid()) { throw new IllegalStateException("Account session has expired"); }
    }

    @Override public long getCreationTime() { checkValid(); return state.createdAt; }
    @Override public String getId() { checkValid(); return browser.getId(); }
    @Override public long getLastAccessedTime() { checkValid(); return previousAccess; }
    @Override public ServletContext getServletContext() { return browser.getServletContext(); }
    @Override public void setMaxInactiveInterval(int seconds) {
        synchronized (registry) { checkValid(); state.timeout = seconds; }
    }
    @Override public int getMaxInactiveInterval() { checkValid(); return state.timeout; }
    @Override public Object getAttribute(String name) {
        synchronized (registry) { checkValid(); return state.attributes.get(name); }
    }
    @Override public Enumeration<String> getAttributeNames() {
        synchronized (registry) { checkValid(); return Collections.enumeration(java.util.List.copyOf(state.attributes.keySet())); }
    }
    @Override public void setAttribute(String name, Object value) {
        synchronized (registry) {
            checkValid();
            if (value == null) { state.attributes.remove(name); }
            else { state.attributes.put(name, value); }
        }
    }
    @Override public void removeAttribute(String name) {
        synchronized (registry) { checkValid(); state.attributes.remove(name); }
    }
    @Override public void invalidate() {
        synchronized (registry) {
            checkValid();
            state.invalid = true;
            state.attributes.clear();
            registry.accounts.remove(key, state);
            // Keep the browser session while another account is authenticated.
            // Logging out the last account also retires its browser session ID.
            if (registry.authenticated && registry.accounts.values().stream()
                    .noneMatch(other -> other.attributes.get(SessionKeys.CURRENT_USER) instanceof SessionUser)) {
                browser.invalidate();
            }
        }
    }
    @Override public boolean isNew() { checkValid(); return fresh; }
}
