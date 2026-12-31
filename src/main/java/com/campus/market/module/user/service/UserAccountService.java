package com.campus.market.module.user.service;

import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.user.dto.LoginForm;
import com.campus.market.module.user.dto.RegisterForm;
import com.campus.market.module.user.repository.UserAccountRepository;

@Service
@Validated
public class UserAccountService {
    private final UserAccountRepository users;
    private final PasswordEncoder passwords;
    private final String dummyHash;
    private final AccountRecoveryService recovery;

    public UserAccountService(UserAccountRepository users, PasswordEncoder passwords, AccountRecoveryService recovery) {
        this.users = users;
        this.passwords = passwords;
        this.recovery = recovery;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public String register(@Valid RegisterForm form) {
        if (users.accountExists(form.getAccount())) { throw new BusinessException(ErrorCode.STATE_CONFLICT); }
        String hash = passwords.encode(form.getPassword());
        try {
            // 固定创建 USER，所有权、角色及启停状态均不从表单绑定。
            users.create(form.getAccount(), hash, form.getNickname(), blankToNull(form.getContact()));
            return recovery.initialize(form.getAccount());
        } catch (DuplicateKeyException exception) {
            // 并发注册仍由 uk_users_account 唯一约束兜底。
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    public SessionUser authenticate(@Valid LoginForm form) {
        var account = users.credentials(form.getAccount()).orElse(null);
        boolean matches = passwords.matches(form.getPassword(), account == null ? dummyHash : account.passwordHash());
        if (account == null || !matches || !account.enabled()) {
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        return new SessionUser(account.id(), account.nickname(), account.role(),account.credentialVersion());
    }

    static String blankToNull(String value) { return value == null || value.isBlank() ? null : value; }
}
