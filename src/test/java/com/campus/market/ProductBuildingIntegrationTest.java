package com.campus.market;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.auth.*;
import com.campus.market.common.status.Role;
import com.campus.market.module.product.dto.ProductForm;
import com.campus.market.module.product.service.ProductService;
import com.campus.market.module.trade.service.*;
import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:publish_buildings;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@AutoConfigureMockMvc @ActiveProfiles("preview") @Transactional
class ProductBuildingIntegrationTest {
    static final SessionUser SELLER=new SessionUser(930001,"楼栋卖家",Role.USER),
        BUYER=new SessionUser(930002,"楼栋买家",Role.USER),ADMIN=new SessionUser(930003,"楼栋管理员",Role.ADMIN);
    static final long AREA=930091,OTHER_AREA=930092;
    @Autowired MockMvc mvc;@Autowired JdbcTemplate jdbc;@Autowired ProductService products;
    @Autowired TradeStateService states;@Autowired OrderQueryService orders;
    @BeforeEach void fixtures() {
        jdbc.update("INSERT INTO users(id,account,password_hash,nickname,role) VALUES(930001,'building_seller','TEST_ONLY','楼栋卖家','USER'),(930002,'building_buyer','TEST_ONLY','楼栋买家','USER'),(930003,'building_admin','TEST_ONLY','楼栋管理员','ADMIN')");
        jdbc.update("INSERT INTO meeting_areas(id,name) VALUES(930091,'一期楼栋验收区'),(930092,'二期楼栋验收区')");
    }
    MockHttpSession session(SessionUser actor) {var s=new MockHttpSession();s.setAttribute(SessionKeys.CURRENT_USER,actor);return s;}
    ProductForm form(Integer building) {
        var f=new ProductForm();f.setTitle("区域楼栋商品");f.setCategoryId(1L);f.setAreaId(AREA);f.setBuilding(building);
        f.setPrice(new BigDecimal("12.50"));f.setConditionText("九成新");f.setDescription("楼栋功能合成测试");return f;
    }
    long product(Integer building) {return products.create(SELLER,form(building)).productId();}
    long waiting(int building) {long product=product(building);states.reviewProduct(ADMIN,product,true,"测试通过");long id=states.createOrder(BUYER,product).orderId();states.acceptOrder(SELLER,id);return id;}
    MockHttpServletRequestBuilder postProduct(String url,String... buildings) {
        var r=post(url).session(session(SELLER)).with(csrf()).contentType("application/x-www-form-urlencoded")
            .param("title","发布楼栋教材").param("categoryId","1").param("areaId",Long.toString(AREA))
            .param("price","12.50").param("conditionText","九成新").param("description","楼栋保存验证");
        if(buildings.length>0) r.param("building",buildings);return r;
    }
    String html(String url,SessionUser actor) throws Exception {return mvc.perform(get(url).session(session(actor))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();}
    String select(String html,String id) {
        var match=Pattern.compile("<select[^>]*id=\""+id+"\"[^>]*>.*?</select>",Pattern.DOTALL).matcher(html);
        assertThat(match.find()).isTrue();return match.group();
    }
    void selected(String html,String id,long value) {
        assertThat(select(html,id)).containsPattern("<option[^>]*value=\""+value+"\"[^>]*selected(?:=\"selected\")?[^>]*>");
    }
    @Test void newAndEditFormsOfferAllFifteenBuildingsAfterTheArea() throws Exception {
        String page=html("/product/new",SELLER),options=select(page,"product-building");
        assertThat(Pattern.compile("<option\\b").matcher(options).results().count()).isEqualTo(16);
        assertThat(options).contains("name=\"building\"","required","1栋","15栋");
        assertThat(page.indexOf("id=\"product-area\"")).isLessThan(page.indexOf("id=\"product-building\""));
        long id=product(15);selected(html("/product/"+id+"/edit",SELLER),"product-building",15);
    }
    @ParameterizedTest @ValueSource(ints={1,15})
    void htmlPublishingPersistsBoundaryBuildings(int building) throws Exception {
        mvc.perform(postProduct("/product/create",Integer.toString(building))).andExpect(redirectedUrl("/user/products"));
        assertThat(jdbc.queryForObject("SELECT building_number FROM products WHERE seller_id=930001",Integer.class)).isEqualTo(building);
        assertThat(html("/user/products",SELLER)).contains(building+"栋");
    }
    @Test void missingInvalidAndDuplicateHtmlBuildingsCannotWrite() throws Exception {
        for(String[] values:new String[][]{{},{""},{"0"},{"16"},{"1.5"},{"1","2"}})
            mvc.perform(postProduct("/product/create",values)).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE seller_id=930001",Integer.class)).isZero();
    }
    @Test void validationErrorsKeepTheSelectedBuildingAndEditingSavesIt() throws Exception {
        var invalid=postProduct("/product/create","15").with(request->{request.setParameter("price","-1");return request;});
        String page=mvc.perform(invalid).andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        selected(page,"product-building",15);
        long id=product(1);
        mvc.perform(postProduct("/product/"+id+"/update","15")).andExpect(redirectedUrl("/user/products"));
        assertThat(products.editForm(SELLER,id).getBuilding()).isEqualTo(15);
    }
    @Test void publicDetailsAndListingsExposeTheSavedBuildingWithoutPrivateFields() throws Exception {
        long id=product(15);states.reviewProduct(ADMIN,id,true,"测试通过");
        mvc.perform(get("/api/public/products/"+id)).andExpect(status().isOk()).andExpect(jsonPath("$.data.building").value(15))
            .andExpect(jsonPath("$.data.account").doesNotExist()).andExpect(jsonPath("$.data.contact").doesNotExist());
        mvc.perform(get("/product/detail/"+id)).andExpect(status().isOk()).andExpect(content().string(containsString("15栋")));
        mvc.perform(get("/product/list")).andExpect(status().isOk()).andExpect(content().string(containsString("15栋")));
    }
    @Test void jsonBuildingMustBeAnIntegerAndLegacyMissingValuesStayNull() throws Exception {
        String body="{\"title\":\"JSON楼栋商品\",\"categoryId\":1,\"areaId\":"+AREA+",\"price\":12,\"conditionText\":\"九成新\",\"description\":\"描述\",\"building\":";
        for(String value:List.of("0","16","1.5","\"2\"","true","2147483648"))
            mvc.perform(post("/api/products/create").session(session(SELLER)).with(csrf()).contentType("application/json").content(body+value+"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/products/create").session(session(SELLER)).with(csrf()).contentType("application/json").content(body+"15}"))
            .andExpect(status().isOk());
        long legacy=product(null);assertThat(products.editForm(SELLER,legacy).getBuilding()).isNull();
    }
    @Test void ordersDisplayPublishedLocationAndPrefillItOnlyAsAProposal() throws Exception {
        long id=waiting(15);
        for(var actor:List.of(BUYER,SELLER)) {
            String page=html("/order/"+id,actor);assertThat(page).contains("商品发布地点","一期楼栋验收区","15栋");
            selected(page,"appointment-area",AREA);selected(page,"appointment-building",15);
        }
        assertThat(orders.detail(BUYER,id).order().meetingTime()).isNull();
        assertThat(orders.detail(BUYER,id).order().meetingBuilding()).isNull();
        assertThat(orders.detail(BUYER,id).order().productBuilding()).isEqualTo(15);
    }
    @Test void acceptedMeetingOverridesDefaultsAndRefusalKeepsItsWholeLocation() throws Exception {
        long id=waiting(15);var time=OffsetDateTime.now(ZoneOffset.ofHours(8)).plusDays(2).withNano(0);
        var initial=states.requestAppointment(BUYER,id,OTHER_AREA,2,time,"预约二期2栋");states.respondChange(SELLER,initial.requestId(),true);
        String page=html("/order/"+id,BUYER);selected(page,"appointment-area",OTHER_AREA);selected(page,"appointment-building",2);
        var next=states.requestAppointment(SELLER,id,AREA,1,time.plusDays(1),"再改约");states.respondChange(BUYER,next.requestId(),false);
        var order=orders.detail(BUYER,id).order();assertThat(order.meetingAreaId()).isEqualTo(OTHER_AREA);
        assertThat(order.meetingBuilding()).isEqualTo(2);assertThat(order.meetingTime()).isEqualTo(time);
        assertThat(order.productBuilding()).isEqualTo(15);
    }
    @Test void pendingAndCompletedOrdersShowLocationWithoutAnEditableAppointment() throws Exception {
        long product=product(15);states.reviewProduct(ADMIN,product,true,"通过");long id=states.createOrder(BUYER,product).orderId();
        assertThat(html("/order/"+id,BUYER)).contains("商品发布地点","15栋","卖家接受购买申请后").doesNotContain("id=\"appointment-building\"");
        states.acceptOrder(SELLER,id);states.completeOrder(BUYER,id);
        assertThat(html("/order/"+id,BUYER)).contains("商品发布地点","15栋").doesNotContain("id=\"appointment-building\"");
    }
}
