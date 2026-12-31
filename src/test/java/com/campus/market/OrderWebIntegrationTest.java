package com.campus.market;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.auth.*;
import com.campus.market.common.status.Role;
import com.campus.market.module.trade.service.TradeStateService;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:b3_web;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@ActiveProfiles("preview") @AutoConfigureMockMvc @Transactional
class OrderWebIntegrationTest {
    @Autowired MockMvc mvc;@Autowired JdbcTemplate jdbc;@Autowired TradeStateService states;
    static final SessionUser BUYER=new SessionUser(890002,"B3买家",Role.USER),
        SELLER=new SessionUser(890001,"B3卖家",Role.USER),OTHER=new SessionUser(890003,"其他用户",Role.USER);
    @BeforeEach void data() {
        jdbc.update("""
            INSERT INTO users(id,account,password_hash,nickname,contact) VALUES
            (890001,'b3_web_seller','TEST_ONLY','B3卖家','PRIVATE_SELLER_CONTACT'),
            (890002,'b3_web_buyer','TEST_ONLY','B3买家','PRIVATE_BUYER_CONTACT'),
            (890003,'b3_web_other','TEST_ONLY','其他用户','PRIVATE_OTHER_CONTACT')
            """);
        jdbc.update("""
            INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status)
            VALUES(890010,890001,'订单真实入口',1,1,25,'商品','APPROVED','ON_SALE')
            """);
    }
    MockHttpSession session(SessionUser actor) {
        var session=new MockHttpSession();session.setAttribute(SessionKeys.CURRENT_USER,actor);return session;
    }
    long order() {return states.createOrder(BUYER,890010).orderId();}
    String futureMeeting() {return java.time.LocalDateTime.now(java.time.ZoneOffset.ofHours(8)).plusDays(2).withNano(0).toString();}
    @Test void appointmentFormOffersFifteenBuildingsAndBothPartiesSeeTheConfirmedBuilding() throws Exception {
        long id=order();states.acceptOrder(SELLER,id);
        String html=mvc.perform(get("/order/"+id).session(session(BUYER))).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        var select=java.util.regex.Pattern.compile("<select[^>]*id=\"appointment-building\"[^>]*>.*?</select>",java.util.regex.Pattern.DOTALL).matcher(html);
        assertThat(select.find()).isTrue();String options=select.group();
        assertThat(options).contains("name=\"building\"","required","value=\"1\">1栋</option>","value=\"15\">15栋</option>");
        assertThat(java.util.regex.Pattern.compile("<option\\b").matcher(options).results().count()).isEqualTo(16);
        mvc.perform(post("/order/"+id+"/appointment").session(session(BUYER)).with(csrf()).contentType("application/x-www-form-urlencoded")
            .param("areaId","1").param("building","15").param("meetingTime",futureMeeting()).param("reason","楼栋测试"))
            .andExpect(redirectedUrl("/order/"+id));
        mvc.perform(get("/order/"+id).session(session(SELLER))).andExpect(status().isOk())
            .andExpect(content().string(containsString("15栋")));
        long request=jdbc.queryForObject("SELECT id FROM order_change_requests WHERE order_id=?",Long.class,id);
        mvc.perform(post("/order-changes/"+request+"/accept").session(session(SELLER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
            .andExpect(redirectedUrl("/order/"+id));
        for(var actor:List.of(BUYER,SELLER)) {
            mvc.perform(get("/api/orders/"+id).session(session(actor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.order.meetingBuilding").value(15));
            mvc.perform(get("/order/"+id).session(session(actor))).andExpect(status().isOk())
                .andExpect(content().string(containsString("当前有效预约")))
                .andExpect(content().string(containsString("15栋")));
        }
    }
    @Test void appointmentFormRejectsMissingInvalidOrRepeatedBuildingValues() throws Exception {
        long id=order();states.acceptOrder(SELLER,id);
        for(String[] buildings:new String[][]{{},{""},{"0"},{"16"},{"1.5"},{"1","2"}}) {
            var request=post("/order/"+id+"/appointment").session(session(BUYER)).with(csrf()).contentType("application/x-www-form-urlencoded")
                .param("areaId","1").param("meetingTime",futureMeeting()).param("reason","楼栋校验");
            if(buildings.length>0) request.param("building",buildings);
            mvc.perform(request).andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_change_requests WHERE order_id=?",Long.class,id)).isZero();
    }
    @Test void appointmentApiRequiresIntegerBuildingsAndRejectsBuildingsOnCancellation() throws Exception {
        long id=order();states.acceptOrder(SELLER,id);
        String body="{\"kind\":\"APPOINTMENT\",\"reason\":\"楼栋校验\",\"proposedAreaId\":1,\"proposedTime\":\""+futureMeeting()+"+08:00\",\"proposedBuilding\":";
        for(String value:List.of("0","16","1.5","\"2\"","true","2147483648"))
            mvc.perform(post("/api/orders/"+id+"/changes").session(session(BUYER)).with(csrf()).contentType("application/json").content(body+value+"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/orders/"+id+"/changes").session(session(BUYER)).with(csrf()).contentType("application/json")
            .content("{\"kind\":\"CANCELLATION\",\"reason\":\"取消\",\"proposedBuilding\":2}"))
            .andExpect(status().isBadRequest());
        mvc.perform(post("/api/orders/"+id+"/changes").session(session(BUYER)).with(csrf()).contentType("application/json").content(body+"2}"))
            .andExpect(status().isOk());
        mvc.perform(get("/api/orders/"+id).session(session(SELLER))).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.pendingChange.proposedBuilding").value(2));
    }
    @Test void realPurchaseAndHtmlAcceptanceAndCompletionWorkTogether() throws Exception {
        mvc.perform(post("/product/890010/purchase").session(session(BUYER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
            .andExpect(redirectedUrl("/user/orders"));
        long id=jdbc.queryForObject("SELECT id FROM orders WHERE product_id=890010",Long.class);
        mvc.perform(get("/user/orders").session(session(BUYER))).andExpect(view().name("order/mine"))
            .andExpect(content().string(containsString("订单真实入口"))).andExpect(content().string(containsString("/order/"+id)));
        mvc.perform(get("/order/"+id).session(session(SELLER))).andExpect(status().isOk())
            .andExpect(content().string(containsString("接受购买申请"))).andExpect(content().string(containsString("name=\"_csrf\"")));
        mvc.perform(post("/order/"+id+"/accept").session(session(SELLER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
            .andExpect(redirectedUrl("/order/"+id));
        mvc.perform(get("/order/"+id).session(session(BUYER))).andExpect(status().isOk())
            .andExpect(content().string(containsString("确认交易完成")));
        mvc.perform(post("/order/"+id+"/complete").session(session(BUYER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
            .andExpect(redirectedUrl("/order/"+id));
        mvc.perform(get("/order/"+id).session(session(BUYER))).andExpect(status().isOk())
            .andExpect(content().string(containsString("已完成"))).andExpect(content().string(not(containsString("确认交易完成</button>"))));
        assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id=890010",String.class)).isEqualTo("SOLD");
        assertThat(jdbc.queryForObject("SELECT sold_at FROM products WHERE id=890010",java.sql.Timestamp.class)).isNotNull();
    }
    @Test void apiCreatesRealSnapshotsAndRejectsInjectedIdentityOrPrice() throws Exception {
        for(String extra:new String[]{"buyerId","sellerId","price","status","returnUrl"}) {
            mvc.perform(post("/api/orders/create").session(session(BUYER)).with(csrf()).contentType("application/json")
                .content("{\"productId\":890010,\""+extra+"\":1}")).andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/orders/create").session(session(BUYER)).with(csrf()).contentType("application/json")
            .content("{\"productId\":890010}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.orderId",greaterThan(0))).andExpect(jsonPath("$.data.status").value("PENDING_CONFIRMATION"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE product_id=890010",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT price_snapshot FROM orders WHERE product_id=890010",java.math.BigDecimal.class)).isEqualByComparingTo("25");
    }
    @Test void loginAndCsrfAreRequiredForRealWrites() throws Exception {
        mvc.perform(post("/api/orders/create").with(csrf()).contentType("application/json").content("{\"productId\":890010}"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/orders/create").session(session(BUYER)).contentType("application/json").content("{\"productId\":890010}"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/user/orders")).andExpect(redirectedUrl("/login?required=true"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE product_id=890010",Long.class)).isZero();
    }
    @Test void privateDetailsNeverExposeContactsAndThirdPartiesCannotReadOrWrite() throws Exception {
        long id=order();
        mvc.perform(get("/api/orders/"+id).session(session(BUYER))).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.order.titleSnapshot").value("订单真实入口"))
            .andExpect(content().string(not(containsString("PRIVATE_"))));
        mvc.perform(get("/order/"+id).session(session(SELLER))).andExpect(status().isOk())
            .andExpect(content().string(not(containsString("PRIVATE_"))));
        mvc.perform(get("/api/orders/"+id).session(session(OTHER))).andExpect(status().isForbidden());
        mvc.perform(get("/order/"+id).session(session(OTHER))).andExpect(status().isForbidden());
        mvc.perform(post("/api/orders/"+id+"/accept").session(session(OTHER)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/orders/"+id+"/complete").session(session(SELLER)).with(csrf())).andExpect(status().isForbidden());
    }
    @Test void jsonRefusalAndApplicationCancellationRestoreTheProduct() throws Exception {
        long id=order();
        mvc.perform(post("/api/orders/"+id+"/reject").session(session(SELLER)).with(csrf()).contentType("application/json")
            .content("{\"reason\":\"暂不出售\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REJECTED"));
        long next=states.createOrder(BUYER,890010).orderId();
        mvc.perform(post("/api/orders/"+next+"/cancel").session(session(BUYER)).with(csrf()).contentType("application/json")
            .content("{\"reason\":\"不需要了\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CANCELLED"));
        assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id=890010",String.class)).isEqualTo("ON_SALE");
    }
    @Test void cancellationFormEscapesReasonAndOnlyTheOtherPartySeesResponseButtons() throws Exception {
        long id=order();states.acceptOrder(SELLER,id);
        mvc.perform(post("/order/"+id+"/changes").session(session(BUYER)).with(csrf()).contentType("application/x-www-form-urlencoded")
            .param("reason","<script>协商取消</script>")).andExpect(redirectedUrl("/order/"+id));
        long request=jdbc.queryForObject("SELECT id FROM order_change_requests WHERE order_id=?",Long.class,id);
        mvc.perform(get("/order/"+id).session(session(BUYER))).andExpect(status().isOk())
            .andExpect(content().string(containsString("&lt;script&gt;协商取消&lt;/script&gt;")))
            .andExpect(content().string(not(containsString("action=\"/order-changes/"+request+"/accept\""))));
        mvc.perform(get("/order/"+id).session(session(SELLER))).andExpect(status().isOk())
            .andExpect(content().string(containsString("action=\"/order-changes/"+request+"/accept\"")));
        mvc.perform(post("/order-changes/"+request+"/accept").session(session(SELLER)).with(csrf()).contentType("application/x-www-form-urlencoded"))
            .andExpect(redirectedUrl("/order/"+id));
        assertThat(jdbc.queryForObject("SELECT status FROM orders WHERE id=?",String.class,id)).isEqualTo("CANCELLED");
    }
    @Test void jsonChangeApiRequiresOtherPartyAndSupportsRefusal() throws Exception {
        long id=order();states.acceptOrder(SELLER,id);
        mvc.perform(post("/api/orders/"+id+"/changes").session(session(BUYER)).with(csrf()).contentType("application/json")
            .content("{\"kind\":\"CANCELLATION\",\"reason\":\"协商取消\"}")).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.status").value("PENDING"));
        long request=jdbc.queryForObject("SELECT id FROM order_change_requests WHERE order_id=?",Long.class,id);
        mvc.perform(post("/api/order-changes/"+request+"/accept").session(session(BUYER)).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/order-changes/"+request+"/reject").session(session(SELLER)).with(csrf()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.orderStatus").value("WAITING_HANDOVER"));
    }
    @Test void emptyActionsAndQueriesRejectExtraOrDuplicatedParameters() throws Exception {
        long id=order();
        mvc.perform(post("/api/orders/"+id+"/accept").session(session(SELLER)).with(csrf()).contentType("application/json")
            .content("{\"buyerId\":890002}")).andExpect(status().isBadRequest());
        mvc.perform(post("/order/"+id+"/accept").session(session(SELLER)).with(csrf()).contentType("application/x-www-form-urlencoded")
            .param("price","1")).andExpect(status().isBadRequest());
        for(String extra:List.of("buyerId","sellerId","userId","size","returnUrl"))
            mvc.perform(get("/api/user/orders").session(session(BUYER)).param(extra,"1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/user/orders").session(session(BUYER)).param("page","1","2")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/user/orders").session(session(BUYER)).param("status","BOGUS")).andExpect(status().isBadRequest());
    }
    @Test void invalidReasonsAndFutureAppointmentRequestsAreRejected() throws Exception {
        long id=order();
        for(String body:List.of("{\"reason\":\" \"}","{\"reason\":\"ok\",\"status\":\"REJECTED\"}","{\"reason\":\"line\\ncontrol\"}"))
            mvc.perform(post("/api/orders/"+id+"/reject").session(session(SELLER)).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
        states.acceptOrder(SELLER,id);
        mvc.perform(post("/api/orders/"+id+"/changes").session(session(BUYER)).with(csrf()).contentType("application/json")
            .content("{\"kind\":\"APPOINTMENT\",\"reason\":\"not available\"}")).andExpect(status().isBadRequest());
    }
    @Test void listPaginationAndStatusFilterUseOnlyCurrentParticipation() throws Exception {
        order();
        for(int i=1;i<=12;i++) {
            jdbc.update("""
                INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status)
                VALUES(?,890001,?,1,1,10,'分页','APPROVED')
                """,890010+i,"分页订单"+i);
            states.createOrder(BUYER,890010+i);
        }
        mvc.perform(get("/api/user/orders").session(session(BUYER)).param("page","2").param("status","PENDING_CONFIRMATION"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(13)).andExpect(jsonPath("$.data.items.length()").value(1));
        mvc.perform(get("/user/orders").session(session(BUYER)).param("page","2")).andExpect(status().isOk())
            .andExpect(view().name("order/mine"));
        mvc.perform(get("/api/user/orders").session(session(OTHER))).andExpect(jsonPath("$.data.total").value(0));
    }
}
