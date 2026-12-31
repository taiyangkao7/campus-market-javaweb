package com.campus.market.module.favorite.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.*;
import com.campus.market.module.favorite.dto.OwnFavorite;
import com.campus.market.module.favorite.repository.FavoriteRepository;

@Service
public class FavoriteService {
    private final ActorAccess access;
    private final FavoriteRepository favorites;
    public FavoriteService(ActorAccess access, FavoriteRepository favorites) { this.access=access; this.favorites=favorites; }
    public record State(long productId, boolean favorited) { }
    @Transactional
    public State add(SessionUser actor,long productId) {
        positive(productId);
        access.active(actor);
        favorites.lockVisible(productId);
        access.active(actor);
        favorites.add(actor.id(),productId);
        return new State(productId,true);
    }
    @Transactional
    public State remove(SessionUser actor,long productId) {
        positive(productId); access.active(actor);
        favorites.remove(actor.id(),productId);
        return new State(productId,false);
    }
    @Transactional(readOnly=true)
    public PageResult<OwnFavorite> mine(SessionUser actor,Integer page) {
        access.active(actor); return favorites.mine(actor.id(),PageRequest.of(page,null));
    }
    public boolean contains(SessionUser actor,long productId) {
        return actor != null && favorites.contains(access.active(actor).id(),productId);
    }
    private static void positive(long id) { if (id <= 0) throw new BusinessException(ErrorCode.INVALID_ARGUMENT); }
}
