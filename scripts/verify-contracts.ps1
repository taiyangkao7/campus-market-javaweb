# Called only by smoke-mysql.ps1 inside its owned, disposable MySQL instance.
# No connection settings or credentials are read here.
function Invoke-ContractChecks {
    $checks = [System.Collections.Generic.List[string]]::new()
    function Assert-Contract([string]$Name, [string]$Sql, [string]$Expected) {
        $actual = Invoke-Sql ("USE campus_market; " + $Sql)
        if ($actual -ne $Expected) { throw "数据契约检查失败：$Name" }
        $checks.Add($Name)
    }
    function Assert-Rejected([string]$Name, [string]$Sql, [string]$Code) {
        $entry = Start-OwnedProcess $clientExe @('--no-defaults', '--protocol=TCP', '--host=127.0.0.1', "--port=$DatabasePort", '--user=root', '--batch', '--skip-column-names', '--default-character-set=utf8mb4') @{ MYSQL_PWD = $password } ("USE campus_market; " + $Sql)
        if (-not $entry.Process.WaitForExit(10000)) { throw "约束检查超时：$Name" }
        $diagnostic = $entry.Error.GetAwaiter().GetResult()
        if ($entry.Process.ExitCode -eq 0 -or $diagnostic -notmatch "ERROR $Code ") { throw "预期约束未拒绝：$Name" }
        $checks.Add($Name)
    }
    $draft = Get-Content -LiteralPath (Join-Path $projectRoot 'database/design/shared-modules-v1.sql') -Raw -Encoding UTF8
    $ordersExist = Invoke-Sql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='campus_market' AND table_name='orders';"
    if ($ordersExist -eq '1') {
        # B1 now supplies the four transaction tables through Flyway. Keep this
        # disposable prototype check from recreating them; C remains a draft.
        $cStart = $draft.IndexOf('CREATE TABLE admin_action_logs')
        if ($cStart -lt 0) { throw 'C contract draft section is missing.' }
        $draft = $draft.Substring($cStart)
    }
    [void](Invoke-Sql ('USE campus_market; ' + $draft))
    $checks.Add('existing B Flyway tables and C review draft are compatible')
    [void](Invoke-Sql @'
USE campus_market;
INSERT INTO users(id,account,password_hash,nickname,enabled) VALUES
 (810001,'contract_seller','disabled-test-only','契约卖家',0),
 (810002,'contract_buyer_a','disabled-test-only','契约买家甲',0),
 (810003,'contract_buyer_b','disabled-test-only','契约买家乙',0);
INSERT INTO users(id,account,password_hash,nickname,role,enabled)
 VALUES(810004,'contract_admin','disabled-test-only','契约管理员','ADMIN',0);
INSERT INTO meeting_areas(id,name) VALUES(810001,'契约测试区域');
INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status) VALUES
 (810001,810001,'并发测试',1,810001,12.34,'契约原型','APPROVED'),
 (810002,810001,'回滚测试',1,810001,23.45,'契约原型','APPROVED'),
 (810003,810001,'管理关闭测试',1,810001,34.56,'契约原型','APPROVED');
INSERT INTO wanted_posts(user_id,title,category_id,budget,area_id,description)
 VALUES(810002,'求购教材',1,50,810001,'合成测试数据');
INSERT INTO product_messages(id,product_id,author_id,content) VALUES(810001,810001,810002,'请问还有吗？');
INSERT INTO product_messages(product_id,author_id,parent_id,content) VALUES(810001,810001,810001,'还有。');
DELIMITER $$
CREATE PROCEDURE contract_place_order(IN p_product BIGINT, IN p_buyer BIGINT, IN p_fail BOOLEAN, IN p_hold BOOLEAN)
BEGIN
    DECLARE v_order BIGINT;
    DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
    START TRANSACTION;
    UPDATE products SET trade_status='ORDERED'
      WHERE id=p_product AND seller_id<>p_buyer AND audit_status='APPROVED'
        AND trade_status='ON_SALE' AND current_order_id IS NULL;
    IF ROW_COUNT()<>1 THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='contract state conflict'; END IF;
    IF p_hold THEN DO SLEEP(1); END IF;
    INSERT INTO orders(product_id,buyer_id,seller_id,title_snapshot,price_snapshot)
      SELECT id,p_buyer,seller_id,title,price FROM products WHERE id=p_product;
    SET v_order=LAST_INSERT_ID();
    UPDATE products SET current_order_id=v_order WHERE id=p_product;
    INSERT INTO order_action_logs(order_id,actor_id,action,to_status)
      VALUES(v_order,p_buyer,'CREATE','PENDING_CONFIRMATION');
    IF p_fail THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='contract injected failure'; END IF;
    COMMIT;
END$$
DELIMITER ;
'@)
    Assert-Contract 'wanted defaults and decimal amount' "SELECT CONCAT(status,':',budget) FROM wanted_posts WHERE user_id=810002;" 'OPEN:50.00'
    Assert-Contract 'message reply links to root' 'SELECT COUNT(*) FROM product_messages WHERE parent_id=810001;' '1'
    Assert-Rejected 'negative wanted budget rejected' 'UPDATE wanted_posts SET budget=-1 WHERE user_id=810002;' '3819'
    Assert-Rejected 'unknown wanted status rejected' "UPDATE wanted_posts SET status='SOLD' WHERE user_id=810002;" '3819'
    Assert-Rejected 'orphan wanted user rejected' 'UPDATE wanted_posts SET user_id=899999 WHERE user_id=810002;' '1452'
    Assert-Rejected 'blank message rejected' "INSERT INTO product_messages(product_id,author_id,content) VALUES(810001,810002,'   ');" '3819'
    Assert-Rejected 'orphan reply rejected' "INSERT INTO product_messages(product_id,author_id,parent_id,content) VALUES(810001,810001,899999,'回复');" '1452'

    $race = @()
    foreach ($buyer in @(810002,810003)) {
        $race += Start-OwnedProcess $clientExe @('--no-defaults', '--protocol=TCP', '--host=127.0.0.1', "--port=$DatabasePort", '--user=root', '--batch', '--skip-column-names') @{ MYSQL_PWD = $password } "USE campus_market; CALL contract_place_order(810001,$buyer,FALSE,TRUE);"
    }
    foreach ($entry in $race) { if (-not $entry.Process.WaitForExit(15000)) { throw '并发条件更新超时。' } }
    $successes = @($race | Where-Object { $_.Process.ExitCode -eq 0 }).Count
    $conflicts = @($race | Where-Object { $_.Process.ExitCode -ne 0 -and $_.Error.GetAwaiter().GetResult().Contains('contract state conflict') }).Count
    if ($successes -ne 1 -or $conflicts -ne 1) { throw '两买家并发没有得到一成功、一冲突。' }
    $checks.Add('two concurrent buyers: one commits, one state conflict')
    Assert-Contract 'one active order and correct product link' "SELECT COUNT(*) FROM orders o JOIN products p ON p.current_order_id=o.id WHERE o.product_id=810001 AND p.trade_status='ORDERED' AND o.status='PENDING_CONFIRMATION' AND o.price_snapshot=12.34;" '1'
    Assert-Rejected 'DB prevents a second active order' "INSERT INTO orders(product_id,buyer_id,seller_id,title_snapshot,price_snapshot) VALUES(810001,810002,810001,'重复',12.34);" '1062'
    Assert-Rejected 'failure injected after product order and log writes' 'CALL contract_place_order(810002,810002,TRUE,FALSE);' '1644'
    Assert-Contract 'rollback restores product availability and link' "SELECT COUNT(*) FROM products WHERE id=810002 AND trade_status='ON_SALE' AND current_order_id IS NULL;" '1'
    Assert-Contract 'rollback leaves no order or extra action log' 'SELECT CONCAT((SELECT COUNT(*) FROM orders),(SELECT COUNT(*) FROM order_action_logs));' '11'

    [void](Invoke-Sql @'
USE campus_market;
SET @order_id=(SELECT current_order_id FROM products WHERE id=810001);
START TRANSACTION;
SELECT id INTO @locked_product FROM products WHERE id=810001 FOR UPDATE;
SELECT id INTO @locked_order FROM orders WHERE id=@order_id FOR UPDATE;
UPDATE orders SET status='CANCELLED',ended_at=NOW() WHERE id=@order_id AND status='PENDING_CONFIRMATION';
UPDATE products SET trade_status='ON_SALE',current_order_id=NULL
 WHERE id=810001 AND audit_status='APPROVED' AND trade_status='ORDERED' AND current_order_id=@order_id;
INSERT INTO order_action_logs(order_id,actor_id,action,from_status,to_status)
 SELECT id,buyer_id,'CANCEL','PENDING_CONFIRMATION','CANCELLED' FROM orders WHERE id=@order_id;
COMMIT;
CALL contract_place_order(810001,810003,FALSE,FALSE);
'@)
    Assert-Contract 'cancel permits a new order and retains history' "SELECT COUNT(*) FROM orders WHERE product_id=810001;" '2'
    Assert-Contract 'stale cancellation cannot unlock a newer order' "UPDATE products SET trade_status='ON_SALE',current_order_id=NULL WHERE id=810001 AND audit_status='APPROVED' AND trade_status='ORDERED' AND current_order_id=(SELECT MIN(id) FROM orders WHERE product_id=810001); SELECT ROW_COUNT();" '0'
    [void](Invoke-Sql @'
USE campus_market;
CALL contract_place_order(810003,810002,FALSE,FALSE);
SET @order_id=(SELECT current_order_id FROM products WHERE id=810003);
START TRANSACTION;
SELECT id INTO @locked_product FROM products WHERE id=810003 FOR UPDATE;
SELECT id INTO @locked_order FROM orders WHERE id=@order_id FOR UPDATE;
UPDATE orders SET status='ADMIN_CLOSED',ended_at=NOW() WHERE id=@order_id AND status IN ('PENDING_CONFIRMATION','WAITING_HANDOVER');
UPDATE products SET audit_status='BLOCKED',trade_status='OFF_SHELF',current_order_id=NULL WHERE id=810003 AND current_order_id=@order_id;
INSERT INTO order_action_logs(order_id,actor_id,action,from_status,to_status,reason)
 VALUES(@order_id,810004,'ADMIN_CLOSE','PENDING_CONFIRMATION','ADMIN_CLOSED','合成原型管理员操作');
COMMIT;
'@)
    Assert-Contract 'management close updates order product and link together' "SELECT COUNT(*) FROM products p JOIN orders o ON o.product_id=p.id WHERE p.id=810003 AND p.audit_status='BLOCKED' AND p.trade_status='OFF_SHELF' AND p.current_order_id IS NULL AND o.status='ADMIN_CLOSED';" '1'
    Assert-Contract 'old cancellation cannot restore blocked product' "UPDATE products SET trade_status='ON_SALE',current_order_id=NULL WHERE id=810003 AND audit_status='APPROVED' AND trade_status='ORDERED' AND current_order_id=(SELECT id FROM orders WHERE product_id=810003); SELECT ROW_COUNT();" '0'
    [void](Invoke-Sql "USE campus_market; INSERT INTO reports(reporter_id,product_id,reason) VALUES(810002,810003,'合成举报');")
    Assert-Rejected 'only one pending report per user and product' "INSERT INTO reports(reporter_id,product_id,reason) VALUES(810002,810003,'重复举报');" '1062'
    [void](Invoke-Sql "USE campus_market; UPDATE reports SET status='DISMISSED' WHERE reporter_id=810002; INSERT INTO reports(reporter_id,product_id,reason) VALUES(810002,810003,'新的举报');")
    Assert-Contract 'handled report history does not prevent a new report' 'SELECT COUNT(*) FROM reports WHERE reporter_id=810002;' '2'
    Assert-Rejected 'review score constraint' "INSERT INTO reviews(order_id,author_id,score,content) SELECT id,buyer_id,6,'测试' FROM orders LIMIT 1;" '3819'
    [void](Invoke-Sql "USE campus_market; INSERT INTO reviews(order_id,author_id,score,content) SELECT id,buyer_id,5,'仅用于唯一约束原型，业务必须另查已完成' FROM orders ORDER BY id LIMIT 1;")
    Assert-Rejected 'one review per order' "INSERT INTO reviews(order_id,author_id,score,content) SELECT order_id,author_id,5,'重复评价' FROM reviews LIMIT 1;" '1062'
    return [ordered]@{ version = 'A1-A3-v1'; passed = $checks.Count; checks = $checks.ToArray(); result = 'PASS'; scope = 'MySQL schema and transaction prototype only; not module integration or permission acceptance' }
}

