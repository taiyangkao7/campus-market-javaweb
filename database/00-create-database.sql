-- 由具备建库权限的维护人员执行，然后为应用单独创建账号。
CREATE DATABASE IF NOT EXISTS campus_market
    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
-- 在本地单独执行 CREATE USER ... IDENTIFIED BY ...，不要把真实密码提交到 Git。
-- 应用使用 Flyway 自动建表，需要该库的 SELECT, INSERT, UPDATE, DELETE,
-- CREATE, ALTER, INDEX, REFERENCES 权限。不要授予全局权限。
