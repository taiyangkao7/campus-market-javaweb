MERGE INTO categories (id, name, enabled) KEY(id) VALUES
    (1, '教材书籍', TRUE), (2, '数码产品', TRUE), (3, '生活用品', TRUE), (4, '体育用品', TRUE);
MERGE INTO meeting_areas (id, name, enabled) KEY(id) VALUES
    (1, '图书馆前广场（演示）', TRUE), (2, '学生中心（演示）', TRUE);
