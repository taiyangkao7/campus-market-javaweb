package com.campus.market;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.math.BigDecimal;
import java.util.Comparator;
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
    "spring.datasource.url=jdbc:h2:mem:b2_images_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@AutoConfigureMockMvc @ActiveProfiles("preview")
class ProductImageIntegrationTest {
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

    @BeforeEach
    void fixtures() throws Exception {
        jdbc.update("DELETE FROM product_image_uploads");
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM users");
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

    @Test
    void multipartFormWritesOwnedImageAndShowsItInMyProducts() throws Exception {
        mvc.perform(multipart("/product/create").file(png()).session(session(SELLER)).with(csrf())
                .param("title", "带图教材").param("categoryId", "1").param("areaId", "1").param("building", "1").param("price", "8")
                .param("conditionText", "九成新").param("description", "真实图片发布"))
            .andExpect(redirectedUrl("/user/products"));
        String path = jdbc.queryForObject("SELECT image_path FROM products", String.class);
        assertThat(path).matches("/uploads/products/[0-9a-f]{32}\\.png");
        assertThat(jdbc.queryForObject("SELECT owner_id FROM product_image_uploads", Long.class)).isEqualTo(SELLER.id());
        assertThat(jdbc.queryForObject("SELECT product_id FROM product_image_uploads", Long.class)).isPositive();
        mvc.perform(get("/user/products").session(session(SELLER))).andExpect(status().isOk())
            .andExpect(content().string(containsString(path))).andExpect(content().string(containsString("待审核")));
        mvc.perform(get(path).session(session(SELLER))).andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith("image/png")).andExpect(header().string("Cache-Control", "no-store"));
        assertThat(ImageIO.read(disk(path).toFile())).isNotNull();
    }

    @Test
    void privatePicturesRequireOwnerOrAdminAndVisibilityIsRechecked() throws Exception {
        String path = images.upload(SELLER, png()).imagePath();
        mvc.perform(get(path)).andExpect(status().isNotFound());
        mvc.perform(get(path).session(session(OTHER))).andExpect(status().isNotFound());
        mvc.perform(get(path).session(session(ADMIN))).andExpect(status().isOk());
        var form = form(path);
        long id = products.create(SELLER, form).productId();
        mvc.perform(get(path)).andExpect(status().isNotFound());
        // Test fixture transitions only; production moderation still uses B's shared service.
        jdbc.update("UPDATE products SET audit_status='APPROVED' WHERE id=?", id);
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        jdbc.update("UPDATE products SET trade_status='OFF_SHELF',audit_status='BLOCKED' WHERE id=?", id);
        mvc.perform(get(path)).andExpect(status().isNotFound());
        mvc.perform(get(path).session(session(SELLER))).andExpect(status().isOk());
    }

    @Test
    void uploadNeedsLoginCsrfAndRejectsInjectedOwnershipAndDuplicateParts() throws Exception {
        mvc.perform(multipart("/api/products/images").file(png()).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/products/images").file(png()).session(session(SELLER))).andExpect(status().isForbidden());
        mvc.perform(multipart("/api/products/images").file(png()).session(session(SELLER)).with(csrf()).param("ownerId", "830002"))
            .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/products/images").file(png()).file(png()).session(session(SELLER)).with(csrf()))
            .andExpect(status().isBadRequest());
        assertThat(uploadCount()).isZero();
        mvc.perform(multipart("/api/products/images").file(png()).session(session(SELLER)).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.imagePath").isString());
        assertThat(uploadCount()).isEqualTo(1);
    }

    @Test
    void imageOwnershipExpiryAndSingleUseAreCheckedAtProductCreation() throws Exception {
        String path = images.upload(SELLER, png()).imagePath();
        expect(ErrorCode.INVALID_ARGUMENT, () -> products.create(OTHER, form(path)));
        assertThat(products.mine(OTHER, 1).total()).isZero();
        products.create(SELLER, form(path));
        expect(ErrorCode.STATE_CONFLICT, () -> products.create(SELLER, form(path)));
        String expired = images.upload(SELLER, png()).imagePath();
        jdbc.update("UPDATE product_image_uploads SET expires_at=TIMESTAMPADD(HOUR,-25,CURRENT_TIMESTAMP) WHERE image_path=?", expired);
        expect(ErrorCode.INVALID_ARGUMENT, () -> products.create(SELLER, form(expired)));
        expect(ErrorCode.INVALID_ARGUMENT, () -> products.create(SELLER, form("/uploads/products/forged.png")));
        assertThat(products.mine(SELLER, 1).total()).isEqualTo(1);
    }

    @Test
    void fakeCorruptOversizedAndMismatchedImagesAreRejectedWithoutFiles() throws Exception {
        expect(ErrorCode.INVALID_ARGUMENT, () -> images.upload(SELLER, new MockMultipartFile("file", "bad.svg", "image/svg+xml", "<svg/>".getBytes())));
        expect(ErrorCode.INVALID_ARGUMENT, () -> images.upload(SELLER, new MockMultipartFile("file", "fake.png", "image/png", "not an image".getBytes())));
        expect(ErrorCode.INVALID_ARGUMENT, () -> images.upload(SELLER, new MockMultipartFile("file", "fake.jpg", "image/jpeg", png().getBytes())));
        expect(ErrorCode.INVALID_ARGUMENT, () -> images.upload(SELLER, new MockMultipartFile("file", "../fake.png", "image/png", png().getBytes())));
        expect(ErrorCode.INVALID_ARGUMENT, () -> images.upload(SELLER, new MockMultipartFile("file", "wide.png", "image/png", bytes("png", 4097, 1))));
        expect(ErrorCode.INVALID_ARGUMENT, () -> images.upload(SELLER, new MockMultipartFile("file", "empty.png", "image/png", new byte[0])));
        expect(ErrorCode.PAYLOAD_TOO_LARGE, () -> images.upload(SELLER, new MockMultipartFile("file", "huge.png", "image/png", new byte[ProductImageStorage.MAX_BYTES + 1])));
        assertThat(uploadCount()).isZero();
        try (var files = Files.list(ROOT)) {
            assertThat(files.count()).isZero();
        }
    }

    @Test
    void jpegWorksAndInvalidHtmlUploadPreservesEnteredText() throws Exception {
        var jpeg = new MockMultipartFile("file", "book.jpeg", "image/jpeg", bytes("jpeg", 8, 8));
        String path = images.upload(SELLER, jpeg).imagePath();
        assertThat(path).endsWith(".jpg");
        mvc.perform(get(path).session(session(SELLER))).andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("image/jpeg"));
        mvc.perform(multipart("/product/create")
                .file(new MockMultipartFile("file", "fake.png", "image/png", "bad".getBytes()))
                .session(session(SELLER)).with(csrf()).param("title", "应保留的标题").param("categoryId", "1")
                .param("areaId", "1").param("building", "1").param("price", "8").param("conditionText", "九成新").param("description", "描述"))
            .andExpect(status().isBadRequest()).andExpect(view().name("product/form"))
            .andExpect(content().string(containsString("应保留的标题")));
        assertThat(products.mine(SELLER, 1).total()).isZero();
    }

    @Test
    void databaseRollbackAlsoRemovesWrittenImageBytes() throws Exception {
        var transaction = new TransactionTemplate(transactions);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            images.upload(SELLER, png());
            throw new IllegalStateException("test rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(uploadCount()).isZero();
        try (var files = Files.list(ROOT)) {
            assertThat(files.count()).isZero();
        }
    }

    @Test
    void cleanupDeletesExpiredOrphansAndKeepsAttachedImages() throws Exception {
        String orphan = images.upload(SELLER, png()).imagePath();
        String attached = images.upload(SELLER, png()).imagePath();
        products.create(SELLER, form(attached));
        jdbc.update("UPDATE product_image_uploads SET expires_at=TIMESTAMPADD(HOUR,-25,CURRENT_TIMESTAMP)");
        assertThat(images.purgeExpired()).isEqualTo(1);
        assertThat(Files.exists(disk(orphan))).isFalse();
        assertThat(Files.exists(disk(attached))).isTrue();
        assertThat(uploadCount()).isEqualTo(1);
        mvc.perform(get(attached).session(session(SELLER))).andExpect(status().isOk());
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
