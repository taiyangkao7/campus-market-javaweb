package com.campus.market;

import java.sql.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.assertj.core.api.Assertions.*;

/** Runs only against a separate disposable schema, never the user's campus_market. */
@EnabledIfSystemProperty(named="b456.mysql",matches="true")
class AppointmentBuildingMigrationMySqlTest {
    @ParameterizedTest @ValueSource(strings={"010","011","012","013"})
    void upgradingPreservesExistingProductsMeetingAndPendingChange(String fromVersion) throws Exception {
        int baseline = Integer.parseInt(fromVersion);
        String host=System.getenv().getOrDefault("DB_HOST","127.0.0.1");
        String port=System.getenv().getOrDefault("DB_PORT","3307");
        String user=System.getenv().getOrDefault("DB_USERNAME","root");
        String password=System.getenv().getOrDefault("DB_PASSWORD","");
        String server="jdbc:mysql://"+host+":"+port+"/";
        String schema="campus_market_building_upgrade_"+fromVersion+"_test";
        try(var c=DriverManager.getConnection(server,user,password);var s=c.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS "+schema);
            s.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");
        }
        String url=server+schema+"?connectionTimeZone=Asia/Shanghai";
        try {
            Flyway.configure().dataSource(url,user,password).target(fromVersion).load().migrate();
            try(var c=DriverManager.getConnection(url,user,password);var s=c.createStatement()) {
                s.executeUpdate("INSERT INTO users(id,account,password_hash,nickname) VALUES(1,'migration_seller','TEST_ONLY','卖家'),(2,'migration_buyer','TEST_ONLY','买家')");
                s.executeUpdate("INSERT INTO meeting_areas(id,name) VALUES(1,'二期')");
                s.executeUpdate("INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status) VALUES(1,1,'升级测试',1,1,12.50,'合成数据','APPROVED')");
                s.executeUpdate("INSERT INTO orders(id,product_id,buyer_id,seller_id,title_snapshot,price_snapshot,status,meeting_area_id,meeting_time) VALUES(1,1,2,1,'升级测试',12.50,'WAITING_HANDOVER',1,'2030-10-30 17:30:01')");
                s.executeUpdate("UPDATE products SET current_order_id=1,trade_status='ORDERED' WHERE id=1");
                s.executeUpdate("INSERT INTO order_change_requests(id,order_id,requester_id,kind,reason,proposed_area_id,proposed_time) VALUES(1,1,1,'APPOINTMENT','旧版改约',1,'2030-10-31 18:00:00')");
                if(baseline >= 12) s.executeUpdate("UPDATE orders SET meeting_building=14 WHERE id=1");
                if(baseline >= 13) s.executeUpdate("UPDATE products SET building_number=13 WHERE id=1");
            }
            var flyway=Flyway.configure().dataSource(url,user,password).load();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(16 - baseline);
            flyway.validate();
            try(var c=DriverManager.getConnection(url,user,password);var s=c.createStatement()) {
                try(var r=s.executeQuery("SELECT meeting_area_id,meeting_building,meeting_time,status FROM orders WHERE id=1")) {
                    assertThat(r.next()).isTrue();assertThat(r.getLong(1)).isEqualTo(1);
                    if(baseline >= 12) assertThat(r.getInt(2)).isEqualTo(14);else assertThat(r.getObject(2)).isNull();
                    assertThat(r.getObject(3,java.time.LocalDateTime.class)).hasToString("2030-10-30T17:30:01");
                    assertThat(r.getString(4)).isEqualTo("WAITING_HANDOVER");
                }
                try(var r=s.executeQuery("SELECT proposed_building,status FROM order_change_requests WHERE id=1")) {
                    assertThat(r.next()).isTrue();assertThat(r.getObject(1)).isNull();assertThat(r.getString(2)).isEqualTo("PENDING");
                }
                s.executeUpdate("UPDATE orders SET meeting_building=15 WHERE id=1");
                assertThatThrownBy(()->s.executeUpdate("UPDATE orders SET meeting_building=16 WHERE id=1")).isInstanceOf(SQLException.class);
                assertThatThrownBy(()->s.executeUpdate("UPDATE order_change_requests SET proposed_building=0 WHERE id=1")).isInstanceOf(SQLException.class);
                try(var r=s.executeQuery("SELECT building_number FROM products WHERE id=1")) {
                    assertThat(r.next()).isTrue();
                    if(baseline >= 13) assertThat(r.getInt(1)).isEqualTo(13);else assertThat(r.getObject(1)).isNull();
                }
                s.executeUpdate("UPDATE products SET building_number=15 WHERE id=1");
                assertThatThrownBy(()->s.executeUpdate("UPDATE products SET building_number=16 WHERE id=1")).isInstanceOf(SQLException.class);
            }
        } finally {
            try(var c=DriverManager.getConnection(server,user,password);var s=c.createStatement()) {s.execute("DROP DATABASE "+schema);}
        }
    }
}
