package com.campus.market.module.user.integration;

import org.springframework.ui.Model;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.page.PageRequest;
import com.campus.market.module.user.dto.MemberSection;

/** B supplies one adapter per personal section and owns its template and queries. */
public interface MemberActivityPage {
    MemberSection section();
    String render(SessionUser actor, PageRequest page, Model model);
}
