package com.campus.market.module.announcement.service;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.PageRequest;
import com.campus.market.common.page.PageResult;
import com.campus.market.common.status.AnnouncementStatus;
import com.campus.market.module.announcement.repository.AdminAnnouncementRepository;
import com.campus.market.module.announcement.repository.AdminAnnouncementRepository.Row;

/** 后台公告管理：标题 1-120、内容 1-2000，去首尾空白；新公告一律先存草稿。 */
@Service
public class AdminAnnouncementService {
    public static final int TITLE_MAX = 120;
    public static final int CONTENT_MAX = 2000;

    private final AdminAnnouncementRepository announcements;

    public AdminAnnouncementService(AdminAnnouncementRepository announcements) { this.announcements = announcements; }

    public record Form(String title, String content) { }

    public PageResult<Row> list(AnnouncementStatus status, PageRequest request) { return announcements.page(status, request); }

    public Row detail(long id) {
        return announcements.findById(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    public Form editForm(long id) {
        Row row = detail(id);
        return new Form(row.title(), row.content());
    }

    public Map<String, String> validate(Form form) {
        Map<String, String> errors = new LinkedHashMap<>();
        String title = form == null || form.title() == null ? "" : form.title().strip();
        String content = form == null || form.content() == null ? "" : form.content().strip();
        if (title.isEmpty()) { errors.put("title", "标题不能为空"); }
        else if (title.length() > TITLE_MAX) { errors.put("title", "标题不能超过 " + TITLE_MAX + " 字"); }
        if (content.isEmpty()) { errors.put("content", "内容不能为空"); }
        else if (content.length() > CONTENT_MAX) { errors.put("content", "内容不能超过 " + CONTENT_MAX + " 字"); }
        return errors;
    }

    @Transactional
    public long create(Form form) {
        return announcements.insert(normalize(form.title()), normalize(form.content()));
    }

    @Transactional
    public void update(long id, Form form) {
        detail(id);
        announcements.update(id, normalize(form.title()), normalize(form.content()));
    }

    @Transactional
    public void publish(long id) {
        detail(id);
        announcements.publish(id);
    }

    @Transactional
    public void unpublish(long id) {
        detail(id);
        announcements.unpublish(id);
    }

    @Transactional
    public void delete(long id) {
        detail(id);
        announcements.delete(id);
    }

    private static String normalize(String value) { return value == null ? "" : value.strip(); }
}
