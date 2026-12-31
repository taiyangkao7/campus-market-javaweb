package com.campus.market.common.auth;

import org.springframework.stereotype.Component;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.Role;
import com.campus.market.module.user.repository.UserIdentityRepository;

/** Service-level identity check, including calls from another module. */
@Component
public class ActorAccess {
    private final UserIdentityRepository users;
    public ActorAccess(UserIdentityRepository users) { this.users = users; }
    public SessionUser active(SessionUser actor) {
        if (actor == null) throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        return users.findEnabled(actor.id()).filter(current -> current.credentialVersion()==actor.credentialVersion())
                .orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_REQUIRED));
    }
    public SessionUser admin(SessionUser actor) {
        SessionUser verified = active(actor);
        if (verified.role() != Role.ADMIN) throw new BusinessException(ErrorCode.FORBIDDEN);
        return verified;
    }
}
