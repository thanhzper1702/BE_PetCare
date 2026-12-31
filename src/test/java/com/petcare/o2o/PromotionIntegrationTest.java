package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.o2o.common.security.UserPrincipal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PromotionIntegrationTest {
    private static final String SALES = "/api/admin/promotions/flash-sales";
    private static final String COMBOS = "/api/admin/promotions/combos";
    private static final String JSON = "application/json";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    private UUID product;
    private String slug;
    private UserPrincipal customer;
    private final OffsetDateTime now = OffsetDateTime.now();

    @BeforeEach
    void setup() {
        product = db.queryForObject("SELECT id FROM products WHERE code='prod_01'", UUID.class);
        slug = db.queryForObject("SELECT slug FROM products WHERE id=?", String.class, product);
        db.update("UPDATE flash_sales SET enabled=false WHERE product_id=?", product);
        UUID id = UUID.randomUUID();
        String email = id + "@example.invalid";
        db.update("""
            INSERT INTO users (id,full_name,email,phone,password_hash,role,referral_code,created_at)
            VALUES (?, 'Mai', ?, '0909123456', 'test', 'CUSTOMER', ?, CURRENT_TIMESTAMP)
            """, id, email, id.toString());
        customer = new UserPrincipal(id, "Mai", email, "0909123456", "test", "CUSTOMER", id.toString(), null);
    }

    private String campaign(boolean enabled, int start, int end) throws Exception {
        return mapper.writeValueAsString(Map.of("name", "Sale test", "productId", product, "enabled", enabled,
            "salePrice", 250000, "quota", 3,
            "startsAt", now.plusHours(start).toString(), "endsAt", now.plusHours(end).toString()));
    }

    private JsonNode data(ResultActions response) throws Exception {
        return mapper.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }

    private UUID createSale() throws Exception {
        return UUID.fromString(data(mvc.perform(post(SALES).with(user("admin").roles("ADMIN")).contentType(JSON)
            .content(campaign(true, -1, 1))).andExpect(status().isOk())).get("id").asText());
    }

    private ResultActions checkout(int price, String code, int quantity) throws Exception {
        String body = """
            {"customerName":"Mai","customerEmail":"customer@example.com","customerPhone":"0909123456",
             "paymentMethod":"VNPAY","deliveryMethod":"PICKUP_AT_BRANCH","voucherCode":"%s",
             "productItems":[{"productId":"%s","quantity":%d,"expectedUnitPrice":%d}]}
            """.formatted(code, product, quantity, price);
        return mvc.perform(post("/api/orders/checkout").with(user(customer)).contentType(JSON).content(body));
    }

    @Test
    void scheduledPricesFollowTimeAndCatalogFilters() throws Exception {
        mvc.perform(post(SALES).with(user("admin").roles("ADMIN")).contentType(JSON).content(campaign(true, 2, 4)))
            .andExpect(status().isOk());
        mvc.perform(get("/api/products/" + slug)).andExpect(jsonPath("$.isFlashSale").value(false));
        UUID id = createSale();
        mvc.perform(get("/api/products").param("sortBy","price_asc").param("minPrice","250000")
                .param("maxPrice","250000").param("isFlashSale","true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[?(@.price == 250000)]").isNotEmpty());
        mvc.perform(get("/api/products/" + slug)).andExpect(jsonPath("$.price").value(250000))
            .andExpect(jsonPath("$.flashSaleEndsAt").isNotEmpty());
        db.update("UPDATE flash_sales SET ends_at=? WHERE id=?", now.minusMinutes(2), id);
        mvc.perform(get("/api/products/" + slug)).andExpect(jsonPath("$.isFlashSale").value(false))
            .andExpect(jsonPath("$.price").value(430000));
        checkout(250000, "", 1).andExpect(status().isConflict());
    }

    @Test
    void rejectOverlappingCampaignsAndQuantitiesAboveCampaignQuota() throws Exception {
        createSale();
        mvc.perform(post(SALES).with(user("admin").roles("ADMIN")).contentType(JSON).content(campaign(true, 0, 3)))
            .andExpect(status().isConflict());
        checkout(250000, "", 4).andExpect(status().isConflict());
    }

    @Test
    void cancellationRestoresOriginalOfferNotReplacement() throws Exception {
        UUID old = createSale();
        String order = data(checkout(250000, "", 1).andExpect(status().isCreated())).get("orderId").asText();
        assertThat(db.queryForObject("SELECT sold FROM flash_sales WHERE id=?", Integer.class, old)).isOne();
        mvc.perform(put(SALES + "/" + old).with(user("admin").roles("ADMIN")).contentType(JSON)
            .content(campaign(false, -1, 1))).andExpect(status().isOk());
        mvc.perform(get("/api/products/" + slug)).andExpect(jsonPath("$.price").value(430000));
        UUID replacement = createSale();
        db.update("UPDATE flash_sales SET sold=1 WHERE id=?", replacement);
        mvc.perform(patch("/api/orders/" + order + "/cancel").with(user(customer))).andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT sold FROM flash_sales WHERE id=?", Integer.class, old)).isZero();
        assertThat(db.queryForObject("SELECT sold FROM flash_sales WHERE id=?", Integer.class, replacement)).isOne();
    }

    @Test
    void newCustomerVoucherIsEnforcedAtPreviewAndCheckout() throws Exception {
        String validation = "{\"code\":\"NEWPET30K\",\"subtotal\":430000}";
        mvc.perform(post("/api/vouchers/validate").contentType(JSON).content(validation))
            .andExpect(jsonPath("$.valid").value(false));
        checkout(430000, "NEWPET30K", 1).andExpect(status().isCreated()).andExpect(jsonPath("$.totalAmount").value(400000));
        mvc.perform(post("/api/vouchers/validate").with(user(customer)).contentType(JSON).content(validation))
            .andExpect(jsonPath("$.valid").value(false));
        checkout(430000, "NEWPET30K", 1).andExpect(status().isBadRequest());
    }

    @Test
    void nonStackableVoucherRejectedEvenWhenClientOmitsDiscountFlag() throws Exception {
        createSale();
        db.update("UPDATE vouchers SET stackable=false WHERE code='NEWPET30K'");
        checkout(250000, "NEWPET30K", 1).andExpect(status().isBadRequest());
    }

    @Test
    void sameCustomerCanUseEntireQuotaAcrossOrdersAndCancellationRestoresSlots() throws Exception {
        UUID sale = createSale();
        String first = data(checkout(250000, "", 2).andExpect(status().isCreated())
            .andExpect(jsonPath("$.totalAmount").value(500000))).get("orderId").asText();
        checkout(250000, "", 1).andExpect(status().isCreated());
        assertThat(db.queryForObject("SELECT sold FROM flash_sales WHERE id=?", Integer.class, sale)).isEqualTo(3);
        checkout(250000, "", 1).andExpect(status().isConflict());
        mvc.perform(patch("/api/orders/" + first + "/cancel").with(user(customer))).andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT sold FROM flash_sales WHERE id=?", Integer.class, sale)).isOne();
        checkout(250000, "", 2).andExpect(status().isCreated());
    }

    @Test
    void onlyVoucherSchemaRetainsCustomerLimit() {
        assertThat(db.queryForList("""
            SELECT LOWER(table_name) FROM information_schema.columns
            WHERE LOWER(column_name)='per_customer' AND LOWER(table_name) IN ('flash_sales','vouchers')
            """, String.class)).containsExactly("vouchers");
    }

    @Test
    void customerVoucherCapAndFirstOrderEligibilityRecoverAfterCancellation() throws Exception {
        db.update("UPDATE vouchers SET per_customer=1 WHERE code='PETCARE15'");
        String order = data(checkout(430000, "PETCARE15", 1).andExpect(status().isCreated())).get("orderId").asText();
        checkout(430000, "PETCARE15", 1).andExpect(status().isBadRequest());
        checkout(430000, "NEWPET30K", 1).andExpect(status().isBadRequest());
        mvc.perform(patch("/api/orders/" + order + "/cancel").with(user(customer))).andExpect(status().isOk());
        mvc.perform(post("/api/vouchers/validate").with(user(customer)).contentType(JSON)
                .content("{\"code\":\"PETCARE15\",\"subtotal\":430000}"))
            .andExpect(jsonPath("$.valid").value(true));
        checkout(430000, "NEWPET30K", 1).andExpect(status().isCreated());
    }

    @Test
    void soldOutOfferDropsOutOfTheShowcase() throws Exception {
        UUID id = createSale();
        db.update("UPDATE flash_sales SET sold=quota WHERE id=?", id);
        mvc.perform(get("/api/products/" + slug)).andExpect(jsonPath("$.isFlashSale").value(false))
            .andExpect(jsonPath("$.price").value(430000));
        mvc.perform(get("/api/products").param("isFlashSale", "true"))
            .andExpect(jsonPath("$.items[?(@.id == '" + product + "')]").isEmpty());
    }

    @Test
    void adminCanCreateEditAndRetireCombo() throws Exception {
        UUID service = db.queryForObject("SELECT id FROM pet_services WHERE code='srv_spa_basic'", UUID.class);
        String input = mapper.writeValueAsString(Map.of("name","Combo thử","tagline","Thức ăn và Spa",
            "productId",product,"serviceId",service,"comboPrice",400000,"active",true));
        String id = data(mvc.perform(post(COMBOS).with(user("admin").roles("ADMIN")).contentType(JSON)
            .content(input)).andExpect(status().isOk())
            .andExpect(jsonPath("$.badgeText").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.imageUrl").isNotEmpty())).get("id").asText();
        mvc.perform(get("/api/combos")).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.id == '" + id + "')]").isNotEmpty())
            .andExpect(jsonPath("$[*].badgeText").doesNotHaveJsonPath());
        mvc.perform(put(COMBOS + "/" + id).with(user("admin").roles("ADMIN")).contentType(JSON)
            .content(input.replace("true","false").replace("400000","410000")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false))
            .andExpect(jsonPath("$.comboPrice").value(410000));
        mvc.perform(get("/api/combos")).andExpect(jsonPath("$[?(@.id == '" + id + "')]").isEmpty());
    }
}
