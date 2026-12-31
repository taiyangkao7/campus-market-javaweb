package com.campus.market.module.announcement.service;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.*;
import com.campus.market.module.announcement.dto.PublicAnnouncement;
import com.campus.market.module.announcement.repository.PublicAnnouncementRepository;

@Service
@Transactional(readOnly = true)
public class PublicAnnouncementService {
    private final PublicAnnouncementRepository announcements;
    public PublicAnnouncementService(PublicAnnouncementRepository announcements) { this.announcements = announcements; }
    public java.util.List<PublicAnnouncement> recent() { return announcements.recent(); }
    /** 进站弹窗使用：最新一条已发布公告，没有返回 null。 */
    public PublicAnnouncement latest() { return announcements.latest().orElse(null); }

    public PageResult<PublicAnnouncement> list(Integer page) { return announcements.list(PageRequest.of(page, null)); }
    public PublicAnnouncement detail(long id) {
        if (id < 1) throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        return announcements.findVisible(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
}
