package com.campus.market;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import static org.assertj.core.api.Assertions.*;

/** Actual HTTP writes and two application restarts against one isolated persistent MySQL schema. */
abstract class TradeHttpAcceptance {
    static final long SELLER=990001,BUYER=990002,OTHER=990003,ADMIN=990004,AREA=990099;
    static final Pattern TOKEN=Pattern.compile("<meta name=\"csrf-token\" content=\"([^\"]+)\"");
    static final String NEGATIVE="HTTP_NEGATIVE_REVIEW_EVIDENCE";
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    final List<Map<String,String>> stages=new ArrayList<>();
    final List<HttpClient> clients=new ArrayList<>();
    final String username=System.getenv().getOrDefault("DB_USERNAME","campus_app");
    final String password=System.getenv().getOrDefault("DB_PASSWORD","");
    final String loginPassword=UUID.randomUUID().toString();
    ConfigurableApplicationContext app;JdbcTemplate jdbc;int port,starts;boolean ownsFixture,cleanupCompleted;
    String mysqlVersion;
    long product,order,review,blockedProduct,blockedOrder,voidedChange,notice;
    String meetingTime,completedTime,soldTime;
    long logCount;
    record Actor(HttpClient client,String token) {}
    @FunctionalInterface interface Checked {void run() throws Exception;}

    @Test @Timeout(value=3,unit=TimeUnit.MINUTES)
    void runsPublicationTradeModerationAndPersistenceOverRealHttp() throws Exception {
        boolean success=false;
        Throwable primaryFailure=null;
        try {
            open();
            stage("01-empty-mysql-and-migrations",()->{
                assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo(TradeHttpDatabaseGuard.SCHEMA);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success=TRUE",Long.class)).isEqualTo(19);
                for(String table:List.of("users","products","orders","reviews","announcement_dismissals"))
                    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Long.class)).as(table).isZero();
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM meeting_areas WHERE id=?",Long.class,AREA)).isZero();
                ownsFixture=true;seedActors();
            });
            Actor seller=login("seller"),buyer=login("buyer"),other=login("other"),admin=login("admin");
            stage("02-four-real-login-sessions",()->{
                assertThat(data(get(seller,"/api/session",200)).path("id").asLong()).isEqualTo(SELLER);
                assertThat(data(get(buyer,"/api/session",200)).path("id").asLong()).isEqualTo(BUYER);
                assertThat(data(get(admin,"/api/session",200)).path("role").asText()).isEqualTo("ADMIN");
                jdbc.update("INSERT INTO announcements (title, content, status, published_at) VALUES (?, ?, 'PUBLISHED', CURRENT_TIMESTAMP)",
                        "HTTP公告弹窗验收", "独立验收公告");
                notice=jdbc.queryForObject("SELECT id FROM announcements WHERE title=?",Long.class,"HTTP公告弹窗验收");
                String dismiss="/announcement/"+notice+"/dismiss";
                assertThat(get(buyer,"/",200).body()).contains(dismiss);
                postForm(buyer,dismiss,Map.of(),302);
                postForm(buyer,dismiss,Map.of(),302);
                assertThat(get(buyer,"/",200).body()).doesNotContain(dismiss);
                assertThat(get(other,"/",200).body()).contains(dismiss);
                get(buyer,"/announcement/detail/"+notice,200);
            });
            stage("03-publish-rejects-invalid-building",()->{
                postForm(seller,"/product/create",productForm("INVALID_BUILDING",16),400);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products",Long.class)).isZero();
            });
            stage("04-publish-html-building-15",()->{
                postForm(seller,"/product/create",productForm("HTTP交接验收教材",15),302);
                product=jdbc.queryForObject("SELECT id FROM products WHERE seller_id=? AND title=?",Long.class,SELLER,"HTTP交接验收教材");
                assertThat(jdbc.queryForObject("SELECT building_number FROM products WHERE id=?",Integer.class,product)).isEqualTo(15);
                get(other,"/product/detail/"+product,404);
            });
            stage("05-admin-audit-and-public-projection",()->{
                postForm(admin,"/audit/"+product+"/approve",Map.of("note","独立HTTP验收"),302);
                var visible=data(get(other,"/api/public/products/"+product,200));
                assertThat(visible.path("building").asInt()).isEqualTo(15);
                assertThat(visible.has("sellerId")).isFalse();assertThat(visible.has("contact")).isFalse();
                assertThat(get(other,"/product/detail/"+product,200).body()).contains("15栋");
                get(other,"/admin/trade/products",403);
                postForm(other,"/product/"+product+"/report",Map.of("reason","独立HTTP举报验收","category","QUALITY"),302);
                String evidencePath="/audit/"+product+"?fromReport=true";
                assertThat(get(other,"/",200).body()).doesNotContain("/product/detail/"+product);
                assertThat(get(other,"/product/list",200).body()).doesNotContain("/product/detail/"+product);
                get(other,"/api/public/products/"+product,404);
                postJson(buyer,"/api/orders/create",Map.of("productId",product),404);
                get(other,evidencePath,403);
                assertThat(get(admin,"/admin/report/list",200).body()).contains(evidencePath,"独立HTTP举报验收");
                assertThat(get(admin,evidencePath,200).body()).contains("HTTP交接验收教材","独立HTTP全链路验收","返回举报受理");
                long reportId=jdbc.queryForObject("SELECT id FROM product_reports WHERE product_id=? AND target_type='PRODUCT'",Long.class,product);
                postForm(admin,"/admin/report/"+reportId+"/handle",Map.of("decision","DISMISSED","note","独立HTTP复核后驳回"),302);
                get(other,"/api/public/products/"+product,200);
            });
            stage("06-missing-csrf-cannot-purchase",()->{
                send(buyer,"POST","/product/"+product+"/purchase","application/x-www-form-urlencoded","",null,403);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders",Long.class)).isZero();
            });
            stage("07-real-html-purchase-and-ownership",()->{
                postForm(buyer,"/product/"+product+"/purchase",Map.of(),302);
                order=jdbc.queryForObject("SELECT id FROM orders WHERE product_id=?",Long.class,product);
                assertThat(orderData(buyer).path("status").asText()).isEqualTo("PENDING_CONFIRMATION");
                get(other,"/api/orders/"+order,403);
                get(other,"/order/"+order,403);
            });
            stage("08-seller-accepts-and-contact-is-private",()->{
                postForm(seller,"/order/"+order+"/accept",Map.of(),302);
                var response=get(buyer,"/api/orders/"+order+"/contact",200);
                assertThat(data(response).path("contact").asText()).isEqualTo("HTTP_SELLER_PRIVATE_CONTACT");
                assertThat(response.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
                get(other,"/api/orders/"+order+"/contact",403);
                assertThat(get(buyer,"/order/"+order,200).body()).contains("appointment-building","15栋");
            });
            stage("09-appointment-proposal-not-yet-effective",()->{
                LocalDate date=LocalDate.now(ZoneOffset.ofHours(8)).plusDays(3);
                String appointment="/order/"+order+"/appointment";
                postForm(seller,appointment,Map.of("areaId",AREA,"building",15,"meetingYear",date.getYear(),
                        "meetingMonth",2,"meetingDay",30,"meetingClock","18:00","reason","无效日期"),400);
                postForm(seller,appointment,Map.of("areaId",AREA,"building",15,"meetingYear",date.getYear(),
                        "meetingMonth",date.getMonthValue(),"meetingDay",date.getDayOfMonth(),"meetingClock","18:00","reason","约在15栋"),302);
                var detail=data(get(buyer,"/api/orders/"+order,200));
                assertThat(detail.path("order").path("meetingTime").isNull()).isTrue();
                assertThat(detail.path("pendingChange").path("proposedBuilding").asInt()).isEqualTo(15);
                long change=detail.path("pendingChange").path("requestId").asLong();
                postJson(seller,"/api/order-changes/"+change+"/accept",Map.of(),403);
                assertThat(get(buyer,"/order/"+order,200).body()).contains("卖家提出交接预约","18:00","日 18:00");
            });
            stage("10-other-party-accepts-appointment",()->{
                long change=data(get(buyer,"/api/orders/"+order,200)).path("pendingChange").path("requestId").asLong();
                postForm(buyer,"/order-changes/"+change+"/accept",Map.of(),302);
                var saved=orderData(buyer);assertThat(saved.path("meetingBuilding").asInt()).isEqualTo(15);
                meetingTime=saved.path("meetingTime").asText();assertThat(meetingTime).isNotBlank();
                assertThat(get(seller,"/order/"+order,200).body()).contains("买家同意预约");
            });
            stage("11-rejected-change-preserves-valid-appointment",()->{
                String future=LocalDateTime.now(ZoneOffset.ofHours(8)).plusDays(4).withNano(0).toString();
                postForm(buyer,"/order/"+order+"/appointment",Map.of("areaId",AREA,"building",1,"meetingTime",future,"reason","改到1栋"),302);
                var proposed=data(get(seller,"/api/orders/"+order,200));
                assertThat(proposed.path("order").path("meetingBuilding").asInt()).isEqualTo(15);
                postForm(seller,"/order-changes/"+proposed.path("pendingChange").path("requestId").asLong()+"/reject",Map.of(),302);
                assertThat(get(buyer,"/order/"+order,200).body()).contains("买家提出交接预约","卖家拒绝预约");
                assertThat(orderData(buyer).path("meetingTime").asText()).isEqualTo(meetingTime);
                assertThat(orderData(buyer).path("meetingBuilding").asInt()).isEqualTo(15);
                logCount=jdbc.queryForObject("SELECT COUNT(*) FROM order_action_logs WHERE order_id=?",Long.class,order);
            });
            stage("12-first-restart-invalidates-old-session",()->{
                restart();get(buyer,"/api/user/orders",401);
            });
            Actor seller2=login("seller"),buyer2=login("buyer"),admin2=login("admin"),other2=login("other");
            stage("13-appointment-and-history-persist",()->{
                var persisted=orderData(buyer2);
                assertThat(persisted.path("status").asText()).isEqualTo("WAITING_HANDOVER");
                assertThat(persisted.path("meetingBuilding").asInt()).isEqualTo(15);
                assertThat(persisted.path("meetingTime").asText()).isEqualTo(meetingTime);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_action_logs WHERE order_id=?",Long.class,order)).isEqualTo(logCount);
            });
            stage("14-complete-writes-sold-timestamp-and-closes-contact",()->{
                postForm(buyer2,"/order/"+order+"/complete",Map.of(),302);
                assertThat(orderData(buyer2).path("status").asText()).isEqualTo("COMPLETED");
                completedTime=orderData(buyer2).path("completedAt").asText();
                assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id=?",String.class,product)).isEqualTo("SOLD");
                soldTime=jdbc.queryForObject("SELECT CAST(sold_at AS CHAR) FROM products WHERE id=?",String.class,product);assertThat(soldTime).isNotBlank();
                get(buyer2,"/api/orders/"+order+"/contact",403);
                assertThat(get(buyer2,"/order/"+order,200).body()).doesNotContain("id=\"appointment-building\"");
            });
            stage("15-one-buyer-review-and-sent-received-pages",()->{
                postForm(buyer2,"/order/"+order+"/review",Map.of("score",1,"content",reviewBody()),302);
                review=jdbc.queryForObject("SELECT id FROM reviews WHERE order_id=?",Long.class,order);
                postJson(buyer2,"/api/orders/"+order+"/review",Map.of("score",5,"content","重复"),409);
                assertThat(data(get(buyer2,"/api/user/reviews",200)).path("total").asLong()).isEqualTo(1);
                assertThat(data(get(seller2,"/api/user/reviews/received",200)).path("items").get(0).path("content").asText()).isEqualTo(reviewBody());
                assertThat(get(seller2,"/user/reviews/received",200).body()).contains(reviewBody());
                assertThat(data(get(other2,"/api/user/reviews/received",200)).path("total").asLong()).isZero();
            });
            stage("16-seller-deletion-cannot-remove-negative-review",()->{
                postForm(seller2,"/product/"+product+"/delete",Map.of(),302);
                get(other2,"/product/detail/"+product,404);
                assertThat(data(get(other2,"/api/public/sellers/"+SELLER+"/reviews",200)).path("total").asLong()).isEqualTo(1);
                assertThat(get(other2,"/seller/"+SELLER+"/reviews",200).body()).contains(reviewBody(),"1.0");
                postJson(seller2,"/api/admin/reviews/"+review+"/hide",Map.of("reason","卖家自行隐藏"),403);
            });
            stage("17-admin-hides-review-and-retains-evidence",()->{
                postForm(admin2,"/admin/trade/reviews/"+review+"/hide",Map.of("reason","HTTP独立验收屏蔽"),302);
                assertThat(data(get(other2,"/api/public/sellers/"+SELLER+"/reviews",200)).path("total").asLong()).isZero();
                var received=get(seller2,"/api/user/reviews/received",200);
                assertThat(received.body()).doesNotContain(reviewBody(),"HTTP独立验收屏蔽");
                var row=data(received).path("items").get(0);assertThat(row.path("hidden").asBoolean()).isTrue();assertThat(row.path("content").isNull()).isTrue();
                assertThat(data(get(admin2,"/api/admin/reviews/"+review,200)).path("content").asText()).isEqualTo(reviewBody());
            });
            stage("18-second-product-and-pending-cancellation",()->{
                var created=data(postJson(seller2,"/api/products/create",productForm("HTTP关单验收商品",1),200));blockedProduct=created.path("productId").asLong();assertThat(blockedProduct).isPositive();
                postForm(admin2,"/audit/"+blockedProduct+"/approve",Map.of("note","验收"),302);
                blockedOrder=data(postJson(buyer2,"/api/orders/create",Map.of("productId",blockedProduct),200)).path("orderId").asLong();
                postForm(seller2,"/order/"+blockedOrder+"/accept",Map.of(),302);
                postForm(buyer2,"/order/"+blockedOrder+"/changes",Map.of("reason","待对方确认取消"),302);
                voidedChange=data(get(buyer2,"/api/orders/"+blockedOrder,200)).path("pendingChange").path("requestId").asLong();
                assertThat(voidedChange).isPositive();
            });
            stage("19-admin-list-and-force-close-are-real",()->{
                String listing=get(admin2,"/admin/trade/products?productId="+blockedProduct,200).body();assertThat(listing).contains("HTTP关单验收商品");
                postJson(admin2,"/api/admin/products/"+blockedProduct+"/force-off-shelf",Map.of("reason","HTTP独立验收关单"),200);
                assertThat(data(get(buyer2,"/api/orders/"+blockedOrder,200)).path("order").path("status").asText()).isEqualTo("ADMIN_CLOSED");
                assertThat(jdbc.queryForObject("SELECT status FROM order_change_requests WHERE id=?",String.class,voidedChange)).isEqualTo("VOIDED");
                get(buyer2,"/api/orders/"+blockedOrder+"/contact",403);
                postJson(buyer2,"/api/orders/"+blockedOrder+"/complete",Map.of(),409);
                postJson(seller2,"/api/order-changes/"+voidedChange+"/accept",Map.of(),409);
            });
            stage("20-second-restart-terminal-history-persists",()->{
                restart();
                Actor buyer3=login("buyer"),seller3=login("seller"),admin3=login("admin");
                assertThat(orderData(buyer3).path("completedAt").asText()).isEqualTo(completedTime);
                assertThat(jdbc.queryForObject("SELECT CAST(sold_at AS CHAR) FROM products WHERE id=?",String.class,product)).isEqualTo(soldTime);
                assertThat(orderData(buyer3).path("status").asText()).isEqualTo("COMPLETED");
                assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM products WHERE id=?",Boolean.class,product)).isTrue();
                assertThat(data(get(seller3,"/api/user/reviews/received",200)).path("items").get(0).path("hidden").asBoolean()).isTrue();
                assertThat(data(get(admin3,"/api/admin/reviews/"+review,200)).path("content").asText()).isEqualTo(reviewBody());
                assertThat(data(get(buyer3,"/api/orders/"+blockedOrder,200)).path("order").path("status").asText()).isEqualTo("ADMIN_CLOSED");
                assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id=?",String.class,blockedProduct)).isEqualTo("BLOCKED");
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM trade_moderation_logs",Long.class)).isEqualTo(2);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success=TRUE",Long.class)).isEqualTo(19);
                assertThat(get(buyer3,"/",200).body()).doesNotContain("/announcement/"+notice+"/dismiss");
                assertThat(get(seller3,"/",200).body()).contains("/announcement/"+notice+"/dismiss");
            });
            success=true;
        } catch(Exception|AssertionError failure) {
            primaryFailure=failure;throw failure;
        } finally {
            try {if(ownsFixture) {cleanup();cleanupCompleted=true;}}
            catch(Exception|AssertionError failure) {
                success=false;
                if(primaryFailure!=null) primaryFailure.addSuppressed(failure);else throw failure;
            }
            finally {
                for(var client:clients) client.close();
                if(app!=null) app.close();
                var directory=reportDirectory();Files.createDirectories(directory);
                var report=new LinkedHashMap<String,Object>();report.put("checkedAt",OffsetDateTime.now(ZoneOffset.ofHours(8)).toString());
                report.put("result",success?"PASS":"FAIL");report.put("java",System.getProperty("java.version"));
                report.put("os",System.getProperty("os.name"));report.put("database",TradeHttpDatabaseGuard.SCHEMA);
                report.put("mysqlVersion",mysqlVersion);report.put("fixtureCleanup",ownsFixture?cleanupCompleted:null);
                report.put("databaseRestarts",databaseRestarts());report.put("databaseProcessIds",databaseProcessIds());
                report.put("applicationStarts",starts);report.put("applicationRestarts",Math.max(0,starts-1));
                report.put("stages",stages);report.put("scope","Real local HTTP, MySQL, two application restarts; SQL only for fixture setup, assertions and cleanup");
                report.put("pending",List.of("Windows/manual browser rendering","real phone camera","three independent member machines","shared deployment and signoff"));
                json.writerWithDefaultPrettyPrinter().writeValue(directory.resolve("result.json").toFile(),report);
            }
        }
    }

    void stage(String name,Checked check) throws Exception {
        try {check.run();stages.add(Map.of("stage",name,"result","PASS"));System.out.println("HTTP_STAGE_PASS "+name);}
        catch(Exception|AssertionError failure) {stages.add(Map.of("stage",name,"result","FAIL"));throw failure;}
    }
    String databaseUrl() {
        int databasePort=Integer.parseInt(System.getenv().getOrDefault("B_HTTP_DB_PORT","3306"));
        String url="jdbc:mysql://127.0.0.1:"+databasePort+"/"+TradeHttpDatabaseGuard.SCHEMA+"?connectionTimeZone=Asia/Shanghai";
        TradeHttpDatabaseGuard.validate(url,url);return url;
    }
    void open() {
        var application=new SpringApplication(CampusMarketApplication.class);
        application.addInitializers(new TradeHttpConnectionSettings(username,password),new TradeHttpDatabaseGuard());
        configureApplication(application);
        app=application.run("--spring.profiles.active=mysql","--server.address=127.0.0.1","--server.port=0",
            "--spring.datasource.url="+databaseUrl(),"--spring.flyway.url="+databaseUrl(),"--spring.sql.init.mode=never",
            "--spring.flyway.enabled=true","--market.preview-seed=false","--market.product-images.cleanup-enabled=false",
            "--server.servlet.session.cookie.secure=false","--spring.main.banner-mode=off");
        port=((WebServerApplicationContext)app).getWebServer().getPort();jdbc=app.getBean(JdbcTemplate.class);starts++;
        mysqlVersion=jdbc.queryForObject("SELECT VERSION()",String.class);
    }
    void restart() throws Exception {app.close();app=null;open();}
    void configureApplication(SpringApplication application) {}
    String reviewBody() {return NEGATIVE;}
    Path reportDirectory() {return Path.of("target","trade-http-acceptance");}
    int databaseRestarts() {return 0;}
    List<Long> databaseProcessIds() {return List.of();}
    void seedActors() {
        String hash=new BCryptPasswordEncoder().encode(loginPassword);
        jdbc.update("INSERT INTO meeting_areas(id,name) VALUES(?, 'HTTP独立验收区域')",AREA);
        String[] actors={"seller","buyer","other","admin"};
        for(int i=0;i<actors.length;i++) jdbc.update("INSERT INTO users(id,account,password_hash,nickname,role,contact) VALUES(?,?,?,?,?,?)",
            SELLER+i,"http_"+actors[i],hash,"HTTP验收"+actors[i],i==3?"ADMIN":"USER",i==0?"HTTP_SELLER_PRIVATE_CONTACT":"HTTP_BUYER_PRIVATE_CONTACT");
    }
    Map<String,Object> productForm(String title,int building) {
        return Map.of("title",title,"categoryId",1,"areaId",AREA,"building",building,"price","42.50","conditionText","九成新","description","独立HTTP全链路验收，不是业务样本");
    }
    Actor login(String account) throws Exception {
        var client=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL))
            .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(5)).build();clients.add(client);
        Actor anonymous=new Actor(client,null);String token=token(get(anonymous,"/login",200).body());
        postForm(new Actor(client,token),"/auth/login",Map.of("account","http_"+account,"password",loginPassword),302);
        return new Actor(client,token(get(anonymous,"/user/center",200).body()));
    }
    String token(String html) {var match=TOKEN.matcher(html);assertThat(match.find()).as("real HTML CSRF token").isTrue();return match.group(1);}
    HttpResponse<String> get(Actor actor,String route,int expected) throws Exception {return send(actor,"GET",route,null,null,null,expected);}
    HttpResponse<String> postForm(Actor actor,String route,Map<String,?> fields,int expected) throws Exception {
        var parameters=new LinkedHashMap<String,Object>(fields);parameters.put("_csrf",actor.token());
        String body=parameters.entrySet().stream().map(e->encode(e.getKey())+"="+encode(String.valueOf(e.getValue()))).collect(java.util.stream.Collectors.joining("&"));
        return send(actor,"POST",route,"application/x-www-form-urlencoded",body,null,expected);
    }
    HttpResponse<String> postJson(Actor actor,String route,Map<String,?> fields,int expected) throws Exception {
        return send(actor,"POST",route,"application/json",json.writeValueAsString(fields),actor.token(),expected);
    }
    HttpResponse<String> send(Actor actor,String method,String route,String type,String body,String csrf,int expected) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+route)).timeout(Duration.ofSeconds(10));
        if(type!=null) request.header("Content-Type",type);if(csrf!=null) request.header("X-CSRF-TOKEN",csrf);
        if(method.equals("GET")) request.GET();else request.POST(HttpRequest.BodyPublishers.ofString(body));
        var response=actor.client().send(request.build(),HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).as("%s %s",method,route).isEqualTo(expected);
        if(expected==302) {
            var destination=URI.create("http://127.0.0.1:"+port).resolve(response.headers().firstValue("Location").orElseThrow());
            assertThat(destination.getHost()).isEqualTo("127.0.0.1");assertThat(destination.getPort()).isEqualTo(port);
            assertThat(destination.getPath()).doesNotStartWith("/login");
        }
        return response;
    }
    JsonNode data(HttpResponse<String> response) throws Exception {
        var root=json.readTree(response.body());assertThat(root.path("code").asInt(-1)).isZero();return root.path("data");
    }
    JsonNode orderData(Actor actor) throws Exception {return data(get(actor,"/api/orders/"+order,200)).path("order");}
    String encode(String value) {return URLEncoder.encode(value,StandardCharsets.UTF_8);}
    void cleanup() {
        // Only fixture-owned identities; no schema DROP, TRUNCATE, or cleanup against a member database.
        var cleanup=new JdbcTemplate(new DriverManagerDataSource(databaseUrl(),username,password));
        cleanup.update("DELETE FROM announcements WHERE id=? AND title=?",notice,"HTTP公告弹窗验收");
        cleanup.update("DELETE FROM trade_moderation_logs WHERE actor_id=?",ADMIN);
        cleanup.update("DELETE FROM product_reports WHERE reporter_id BETWEEN ? AND ?",SELLER,ADMIN);
        cleanup.update("DELETE FROM reviews WHERE author_id=?",BUYER);
        cleanup.update("DELETE c FROM order_change_requests c JOIN orders o ON o.id=c.order_id WHERE o.seller_id=?",SELLER);
        cleanup.update("DELETE l FROM order_action_logs l JOIN orders o ON o.id=l.order_id WHERE o.seller_id=?",SELLER);
        cleanup.update("UPDATE products SET current_order_id=NULL WHERE seller_id=?",SELLER);
        cleanup.update("DELETE FROM orders WHERE seller_id=?",SELLER);
        cleanup.update("DELETE FROM product_image_uploads WHERE owner_id=?",SELLER);
        cleanup.update("DELETE FROM products WHERE seller_id=?",SELLER);
        cleanup.update("DELETE FROM users WHERE id BETWEEN ? AND ?",SELLER,ADMIN);
        cleanup.update("DELETE FROM meeting_areas WHERE id=?",AREA);
        assertThat(cleanup.queryForObject("SELECT COUNT(*) FROM products",Long.class)).isZero();
        assertThat(cleanup.queryForObject("SELECT COUNT(*) FROM users",Long.class)).isZero();
    }
}
