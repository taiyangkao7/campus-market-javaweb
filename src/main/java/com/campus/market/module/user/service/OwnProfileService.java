package com.campus.market.module.user.service;

import jakarta.validation.Valid;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.user.dto.OwnProfile;
import com.campus.market.module.user.dto.ProfileForm;
import com.campus.market.module.user.repository.UserAccountRepository;

@Service
@Validated
public class OwnProfileService {
    private final UserAccountRepository users;
    private final com.campus.market.common.auth.ActorAccess access;
    public OwnProfileService(UserAccountRepository users,com.campus.market.common.auth.ActorAccess access) { this.users = users; this.access=access; }

    // 只接受由认证组件取得的当前身份，没有对外接收任意目标用户编号的资料查询。
    public OwnProfile view(SessionUser actor) {
        access.active(actor);
        return users.enabledProfile(actor.id()).orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_REQUIRED));
    }

    public boolean needsContact(SessionUser actor) {
        String contact = view(actor).contact();
        return contact == null || contact.isBlank();
    }

    @Transactional
    public OwnProfile update(SessionUser actor, @Valid ProfileForm form) {
        view(actor);
        if (users.updateOwnProfile(actor.id(), form.getNickname(), UserAccountService.blankToNull(form.getContact())) != 1) {
            throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        }
        return view(actor);
    }
}
