package com.campus.market.module.user.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.PageRequest;
import com.campus.market.common.page.PageResult;
import com.campus.market.common.status.Role;
import com.campus.market.module.user.repository.AdminUserRepository;
import com.campus.market.module.user.repository.AdminUserRepository.Row;

/** 后台用户管理：启停账号。停用会推进 credential_version，旧会话立即失效。 */
@Service
public class AdminUserService {
    private final AdminUserRepository users;

    public AdminUserService(AdminUserRepository users) { this.users = users; }

    public PageResult<Row> list(String keyword, Role role, Boolean enabled, PageRequest request) {
        return users.page(keyword, role, enabled, request);
    }

    public void enable(long targetId) {
        Row target = users.findById(targetId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        users.setEnabled(target.id(), true);
    }

    /** 不能停用自己；不能停用最后一个启用中的管理员。违反时抛 STATE_CONFLICT。
     *  计数在事务内用 SELECT ... FOR UPDATE 串行化：并发互停时后到事务会等先到事务
     *  提交后重新计数，最终启用管理员数不会归零（组长验收 #1）。 */
    @Transactional
    public void disable(long targetId, long operatorId) {
        Row target = users.findById(targetId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (target.id() == operatorId) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        if (target.role() == Role.ADMIN && users.countEnabledAdminsForUpdate() <= 1) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        users.disableAndRevoke(targetId);
    }
}
