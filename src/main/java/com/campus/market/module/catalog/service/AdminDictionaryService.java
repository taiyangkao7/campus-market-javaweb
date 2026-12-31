package com.campus.market.module.catalog.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.catalog.repository.AdminDictionaryRepository;
import com.campus.market.module.catalog.repository.AdminDictionaryRepository.Row;

/**
 * 分类与校园区域的后台维护。
 * 规则：名称唯一且去首尾空白；不用了的项一律「停用」而不是删除；已被商品引用的项拒绝删除并给出提示。
 */
@Service
public class AdminDictionaryService {

    /** 两种字典的元信息。表名与外键列只从这里取，绝不来自请求参数。 */
    public enum Kind {
        CATEGORY("categories", "category_id", "分类", 40, "/admin/category/list"),
        AREA("meeting_areas", "area_id", "校园区域", 60, "/admin/area/list");

        private final String table;
        private final String productColumn;
        private final String label;
        private final int maxNameLength;
        private final String listPath;

        Kind(String table, String productColumn, String label, int maxNameLength, String listPath) {
            this.table = table;
            this.productColumn = productColumn;
            this.label = label;
            this.maxNameLength = maxNameLength;
            this.listPath = listPath;
        }

        public String table() { return table; }
        public String productColumn() { return productColumn; }
        public String label() { return label; }
        public int maxNameLength() { return maxNameLength; }
        public String listPath() { return listPath; }
        public String basePath() { return listPath.substring(0, listPath.length() - "/list".length()); }
    }

    private final AdminDictionaryRepository dictionaries;

    public AdminDictionaryService(AdminDictionaryRepository dictionaries) { this.dictionaries = dictionaries; }

    public List<Row> rows(Kind kind) { return dictionaries.list(kind.table(), kind.productColumn()); }

    /** 名称校验：空、超长、控制字符、重名。返回空 Map 表示通过。 */
    public Map<String, String> validate(Kind kind, String name, Long excludeId) {
        Map<String, String> errors = new LinkedHashMap<>();
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty()) {
            errors.put("name", "请输入" + kind.label() + "名称");
        } else if (trimmed.length() > kind.maxNameLength()) {
            errors.put("name", kind.label() + "名称不能超过" + kind.maxNameLength() + "字");
        } else if (trimmed.chars().anyMatch(Character::isISOControl)) {
            errors.put("name", kind.label() + "名称不能含控制字符");
        } else if (dictionaries.nameTaken(kind.table(), trimmed, excludeId)) {
            errors.put("name", "已有同名" + kind.label() + "，请换一个名称");
        }
        return errors;
    }

    @Transactional
    public void create(Kind kind, String name) {
        dictionaries.insert(kind.table(), require(kind, name, null));
    }

    @Transactional
    public void rename(Kind kind, long id, String name) {
        existing(kind, id);
        dictionaries.rename(kind.table(), id, require(kind, name, id));
    }

    @Transactional
    public void setEnabled(Kind kind, long id, boolean enabled) {
        existing(kind, id);
        dictionaries.setEnabled(kind.table(), id, enabled);
    }

    /**
     * 删除：仅在没有任何商品引用时允许。
     *
     * @return null 表示已删除；否则是被拒绝的原因，交由页面提示（例如「已被 N 件商品使用，请改为停用」）
     */
    @Transactional
    public String remove(Kind kind, long id) {
        Row row = existing(kind, id);
        if (row.productCount() > 0) {
            return "「" + row.name() + "」已被 " + row.productCount() + " 件商品使用，不能删除，请改为停用。";
        }
        dictionaries.delete(kind.table(), id);
        return null;
    }

    private String require(Kind kind, String name, Long excludeId) {
        Map<String, String> errors = validate(kind, name, excludeId);
        if (!errors.isEmpty()) { throw new BusinessException(ErrorCode.INVALID_ARGUMENT); }
        return name.strip();
    }

    private Row existing(Kind kind, long id) {
        if (id < 1) { throw new BusinessException(ErrorCode.INVALID_ARGUMENT); }
        return dictionaries.find(kind.table(), kind.productColumn(), id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
}
