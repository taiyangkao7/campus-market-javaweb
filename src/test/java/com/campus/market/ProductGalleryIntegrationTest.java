package com.campus.market;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.mockito.Mockito.*;
import com.campus.market.module.trade.service.TradeStateService;
import com.campus.market.common.status.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.campus.market.common.auth.*;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.Role;
import com.campus.market.module.product.dto.ProductForm;
import com.campus.market.module.product.service.ProductService;
import com.campus.market.module.product.image.*;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:b2_gallery_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@AutoConfigureMockMvc @ActiveProfiles("preview")
class ProductGalleryIntegrationTest {
    static final Path ROOT = tempDirectory();
    static final SessionUser SELLER = new SessionUser(830001, "图片卖家", Role.USER);
    static final SessionUser OTHER = new SessionUser(830002, "另一用户", Role.USER);
    static final SessionUser ADMIN = new SessionUser(830003, "审核管理员", Role.ADMIN);

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("market.product-images.directory", ROOT::toString);
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ProductService products;
    @Autowired
    ProductImageService images;
    @Autowired
    PlatformTransactionManager transactions;

    @Autowired TradeStateService states;
    @MockitoSpyBean ProductImageRepository imageRepository;

    @BeforeEach
    void fixtures() throws Exception {
        clean();
        jdbc.update("""
            INSERT INTO users(id,account,password_hash,nickname,role) VALUES
            (830001,'image_seller','TEST_ONLY','图片卖家','USER'),
            (830002,'image_other','TEST_ONLY','另一用户','USER'),
            (830003,'image_admin','TEST_ONLY','审核管理员','ADMIN')
            """);
        jdbc.update("UPDATE categories SET enabled=TRUE WHERE id=1");
        jdbc.update("UPDATE meeting_areas SET enabled=TRUE WHERE id=1");
        try (var files = Files.list(ROOT)) {
            for (var path : files.toList()) Files.deleteIfExists(path);
        }
    }

    @AfterAll
    static void removeTemporaryFiles() throws Exception {
        try (var paths = Files.walk(ROOT)) {
            for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }


    @AfterEach void clean() {
        reset(imageRepository);
        jdbc.update("UPDATE products SET current_order_id=NULL WHERE seller_id=830001");
        for(String table:List.of("reviews","order_change_requests","order_action_logs"))
            jdbc.update("DELETE FROM "+table+" WHERE order_id IN (SELECT id FROM orders WHERE seller_id=830001)");
        jdbc.update("DELETE FROM orders WHERE seller_id=830001");
        jdbc.update("DELETE FROM favorites WHERE product_id IN (SELECT id FROM products WHERE seller_id=830001)");
        jdbc.update("DELETE FROM product_image_uploads WHERE owner_id IN (830001,830002,830003)");
        jdbc.update("DELETE FROM products WHERE seller_id=830001");
        jdbc.update("DELETE FROM users WHERE id IN (830001,830002,830003)");
    }

    @Test void fivePhotosAndChosenCoverArePersisted() throws Exception {
        var request=multipart("/product/create");
        request.session(session(SELLER)).with(csrf())
            .param("title","五图教材").param("categoryId","1").param("areaId","1").param("building","1").param("price","8")
            .param("conditionText","九成新").param("description","真实多图").param("cover","file:3");
        for(int i=0;i<5;i++) request.file(png());
        mvc.perform(request).andExpect(redirectedUrl("/user/products"));
        long id=jdbc.queryForObject("SELECT id FROM products WHERE seller_id=830001",Long.class);
        var photos=images.attached(SELLER,id);
        assertThat(photos).hasSize(5).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("SELECT image_path FROM products WHERE id=?",String.class,id)).isEqualTo(photos.getFirst());
        mvc.perform(get("/user/products").session(session(SELLER))).andExpect(status().isOk())
            .andExpect(content().string(containsString("修改商品与照片")));
    }

    @Test void allPhotosFollowVisibilityAndGalleryChecksOwnership() throws Exception {
        var photos=uploads(2);long id=create(photos);
        for(String path:photos) mvc.perform(get(path)).andExpect(status().isNotFound());
        mvc.perform(get("/api/products/"+id+"/images").session(session(OTHER))).andExpect(status().isForbidden());
        mvc.perform(get("/api/products/"+id+"/images").session(session(ADMIN))).andExpect(jsonPath("$.data.length()").value(2));
        mvc.perform(get("/api/public/products/"+id+"/images")).andExpect(status().isNotFound());
        approve(id);
        for(String path:photos) mvc.perform(get(path)).andExpect(status().isOk());
        mvc.perform(get("/api/public/products/"+id+"/images")).andExpect(jsonPath("$.data[1]").value(photos.get(1)));
        mvc.perform(get("/product/detail/"+id)).andExpect(status().isOk()).andExpect(content().string(containsString("data-gallery-image")));
        states.offShelf(SELLER,id);
        for(String path:photos) mvc.perform(get(path)).andExpect(status().isNotFound());
    }

    @Test void openingEditDoesNotWriteAndSavingRemovesOnlyOneAndResetsApproval() throws Exception {
        var photos=uploads(3);long id=create(photos);approve(id);
        mvc.perform(get("/product/"+id+"/edit").session(session(SELLER))).andExpect(status().isOk())
            .andExpect(content().string(containsString(photos.get(1))));
        assertThat(images.attached(SELLER,id)).containsExactlyElementsOf(photos);
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id=?",String.class,id)).isEqualTo("APPROVED");
        var state=products.update(SELLER,id,multiForm(List.of(photos.get(2),photos.get(0))));
        assertThat(state.auditStatus()).isEqualTo(AuditStatus.PENDING);
        assertThat(images.attached(SELLER,id)).containsExactly(photos.get(2),photos.get(0));
        assertThat(jdbc.queryForObject("SELECT product_id FROM product_image_uploads WHERE image_path=?",Long.class,photos.get(1))).isNull();
        assertThat(Files.exists(disk(photos.get(1)))).isTrue();
        mvc.perform(get(photos.get(1))).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/products/"+id)).andExpect(status().isNotFound());
    }

    @Test void foreignDuplicateExpiredAndTooManyPicturesCannotAttach() throws Exception {
        var photos=uploads(2);
        String foreign=images.upload(OTHER,png()).imagePath();
        expect(ErrorCode.INVALID_ARGUMENT,()->products.create(SELLER,multiForm(List.of(photos.getFirst(),foreign))));
        expect(ErrorCode.INVALID_ARGUMENT,()->products.create(SELLER,multiForm(List.of(photos.getFirst(),photos.getFirst()))));
        jdbc.update("UPDATE product_image_uploads SET expires_at=TIMESTAMPADD(HOUR,-25,CURRENT_TIMESTAMP) WHERE image_path=?",photos.get(1));
        expect(ErrorCode.INVALID_ARGUMENT,()->products.create(SELLER,multiForm(List.of(photos.get(1)))));
        assertThat(products.mine(SELLER,1).total()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_image_uploads WHERE product_id IS NOT NULL",Long.class)).isZero();
        mvc.perform(multipart("/product/create").file(png()).file(png()).file(png()).file(png()).file(png()).file(png())
            .session(session(SELLER)).with(csrf()).param("title","保留标题").param("categoryId","1").param("areaId","1").param("building","1").param("price","8")
            .param("conditionText","九成新").param("description","描述"))
            .andExpect(status().isBadRequest()).andExpect(content().string(containsString("最多5张")))
            .andExpect(content().string(containsString("保留标题")));
        assertThat(uploadCount()).isEqualTo(3);
    }

    @Test void invalidTextKeepsNewPicturesAndMixedEditCanChooseNewCover() throws Exception {
        mvc.perform(multipart("/product/create").file(png()).file(png()).session(session(SELLER)).with(csrf())
            .param("title","保留照片与标题").param("categoryId","1").param("areaId","1").param("building","1").param("price","-1")
            .param("conditionText","九成新").param("description","描述"))
            .andExpect(status().isBadRequest()).andExpect(content().string(containsString("保留照片与标题")))
            .andExpect(content().string(containsString("data-saved-image")));
        assertThat(uploadCount()).isEqualTo(2);
        var photos=uploads(2);long id=create(photos);
        mvc.perform(multipart("/product/"+id+"/update").file(png()).session(session(SELLER)).with(csrf())
            .param("imagePaths",photos.get(1)).param("cover","file:0").param("title","混合照片")
            .param("categoryId","1").param("areaId","1").param("building","1").param("price","12").param("conditionText","九成新").param("description","描述"))
            .andExpect(redirectedUrl("/user/products"));
        var selected=images.attached(SELLER,id);
        assertThat(selected).hasSize(2);assertThat(selected.get(1)).isEqualTo(photos.get(1));
        assertThat(selected.getFirst()).isNotIn(photos);
    }

    @Test void activeOrderBlocksAllOwnerMutationsEvenIfPointerWasCleared() {
        long id=create(List.of());approve(id);long order=states.createOrder(OTHER,id).orderId();
        expect(ErrorCode.STATE_CONFLICT,()->products.update(SELLER,id,multiForm(List.of())));
        expect(ErrorCode.STATE_CONFLICT,()->states.offShelf(SELLER,id));
        expect(ErrorCode.STATE_CONFLICT,()->states.republish(SELLER,id));
        expect(ErrorCode.STATE_CONFLICT,()->states.deleteProduct(SELLER,id));
        assertThat(jdbc.queryForObject("SELECT current_order_id FROM products WHERE id=?",Long.class,id)).isEqualTo(order);
        jdbc.update("UPDATE products SET current_order_id=NULL,trade_status='ON_SALE' WHERE id=?",id);
        expect(ErrorCode.STATE_CONFLICT,()->states.deleteProduct(SELLER,id));
        expect(ErrorCode.STATE_CONFLICT,()->states.offShelf(SELLER,id));
    }

    @Test void republishRequiresApprovalAndCannotRestoreBlockedOrSold() {
        long id=create(List.of());approve(id);
        states.offShelf(SELLER,id);states.offShelf(SELLER,id);
        assertThat(states.republish(SELLER,id).auditStatus()).isEqualTo(AuditStatus.PENDING);
        assertThat(states.republish(SELLER,id).auditStatus()).isEqualTo(AuditStatus.PENDING);
        jdbc.update("UPDATE products SET audit_status='BLOCKED',trade_status='OFF_SHELF' WHERE id=?",id);
        expect(ErrorCode.STATE_CONFLICT,()->states.republish(SELLER,id));
        expect(ErrorCode.STATE_CONFLICT,()->products.update(SELLER,id,multiForm(List.of())));
        jdbc.update("UPDATE products SET audit_status='APPROVED',trade_status='SOLD' WHERE id=?",id);
        expect(ErrorCode.STATE_CONFLICT,()->states.offShelf(SELLER,id));
        expect(ErrorCode.STATE_CONFLICT,()->states.republish(SELLER,id));
    }

    @Test void logicalDeleteHidesOwnPublicPicturesFavoritesAndPreventsOrdering() throws Exception {
        var photos=uploads(2);long id=create(photos);approve(id);
        jdbc.update("INSERT INTO favorites(user_id,product_id) VALUES(830002,?)",id);
        assertThat(states.deleteProduct(SELLER,id).deleted()).isTrue();
        assertThat(states.deleteProduct(SELLER,id).deleted()).isTrue();
        assertThat(products.mine(SELLER,1).total()).isZero();
        mvc.perform(get("/api/public/products/"+id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/products").param("keyword","图片教材")).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/user/favorites").session(session(OTHER))).andExpect(jsonPath("$.data.items[0].available").value(false));
        for(var path:photos) mvc.perform(get(path)).andExpect(status().isNotFound());
        expect(ErrorCode.NOT_FOUND,()->states.createOrder(OTHER,id));
        expect(ErrorCode.NOT_FOUND,()->products.update(SELLER,id,multiForm(List.of())));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE id=?",Long.class,id)).isEqualTo(1);
    }

    @Test void soldDeletionKeepsCompletedOrderAndReview() {
        long id=create(List.of());approve(id);long order=states.createOrder(OTHER,id).orderId();
        jdbc.update("UPDATE orders SET status='COMPLETED',completed_at=CURRENT_TIMESTAMP,ended_at=CURRENT_TIMESTAMP WHERE id=?",order);
        jdbc.update("UPDATE products SET trade_status='SOLD',current_order_id=NULL WHERE id=?",id);
        jdbc.update("INSERT INTO reviews(order_id,author_id,score,content) VALUES(?,830002,5,'历史保留')",order);
        assertThat(states.deleteProduct(SELLER,id).tradeStatus()).isEqualTo(ProductTradeStatus.SOLD);
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,order)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reviews WHERE order_id=?",Long.class,order)).isEqualTo(1);
    }

    @Test void ownershipCsrfAndUnknownFieldsAreEnforced() throws Exception {
        long id=create(List.of());
        for(String action:List.of("off-shelf","republish","delete")) {
            mvc.perform(post("/api/products/"+id+"/"+action).session(session(SELLER))).andExpect(status().isForbidden());
            mvc.perform(post("/api/products/"+id+"/"+action).session(session(OTHER)).with(csrf())).andExpect(status().isForbidden());
            mvc.perform(post("/api/products/"+id+"/"+action).session(session(SELLER)).with(csrf())
                .contentType("application/json").content("{\"sellerId\":830002}")).andExpect(status().isBadRequest());
        }
        expect(ErrorCode.FORBIDDEN,()->states.deleteProduct(ADMIN,id));
        jdbc.update("UPDATE users SET enabled=FALSE WHERE id=830001");
        expect(ErrorCode.LOGIN_REQUIRED,()->states.deleteProduct(SELLER,id));
    }

    @Test void attachmentFailureRollsBackEditAndBadBatchRemovesAllFiles() throws Exception {
        var photos=uploads(3);long id=create(photos.subList(0,2));approve(id);
        doThrow(new IllegalStateException("test image failure")).when(imageRepository).attach(photos.get(2),SELLER.id(),id,1);
        assertThatThrownBy(()->products.update(SELLER,id,multiForm(List.of(photos.get(2),photos.get(0)))))
            .isInstanceOf(IllegalStateException.class);
        assertThat(images.attached(SELLER,id)).containsExactly(photos.get(0),photos.get(1));
        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id=?",String.class,id)).isEqualTo("APPROVED");
        assertThat(jdbc.queryForObject("SELECT image_path FROM products WHERE id=?",String.class,id)).isEqualTo(photos.get(0));
        long count=uploadCount(),files;
        try(var paths=Files.list(ROOT)) { files=paths.count(); }
        expect(ErrorCode.INVALID_ARGUMENT,()->images.uploadBatch(SELLER,List.of(png(),
            new MockMultipartFile("file","bad.png","image/png",new byte[]{1,2,3}))));
        assertThat(uploadCount()).isEqualTo(count);
        try(var paths=Files.list(ROOT)) { assertThat(paths.count()).isEqualTo(files); }
    }

    @Test void concurrentDeleteAndOrderHaveOneConsistentWinner() throws Exception {
        long id=create(List.of());approve(id);
        var start=new CountDownLatch(1);var executor=Executors.newFixedThreadPool(2);
        try {
            var deletion=executor.submit(()->{start.await();return result(()->states.deleteProduct(SELLER,id));});
            var ordering=executor.submit(()->{start.await();return result(()->states.createOrder(OTHER,id));});
            start.countDown();String d=deletion.get(10,TimeUnit.SECONDS),o=ordering.get(10,TimeUnit.SECONDS);
            assertThat(List.of(d,o).stream().filter("OK"::equals).count()).isEqualTo(1);
            if(d.equals("OK")) {
                assertThat(o).isEqualTo(ErrorCode.NOT_FOUND.name());
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE product_id=?",Long.class,id)).isZero();
            } else {
                assertThat(d).isEqualTo(ErrorCode.STATE_CONFLICT.name());
                assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id=?",String.class,id)).isEqualTo("ORDERED");
                assertThat(jdbc.queryForObject("SELECT deleted_at FROM products WHERE id=?",java.sql.Timestamp.class,id)).isNull();
            }
        } finally { executor.shutdownNow(); }
    }

    long create(List<String> paths) { return products.create(SELLER,multiForm(paths)).productId(); }
    void approve(long id) { jdbc.update("UPDATE products SET audit_status='APPROVED' WHERE id=?",id); }
    List<String> uploads(int count) {
        var paths=new ArrayList<String>();
        for(int i=0;i<count;i++) paths.add(images.upload(SELLER,png()).imagePath());
        return paths;
    }
    static ProductForm multiForm(List<String> paths) { var f=form(null);f.setImagePaths(paths);return f; }
    static String result(Runnable task) {
        try {task.run();return "OK";}catch(BusinessException e){return e.error().name();}
    }

    private long uploadCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM product_image_uploads", Long.class);
    }

    private static Path tempDirectory() {
        try {
            return Files.createTempDirectory("campus-b2-images-test-");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static Path disk(String path) {
        return ROOT.resolve(path.substring(path.lastIndexOf('/') + 1));
    }

    private static byte[] bytes(String format, int width, int height) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        try (var output = new ByteArrayOutputStream()) {
            if (!ImageIO.write(image, format, output)) throw new IOException("No test image encoder");
            return output.toByteArray();
        } finally {
            image.flush();
        }
    }

    private static MockMultipartFile png() {
        try {
            return new MockMultipartFile("file", "book.png", "image/png", bytes("png", 8, 8));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static MockHttpSession session(SessionUser actor) {
        var session = new MockHttpSession();
        session.setAttribute(SessionKeys.CURRENT_USER, actor);
        return session;
    }

    private static ProductForm form(String path) {
        var form = new ProductForm();
        form.setTitle("图片教材");
        form.setCategoryId(1L);
        form.setAreaId(1L);
        form.setPrice(new BigDecimal("8.00"));
        form.setConditionText("九成新");
        form.setDescription("图片验收");
        form.setImagePath(path);
        return form;
    }

    private static void expect(
        ErrorCode code,
        org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(
            BusinessException.class,
            error -> assertThat(error.error()).isEqualTo(code));
    }
}
