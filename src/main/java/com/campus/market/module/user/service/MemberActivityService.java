package com.campus.market.module.user.service;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import com.campus.market.common.auth.ActorAccess;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.page.PageRequest;
import com.campus.market.module.user.dto.MemberSection;
import com.campus.market.module.user.integration.MemberActivityPage;

@Service
public class MemberActivityService {
    private final Map<MemberSection,MemberActivityPage> pages=new EnumMap<>(MemberSection.class);
    private final ActorAccess access;
    public MemberActivityService(List<MemberActivityPage> adapters, ActorAccess access) {
        this.access=access;
        for(var adapter:adapters) {
            var section=adapter.section();
            if(section==null || !Set.of(MemberSection.PRODUCTS,MemberSection.ORDERS,MemberSection.REVIEWS).contains(section)
                    || pages.putIfAbsent(section,adapter)!=null) {
                throw new IllegalStateException("Invalid or duplicate member page adapter");
            }
        }
    }

    public Map<String,Boolean> availability() {
        var ready=new java.util.LinkedHashMap<String,Boolean>();
        for(var section:MemberSection.values()) ready.put(section.getSlug(),
                section==MemberSection.FAVORITES || section==MemberSection.WANTED || pages.containsKey(section));
        return Map.copyOf(ready);
    }

    public String render(MemberSection section, SessionUser actor, PageRequest page, Model model) {
        SessionUser verified=access.active(actor);
        var adapter=pages.get(section);
        String view=adapter==null ? "user/activity" : adapter.render(verified,page,model);
        // An adapter returns a local template, never a redirect derived from input.
        if(view==null || !view.matches("[a-z][a-z0-9_/-]*")) throw new IllegalStateException("Invalid member template");
        model.addAttribute("currentUser",verified);
        model.addAttribute("pageTitle",section.getTitle());
        model.addAttribute("activeNav","center");
        model.addAttribute("section",section);
        model.addAttribute("memberSections",MemberSection.values());
        model.addAttribute("memberAvailability",availability());
        return view;
    }
}
