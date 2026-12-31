package com.campus.market.module.user.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import jakarta.validation.Valid;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.user.dto.*;

@Service @Validated
public class AccountRecoveryService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final ActorAccess access;
    private final SecureRandom random=new SecureRandom();
    public AccountRecoveryService(JdbcTemplate jdbc,PasswordEncoder passwords,ActorAccess access) {
        this.jdbc=jdbc; this.passwords=passwords; this.access=access;
    }
    private record Account(long id,String passwordHash,long version,boolean enabled,String codeHash,
            Instant expiresAt,int attempts,Instant lockedUntil) {}
    private Optional<Account> locked(String column,Object value) {
        // column is selected exclusively by the two methods below, never from a request.
        return jdbc.query("SELECT id,password_hash,credential_version,enabled,recovery_code_hash,recovery_code_expires_at,recovery_failed_attempts,recovery_locked_until FROM users WHERE "+column+"=? FOR UPDATE",
                (rs,n)->new Account(rs.getLong("id"),rs.getString("password_hash"),rs.getLong("credential_version"),rs.getBoolean("enabled"),
                        rs.getString("recovery_code_hash"),instant(rs.getTimestamp("recovery_code_expires_at")),
                        rs.getInt("recovery_failed_attempts"),instant(rs.getTimestamp("recovery_locked_until"))),value).stream().findFirst();
    }
    private static Instant instant(Timestamp value) { return value==null ? null : value.toInstant(); }
    private static boolean limited(Account account,Instant now) { return account.lockedUntil()!=null && account.lockedUntil().isAfter(now); }
    private void failed(Account account,Instant now) {
        int failures=account.lockedUntil()!=null ? 1 : Math.min(account.attempts()+1,5);
        jdbc.update("UPDATE users SET recovery_failed_attempts=?,recovery_locked_until=? WHERE id=?",failures,
                failures>=5 ? Timestamp.from(now.plus(Duration.ofMinutes(15))) : null,account.id());
    }
    private String issueCode(long id) {
        byte[] bytes=new byte[32]; random.nextBytes(bytes);
        String code=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("UPDATE users SET recovery_code_hash=?,recovery_code_expires_at=?,recovery_failed_attempts=0,recovery_locked_until=NULL WHERE id=?",
                digest(code),Timestamp.from(Instant.now().plus(Duration.ofDays(90))),id);
        return code;
    }
    /** Only called inside registration's transaction for the newly inserted account. */
    String initialize(String account) {
        var row=locked("account",account).orElseThrow();
        if(row.codeHash()!=null) throw new IllegalStateException("Recovery code already initialized");
        return issueCode(row.id());
    }
    @Transactional
    public Optional<String> issue(SessionUser actor,@Valid RecoveryIssueForm form) {
        access.active(actor);
        var row=locked("id",actor.id()).orElseThrow(()->new BusinessException(ErrorCode.LOGIN_REQUIRED));
        if(!row.enabled() || row.version()!=actor.credentialVersion()) throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        Instant now=Instant.now();
        if(limited(row,now)) return Optional.empty();
        if(!passwords.matches(form.getPassword(),row.passwordHash())) { failed(row,now); return Optional.empty(); }
        return Optional.of(issueCode(row.id()));
    }
    @Transactional
    public boolean reset(@Valid RecoveryForm form) {
        var row=locked("account",form.getAccount()).orElse(null);
        Instant now=Instant.now();
        if(row==null || !row.enabled() || limited(row,now)) return false;
        boolean matches=row.codeHash()!=null && MessageDigest.isEqual(row.codeHash().getBytes(StandardCharsets.US_ASCII),
                digest(form.getRecoveryCode()).getBytes(StandardCharsets.US_ASCII));
        if(!matches || row.expiresAt()==null || !row.expiresAt().isAfter(now)) { failed(row,now); return false; }
        jdbc.update("UPDATE users SET password_hash=?,credential_version=credential_version+1,recovery_code_hash=NULL,recovery_code_expires_at=NULL,recovery_failed_attempts=0,recovery_locked_until=NULL,updated_at=CURRENT_TIMESTAMP WHERE id=?",
                passwords.encode(form.getPassword()),row.id());
        return true;
    }
    private static String digest(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
