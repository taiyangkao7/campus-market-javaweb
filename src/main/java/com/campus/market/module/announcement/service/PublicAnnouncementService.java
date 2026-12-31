package com.campus.market.module.announcement.service;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.ActorAccess;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.*;
import com.campus.market.module.announcement.dto.PublicAnnouncement;
import com.campus.market.module.announcement.repository.PublicAnnouncementRepository;

@Service
@Transactional(readOnly = true)
public class PublicAnnouncementService {
    private final PublicAnnouncementRepository announcements;
    private final ActorAccess access;

    public PublicAnnouncementService(PublicAnnouncementRepository announcements, ActorAccess access) {
        this.announcements = announcements;
        this.access = access;
    }
    public java.util.List<PublicAnnouncement> recent() { return announcements.recent(); }
    /** 只考虑最新公告。用户关闭后不会回退到更早的公告。 */
    public PublicAnnouncement popup(SessionUser actor) {
        return announcements.latest()
                .filter(notice -> actor == null || !announcements.isDismissed(actor.id(), notice.id()))
                .orElse(null);
    }

    @Transactional
    public void dismiss(SessionUser actor, long id) {
        long userId = access.active(actor).id();
        try {
            if (announcements.dismissVisible(userId, id) == 0) {
                throw new BusinessException(ErrorCode.NOT_FOUND);
            }
        } catch (DuplicateKeyException alreadyDismissed) {
            // Repeated or concurrent requests leave the same per-account preference.
        }
    }

    public PageResult<PublicAnnouncement> list(Integer page) { return announcements.list(PageRequest.of(page, null)); }
    public PublicAnnouncement detail(long id) {
        if (id < 1) throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        return announcements.findVisible(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
}
