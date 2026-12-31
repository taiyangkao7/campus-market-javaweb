package com.campus.market.module.wanted.service;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.*;
import com.campus.market.common.status.WantedStatus;
import com.campus.market.module.wanted.dto.*;
import com.campus.market.module.wanted.repository.WantedRepository;

@Service @Validated
public class WantedService {
    private final WantedRepository posts;
    private final ActorAccess access;
    public WantedService(WantedRepository posts,ActorAccess access) { this.posts=posts; this.access=access; }
    public record State(long wantedId,WantedStatus status) { }
    public record AdminClosure(long wantedId,WantedStatus status,boolean changed) { }
    @Transactional(readOnly=true)
    public PageResult<PublicWanted> search(@Valid @NotNull WantedSearch search) { return posts.search(search); }
    @Transactional(readOnly=true)
    public PublicWanted detail(long id) { positive(id); return posts.visible(id).orElseThrow(()->fail(ErrorCode.NOT_FOUND)); }
    @Transactional(readOnly=true)
    public PageResult<OwnWanted> mine(SessionUser actor,Integer page,WantedStatus status) {
        access.active(actor); return posts.mine(actor.id(),status,PageRequest.of(page,null));
    }
    @Transactional(readOnly=true)
    public OwnWanted own(SessionUser actor,long id) {
        owner(actor,id,false); return posts.own(id,actor.id()).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
    }
    @Transactional
    public State create(SessionUser actor,@Valid @NotNull WantedForm form) {
        access.active(actor); dictionaries(form);
        return new State(posts.create(actor.id(),form),WantedStatus.OPEN);
    }
    @Transactional
    public State update(SessionUser actor,long id,@Valid @NotNull WantedForm form) {
        var record=owner(actor,id,true); requireOpen(record.status()); dictionaries(form);
        changed(posts.update(id,actor.id(),form)); return new State(id,WantedStatus.OPEN);
    }
    @Transactional
    public State resolve(SessionUser actor,long id) {
        var record=owner(actor,id,true);
        if(record.status()==WantedStatus.RESOLVED) return new State(id,WantedStatus.RESOLVED);
        requireOpen(record.status()); changed(posts.resolve(id)); return new State(id,WantedStatus.RESOLVED);
    }
    @Transactional
    public State close(SessionUser actor,long id) {
        var record=owner(actor,id,true);
        if(record.status()==WantedStatus.CLOSED) return new State(id,WantedStatus.CLOSED);
        requireOpen(record.status()); changed(posts.close(id,actor.id(),"本人关闭")); return new State(id,WantedStatus.CLOSED);
    }
    /** C calls this same bean; REQUIRED joins the caller's audit transaction. */
    @Transactional
    public AdminClosure closeByAdmin(SessionUser actor,long id,@Valid @NotNull CloseReason reason) {
        access.admin(actor); positive(id);
        var record=posts.ownership(id,true).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        if(record.status()==WantedStatus.CLOSED) return new AdminClosure(id,WantedStatus.CLOSED,false);
        requireOpen(record.status()); changed(posts.close(id,actor.id(),reason.reason())); return new AdminClosure(id,WantedStatus.CLOSED,true);
    }
    private WantedRepository.Ownership owner(SessionUser actor,long id,boolean lock) {
        access.active(actor); positive(id);
        var record=posts.ownership(id,lock).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        if(record.userId()!=actor.id()) throw fail(ErrorCode.FORBIDDEN);
        return record;
    }
    private void dictionaries(WantedForm form) {
        if(!posts.validDictionary("categories",form.getCategoryId()) || !posts.validDictionary("meeting_areas",form.getAreaId())) throw fail(ErrorCode.INVALID_ARGUMENT);
    }
    private static void requireOpen(WantedStatus status) { if(status!=WantedStatus.OPEN) throw fail(ErrorCode.STATE_CONFLICT); }
    private static void positive(long id) { if(id<=0) throw fail(ErrorCode.INVALID_ARGUMENT); }
    private static void changed(int count) { if(count!=1) throw fail(ErrorCode.STATE_CONFLICT); }
    private static BusinessException fail(ErrorCode error) { return new BusinessException(error); }
}
