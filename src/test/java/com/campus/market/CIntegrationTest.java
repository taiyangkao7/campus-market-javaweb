package com.campus.market;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.campus.market.module.statistics.repository.StatisticsChartRepository;
import com.campus.market.module.statistics.service.AdminStatisticsService;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import com.campus.market.common.auth.*;
import com.campus.market.common.status.Role;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.audit.service.ProductAuditService;
import com.campus.market.module.product.service.ProductService;
import com.campus.market.module.product.image.ProductImageService;
import com.campus.market.module.product.dto.ProductForm;
import com.campus.market.module.user.service.AdminUserService;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:c_integration_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","market.preview-seed=false","market.product-images.cleanup-enabled=false","market.product-images.directory=target/c-integration-uploads"})
@ActiveProfiles("preview")
@AutoConfigureMockMvc
class CIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminStatisticsService statistics;
    @Autowired StatisticsChartRepository repository;
    @Autowired PlatformTransactionManager transactions;
    @Autowired MockMvc mvc;
    @Autowired ProductService products;
    @Autowired ProductImageService images;
    @Autowired ProductAuditService audits;
    @Autowired AdminUserService users;

    @BeforeEach void seed() {
        jdbc.update("DELETE FROM product_image_uploads");
        jdbc.update("DELETE FROM product_messages");
        jdbc.update("DELETE FROM favorites");
        jdbc.update("DELETE FROM statistics_reset");
        jdbc.update("DELETE FROM announcements");
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname,role,enabled) VALUES(1,'reviewadmin','TEST_ONLY','reviewadmin','ADMIN',TRUE),(2,'reviewseller','TEST_ONLY','reviewseller','USER',TRUE)");
    }
    void product(long id, boolean old) {
        LocalDateTime created=old ? LocalDateTime.now().minusDays(2) : LocalDateTime.now();
        jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status,created_at) VALUES(?,2,'review product',1,1,10,'review fixture','APPROVED','ON_SALE',?)",id,Timestamp.valueOf(created));
    }
    void resetBeforeNow() {
        jdbc.update("INSERT INTO statistics_reset(reset_at,reset_by) VALUES(?,1)",Timestamp.valueOf(LocalDateTime.now().minusMinutes(1)));
    }
    @Test void originalTwoHundredPercentReproductionNowReturnsOneHundred() {
        product(801,true); resetBeforeNow(); product(802,false);
        repository.markSold(801); repository.markSold(802);
        var totals=statistics.chart(7).totals();
        assertThat(totals.productTotal()).isEqualTo(1);
        assertThat(totals.soldProducts()).isEqualTo(2);
        assertThat(totals.soldRate()).isEqualByComparingTo("100.0");
    }
    @Test void oldProductsAloneCanHaveAOneHundredPercentRate() {
        product(801,true); product(802,true); resetBeforeNow();
        repository.markSold(801); repository.markSold(802);
        var totals=statistics.chart(7).totals();
        assertThat(totals.productTotal()).isZero();
        assertThat(totals.soldProducts()).isEqualTo(2);
        assertThat(totals.soldRate()).isEqualByComparingTo("100.0");
    }
    @Test void unsoldNewProductsRemainInTheRateDenominator() {
        product(801,true); product(802,true); resetBeforeNow(); product(803,false);
        repository.markSold(801); repository.markSold(802);
        assertThat(statistics.chart(7).totals().soldRate()).isEqualByComparingTo("66.7");
    }
    @Test void actualMarkSoldCountsAnOldProductOnItsSaleDate() {
        product(801,true); resetBeforeNow();
        assertThat(repository.markSold(801)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id=801",String.class)).isEqualTo("SOLD");
        assertThat(jdbc.queryForObject("SELECT sold_at FROM products WHERE id=801",Timestamp.class)).isNotNull();
        assertThat(repository.soldCountOn(LocalDate.now())).isEqualTo(1);
        assertThat(repository.soldCountOn(LocalDate.now().minusDays(2))).isZero();
        assertThat(statistics.chart(7).dailyShopAndSold().getLast().sold()).isEqualTo(1);
    }
    @Test void repeatedMarkSoldPreservesTheFirstTimestampAndDoesNotUndoReset() {
        product(801,true);
        Timestamp first=Timestamp.valueOf(LocalDateTime.now().minusDays(1));
        jdbc.update("UPDATE products SET trade_status='SOLD',sold_at=? WHERE id=801",first);
        Timestamp stored=jdbc.queryForObject("SELECT sold_at FROM products WHERE id=801",Timestamp.class);
        resetBeforeNow(); repository.markSold(801);
        assertThat(jdbc.queryForObject("SELECT sold_at FROM products WHERE id=801",Timestamp.class)).isEqualTo(stored);
        assertThat(statistics.chart(7).totals().soldProducts()).isZero();
    }
    @Test void excludedSalesStayOutOfBothRateAndDailySeries() {
        product(801,true); resetBeforeNow(); product(802,false);
        jdbc.update("UPDATE products SET excluded_from_stats=TRUE WHERE id=801");
        repository.markSold(801); repository.markSold(802);
        var chart=statistics.chart(7);
        assertThat(chart.totals().soldProducts()).isEqualTo(1);
        assertThat(chart.totals().soldRate()).isEqualByComparingTo("100.0");
        assertThat(chart.dailyShopAndSold().getLast().sold()).isEqualTo(1);
    }
    @Test void markSoldParticipatesInTheCallingTransactionRollback() {
        product(801,true);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            repository.markSold(801);
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id=801",String.class)).isEqualTo("ON_SALE");
        assertThat(jdbc.queryForObject("SELECT sold_at FROM products WHERE id=801",Timestamp.class)).isNull();
    }
    @Test void legacyNullSaleTimestampUsesTheDocumentedCreationDateFallback() {
        product(801,true); resetBeforeNow();
        jdbc.update("UPDATE products SET trade_status='SOLD' WHERE id=801");
        assertThat(statistics.chart(7).totals().soldProducts()).isZero();
        jdbc.update("DELETE FROM statistics_reset");
        assertThat(repository.soldCountOn(LocalDate.now().minusDays(2))).isEqualTo(1);
    }

    void nextSecondWindow() throws InterruptedException {
        long deadline=System.nanoTime()+2_000_000_000L;
        while(System.currentTimeMillis()%1000>100 && System.nanoTime()<deadline) Thread.sleep(5);
    }
    @Test void postResetSaleWithinTheSameSecondIsCounted() throws Exception {
        product(801,true);
        for(int attempt=0;attempt<3;attempt++) {
            jdbc.update("DELETE FROM statistics_reset");
            jdbc.update("UPDATE products SET trade_status='ON_SALE',sold_at=NULL WHERE id=801");
            nextSecondWindow(); statistics.reset(1L); Thread.sleep(2);
            new TransactionTemplate(transactions).executeWithoutResult(status->repository.markSold(801));
            var reset=repository.lastResetAt();
            var sold=jdbc.queryForObject("SELECT sold_at FROM products WHERE id=801",Timestamp.class);
            if(reset.toInstant().getEpochSecond()==sold.toInstant().getEpochSecond()) {
                assertThat(sold).isAfter(reset);
                assertThat(statistics.chart(7).totals().soldProducts()).isEqualTo(1);
                return;
            }
        }
        throw new IllegalStateException("Could not arrange same-second fixture");
    }
    @Test void preResetSaleWithinTheSameSecondStaysExcluded() throws Exception {
        product(801,true); nextSecondWindow(); repository.markSold(801); Thread.sleep(2); statistics.reset(1L);
        assertThat(statistics.chart(7).totals().soldProducts()).isZero();
    }
    @Test void newProductImmediatelyAfterResetUsesMicrosecondCreationTime() throws Exception {
        nextSecondWindow(); statistics.reset(1L); Thread.sleep(2);
        jdbc.update("INSERT INTO products(id,seller_id,title,category_id,area_id,price,description) VALUES(801,2,'new after reset',1,1,10,'new')");
        var created=jdbc.queryForObject("SELECT created_at FROM products WHERE id=801",Timestamp.class);
        assertThat(created).as("created_at=%s reset_at=%s",created,repository.lastResetAt()).isAfter(repository.lastResetAt());
        assertThat(statistics.chart(7).totals().productTotal()).isEqualTo(1);
    }
    MockHttpSession session(SessionUser actor) {
        var session=new MockHttpSession(); session.setAttribute(SessionKeys.CURRENT_USER,actor); return session;
    }
    @Test void publishedGalleryCanBeReviewedAndThenBrowsedWithoutLeakingPendingImages() throws Exception {
        var seller=new SessionUser(2,"reviewseller",Role.USER);
        var administrator=new SessionUser(1,"reviewadmin",Role.ADMIN);
        var bytes=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(12,18,java.awt.image.BufferedImage.TYPE_INT_RGB),"png",bytes);
        var first=images.upload(seller,new MockMultipartFile("file","first.png","image/png",bytes.toByteArray())).imagePath();
        var second=images.upload(seller,new MockMultipartFile("file","second.png","image/png",bytes.toByteArray())).imagePath();
        var form=new ProductForm(); form.setTitle("publish audit browse"); form.setCategoryId(1L); form.setAreaId(1L);
        form.setPrice(new BigDecimal("12.00")); form.setConditionText("good");form.setDescription("two real images");
        form.setImagePaths(java.util.List.of(first,second)); long id=products.create(seller,form).productId();
        mvc.perform(get("/product/detail/"+id)).andExpect(status().isNotFound());
        mvc.perform(get(first)).andExpect(status().isNotFound());
        mvc.perform(get("/audit/"+id).session(session(administrator))).andExpect(status().isOk())
            .andExpect(content().string(containsString(first))).andExpect(content().string(containsString(second)));
        assertThatThrownBy(()->audits.decide(id,true,2,null)).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.error()).isEqualTo(ErrorCode.FORBIDDEN));
        audits.decide(id,true,1,null);
        mvc.perform(get("/product/detail/"+id)).andExpect(status().isOk()).andExpect(content().string(containsString("publish audit browse")));
        mvc.perform(get("/api/public/products/"+id+"/images")).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2));
        assertThatThrownBy(()->audits.decide(id,false,1,"late rejection")).isInstanceOf(BusinessException.class);
    }
    @Test void disablingAndReenablingAUserDoesNotRestoreTheOldSession() throws Exception {
        var old=session(new SessionUser(2,"reviewseller",Role.USER));
        users.disable(2,1); users.enable(2);
        mvc.perform(get("/user/products").session(old)).andExpect(status().is3xxRedirection());
        long version=jdbc.queryForObject("SELECT credential_version FROM users WHERE id=2",Long.class);
        mvc.perform(get("/user/products").session(session(new SessionUser(2,"reviewseller",Role.USER,version)))).andExpect(status().isOk());
    }
}
