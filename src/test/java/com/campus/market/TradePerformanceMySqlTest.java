package com.campus.market;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.status.Role;
import com.campus.market.module.trade.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.*;
import static org.assertj.core.api.Assertions.*;

/** Opt-in real HTTP + MySQL closed-loop sample. No browser rendering or write throughput claims. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "server.address=127.0.0.1",
    "spring.datasource.url=jdbc:mysql://127.0.0.1:${B_PERF_DB_PORT:3306}/campus_market_b_performance_test?connectionTimeZone=Asia/Shanghai",
    "spring.flyway.enabled=true", "spring.sql.init.mode=never", "market.preview-seed=false",
    "market.product-images.cleanup-enabled=false", "server.servlet.session.cookie.secure=false"})
@ActiveProfiles("mysql")
@ContextConfiguration(initializers=PerformanceDatabaseGuard.class)
@EnabledIfSystemProperty(named="b.performance.mysql",matches="true")
class TradePerformanceMySqlTest {
    static final int USERS=10, ROUNDS=20, WARMUP=3;
    static final long FIRST_USER=980001, FIRST_PRODUCT=980100, AREA=980099;
    static final Pattern CSRF=Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");
    @Autowired JdbcTemplate jdbc;
    @Autowired TradeStateService trades;
    @Autowired ReviewService reviews;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;
    record Endpoint(String name,String route,String marker,Long total,boolean privatePage) {}
    record Sample(String endpoint,int worker,int round,double ms,int status,long bytes,boolean valid) {}
    record Outcome(boolean valid,int status,long bytes,double ms) {}

    @Test @Timeout(value=3,unit=TimeUnit.MINUTES)
    void measuresTenSessionsAgainstOneHundredProducts() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("campus_market_b_performance_test");
        // Refuse to seed or clean an existing business dataset, even inside the designated test schema.
        for (String table:List.of("users","products","orders","reviews"))
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Long.class)).as("empty test table %s",table).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM meeting_areas WHERE id=?",Long.class,AREA)).isZero();
        String password=UUID.randomUUID().toString(); // never written to reports
        boolean seeded=false;
        var clients=new ArrayList<HttpClient>();
        try {
            seeded=true;
            seed(password);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products",Long.class)).isEqualTo(100);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE status='COMPLETED'",Long.class)).isEqualTo(20);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reviews",Long.class)).isEqualTo(20);
            for(int worker=0;worker<USERS;worker++) clients.add(login(worker,password));
            for(int worker=0;worker<USERS;worker++)
                for(int n=0;n<WARMUP;n++) for(var endpoint:endpoints(worker))
                    assertThat(request(clients.get(worker),endpoint).valid()).as("warmup %s",endpoint.name()).isTrue();

            var samples=new ConcurrentLinkedQueue<Sample>();
            var ready=new CountDownLatch(USERS);var start=new CountDownLatch(1);
            var inFlight=new AtomicInteger();var peak=new AtomicInteger();
            double elapsed;
            try(var pool=Executors.newFixedThreadPool(USERS)) {
                var jobs=new ArrayList<Future<?>>();
                for(int u=0;u<USERS;u++) {
                    final int worker=u;
                    jobs.add(pool.submit(()->{
                        ready.countDown();
                        try {
                            if(!start.await(15,TimeUnit.SECONDS)) throw new IllegalStateException("start barrier timeout");
                            var routes=endpoints(worker);
                            for(int round=0;round<ROUNDS;round++) for(int index=0;index<routes.size();index++) {
                                var endpoint=routes.get((index+worker)%routes.size());
                                peak.accumulateAndGet(inFlight.incrementAndGet(),Math::max);
                                long before=System.nanoTime();
                                try {
                                    var response=request(clients.get(worker),endpoint);
                                    samples.add(new Sample(endpoint.name(),worker,round,response.ms(),
                                        response.status(),response.bytes(),response.valid()));
                                } catch(Exception failure) {
                                    // Do not record exception text: HTTP clients can include secrets or cookies.
                                    samples.add(new Sample(endpoint.name(),worker,round,(System.nanoTime()-before)/1_000_000.0,0,0,false));
                                } finally {inFlight.decrementAndGet();}
                            }
                        } catch(InterruptedException failure) {Thread.currentThread().interrupt();throw new IllegalStateException(failure);}
                    }));
                }
                assertThat(ready.await(15,TimeUnit.SECONDS)).isTrue();
                long before=System.nanoTime();start.countDown();
                for(var job:jobs) job.get(120,TimeUnit.SECONDS);
                elapsed=(System.nanoTime()-before)/1_000_000_000.0;
            }
            writeReport(samples,elapsed,peak.get());
            assertThat(samples).hasSize(USERS*ROUNDS*endpoints(0).size());
            assertThat(samples.stream().filter(s->!s.valid()).count()).as("invalid status, payload or cache policy").isZero();
            assertThat(peak.get()).isEqualTo(10);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products",Long.class)).isEqualTo(100);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders",Long.class)).isEqualTo(20);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reviews",Long.class)).isEqualTo(20);
            // Timing is reported, not asserted: machine load must not make ordinary builds flaky.
        } finally {
            for(var client:clients) client.close();
            if(seeded) cleanup();
        }
    }

    List<Endpoint> endpoints(int worker) {
        long seller=FIRST_USER+worker,product=FIRST_PRODUCT+worker*10;
        return List.of(
            new Endpoint("catalog-html","/product/list","性能商品",null,false),
            new Endpoint("product-html","/product/detail/"+product,"性能商品",null,true),
            new Endpoint("seller-reviews-html","/seller/"+seller+"/reviews","性能评价",null,false),
            new Endpoint("orders-html","/user/orders","性能商品",null,true),
            new Endpoint("received-html","/user/reviews/received","我收到的",null,true),
            new Endpoint("orders-api","/api/user/orders",null,4L,true),
            new Endpoint("received-api","/api/user/reviews/received",null,2L,true));
    }
    Outcome request(HttpClient client,Endpoint endpoint) throws Exception {
        long before=System.nanoTime();
        var response=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+endpoint.route()))
            .timeout(Duration.ofSeconds(10)).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
        double ms=(System.nanoTime()-before)/1_000_000.0;
        String body=new String(response.body(),StandardCharsets.UTF_8);
        boolean valid=response.statusCode()==200;
        if(endpoint.total()!=null) {
            var root=json.readTree(body);
            valid &= root.path("code").asInt(-1)==0 && root.path("data").path("total").asLong(-1)==endpoint.total();
        } else valid &= body.contains(endpoint.marker());
        if(endpoint.privatePage()) valid &= response.headers().firstValue("Cache-Control").orElse("").contains("no-store");
        return new Outcome(valid,response.statusCode(),response.body().length,ms);
    }
    HttpClient login(int worker,String password) throws Exception {
        var client=HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL))
            .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1).build();
        try {
            var page=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/login")).GET().build(),HttpResponse.BodyHandlers.ofString());
            var token=CSRF.matcher(page.body());assertThat(token.find()).as("real login CSRF").isTrue();
            String form="account=perf_actor_"+worker+"&password="+URLEncoder.encode(password,StandardCharsets.UTF_8)+
                "&_csrf="+URLEncoder.encode(token.group(1),StandardCharsets.UTF_8);
            var response=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/auth/login"))
                .header("Content-Type","application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build(),HttpResponse.BodyHandlers.discarding());
            assertThat(response.statusCode()).isEqualTo(302);
            var location=URI.create("http://127.0.0.1:"+port).resolve(response.headers().firstValue("Location").orElseThrow());
            assertThat(location.getHost()).isEqualTo("127.0.0.1");assertThat(location.getPort()).isEqualTo(port);
            assertThat(location.getPath()).isEqualTo("/user/center");
            return client;
        } catch(Exception|AssertionError failure) {client.close();throw failure;}
    }
    void seed(String password) {
        String hash=new BCryptPasswordEncoder().encode(password);
        jdbc.update("INSERT INTO meeting_areas(id,name) VALUES(?, '性能样本区域')",AREA);
        for(int u=0;u<USERS;u++) {
            jdbc.update("INSERT INTO users(id,account,password_hash,nickname,role) VALUES(?,?,?,?,'USER')",
                FIRST_USER+u,"perf_actor_"+u,hash,"性能同学"+u);
            for(int p=0;p<10;p++) jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,building_number,price,description,audit_status,trade_status) VALUES(?,?,?,1,?,?,12.50,'独立性能合成样本','APPROVED','ON_SALE')",
                FIRST_PRODUCT+u*10+p,FIRST_USER+u,"性能商品"+u+"_"+p,AREA,p+1);
        }
        for(int u=0;u<USERS;u++) for(int p=8;p<10;p++) {
            var seller=new SessionUser(FIRST_USER+u,"性能同学"+u,Role.USER);
            var buyer=new SessionUser(FIRST_USER+(u+1)%USERS,"性能买家",Role.USER);
            long order=trades.createOrder(buyer,FIRST_PRODUCT+u*10+p).orderId();
            trades.acceptOrder(seller,order);trades.completeOrder(buyer,order);reviews.create(buyer,order,5,"性能评价"+u+"_"+p);
        }
    }
    void cleanup() {
        // All fixture rows belong to a schema checked empty above. Do not DROP schema or touch business data.
        jdbc.update("DELETE FROM reviews WHERE author_id BETWEEN ? AND ?",FIRST_USER,FIRST_USER+USERS-1);
        jdbc.update("DELETE l FROM order_action_logs l JOIN orders o ON o.id=l.order_id WHERE o.product_id BETWEEN ? AND ?",FIRST_PRODUCT,FIRST_PRODUCT+99);
        jdbc.update("UPDATE products SET current_order_id=NULL WHERE id BETWEEN ? AND ?",FIRST_PRODUCT,FIRST_PRODUCT+99);
        jdbc.update("DELETE FROM orders WHERE product_id BETWEEN ? AND ?",FIRST_PRODUCT,FIRST_PRODUCT+99);
        jdbc.update("DELETE FROM products WHERE id BETWEEN ? AND ?",FIRST_PRODUCT,FIRST_PRODUCT+99);
        jdbc.update("DELETE FROM users WHERE id BETWEEN ? AND ?",FIRST_USER,FIRST_USER+USERS-1);
        jdbc.update("DELETE FROM meeting_areas WHERE id=?",AREA);
    }
    void writeReport(Collection<Sample> samples,double elapsed,int peak) throws Exception {
        var report=new LinkedHashMap<String,Object>();
        report.put("measuredAt",OffsetDateTime.now(ZoneOffset.ofHours(8)).toString());
        report.put("kind","real HTTP, ten authenticated sessions, closed-loop read workload");
        report.put("database",jdbc.queryForObject("SELECT VERSION()",String.class));
        report.put("java",System.getProperty("java.version"));report.put("os",System.getProperty("os.name"));
        report.put("availableProcessors",Runtime.getRuntime().availableProcessors());
        report.put("products",100);report.put("onSale",80);report.put("completedOrders",20);report.put("reviews",20);
        report.put("users",USERS);report.put("peakInFlight",peak);report.put("roundsPerUser",ROUNDS);
        report.put("warmupRequestsExcluded",USERS*WARMUP*endpoints(0).size());
        report.put("measuredRequests",samples.size());report.put("failures",samples.stream().filter(s->!s.valid()).count());
        report.put("elapsedSeconds",elapsed);report.put("requestsPerSecond",samples.size()/elapsed);
        var groups=new ArrayList<Map<String,Object>>();
        for(var endpoint:endpoints(0)) {
            var rows=samples.stream().filter(s->s.endpoint().equals(endpoint.name())).toList();
            var times=rows.stream().mapToDouble(Sample::ms).sorted().toArray();
            var group=new LinkedHashMap<String,Object>();group.put("endpoint",endpoint.name());group.put("requests",rows.size());
            group.put("failures",rows.stream().filter(s->!s.valid()).count());
            group.put("p50Ms",percentile(times,.5));group.put("p95Ms",percentile(times,.95));group.put("p99Ms",percentile(times,.99));
            group.put("maxMs",times[times.length-1]);group.put("meanMs",Arrays.stream(times).average().orElseThrow());groups.add(group);
        }
        report.put("endpoints",groups);report.put("samples",samples);
        report.put("limitations",List.of("loopback isolated Linux/MySQL sample, not Windows or shared site",
            "HTTP response bytes only; no browser rendering, images or internet latency",
            "read workload only; login, seeding and warmup excluded; no write throughput claim",
            "no timing pass/fail threshold; report observed values only"));
        var directory=Path.of("target","performance");Files.createDirectories(directory);
        json.writerWithDefaultPrettyPrinter().writeValue(directory.resolve("trade-performance.json").toFile(),report);
        System.out.println("PERFORMANCE_SAMPLE requests="+samples.size()+" failures="+report.get("failures")+" peak="+peak);
    }
    static double percentile(double[] sorted,double p) {return sorted[Math.max(0,(int)Math.ceil(p*sorted.length)-1)];}
}
