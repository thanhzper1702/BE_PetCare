package com.petcare.o2o;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogAndBranchIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void productsPaginationSearchFilterSortAndSlugWork() throws Exception {
        MvcResult page1 = mockMvc.perform(get("/api/products?page=1&pageSize=12"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(44))
            .andExpect(jsonPath("$.items.length()").value(12))
            .andReturn();

        String firstSlug = objectMapper.readTree(page1.getResponse().getContentAsString())
            .get("items").get(0).get("slug").asText();

        mockMvc.perform(get("/api/products/" + firstSlug))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.slug").value(firstSlug));

        MvcResult filtered = mockMvc.perform(
                get("/api/products?search=Royal&category=FOOD&petType=CAT&sortBy=price_asc&page=1&pageSize=12"))
            .andExpect(status().isOk())
            .andReturn();

        JsonNode items = objectMapper.readTree(filtered.getResponse().getContentAsString()).get("items");
        assertThat(items.size()).isGreaterThan(0);
        double prevPrice = 0.0;
        for (JsonNode item : items) {
            assertThat(item.get("category").asText()).isEqualTo("FOOD");
            assertThat(item.get("petType").asText()).isIn("CAT", "ALL");
            double price = item.get("price").asDouble();
            assertThat(price).isGreaterThanOrEqualTo(prevPrice);
            prevPrice = price;
        }
    }

    @Test
    void servicesAndCombosReturnFullSeedCatalog() throws Exception {
        mockMvc.perform(get("/api/services"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(10));

        mockMvc.perform(get("/api/combos"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(4));
    }

    @Test
    void branchesSortedByHaversineAndAutoGenerateNineSlots() throws Exception {
        MvcResult branchRes = mockMvc.perform(get("/api/branches?lat=10.7769&lng=106.7009"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(4))
            .andReturn();

        JsonNode branches = objectMapper.readTree(branchRes.getResponse().getContentAsString());
        assertThat(branches.get(0).get("code").asText()).isEqualTo("br_q1");
        double prevDist = 0.0;
        int totalBranchServices = 0;
        for (JsonNode b : branches) {
            double dist = b.get("distanceKm").asDouble();
            assertThat(dist).isGreaterThanOrEqualTo(prevDist);
            prevDist = dist;

            JsonNode srvIds = b.get("servicesAvailable");
            totalBranchServices += srvIds.size();
            String joinedIds = srvIds.toString();
            // V4 migration guarantees srv_cat_groom & srv_puppy_first are mapped to all 4 branches
            assertThat(joinedIds).contains("860833b5-d2d8-4e63-ad76-ade4ad0ca1df");
            assertThat(joinedIds).contains("05ff0ad2-99e1-491c-a841-c72db7654f6b");
        }
        assertThat(totalBranchServices).isEqualTo(30);

        LocalDate tomorrow = LocalDate.now().plusDays(1);
        mockMvc.perform(get("/api/branches/br_q1/slots?date=" + tomorrow))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(9))
            .andExpect(jsonPath("$[0].startTime").value("08:30"))
            .andExpect(jsonPath("$[8].startTime").value("19:00"))
            .andExpect(jsonPath("$[0].capacity").value(4))
            .andExpect(jsonPath("$[0].available").value(true));
    }

    @Test
    void voucherValidationEnforcesFlatPercentCapMinOrderAndNonexistent() throws Exception {
        mockMvc.perform(post("/api/vouchers/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code": "COMBO50K", "subtotal": 500000}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.valid").value(true))
            .andExpect(jsonPath("$.discountAmount").value(50000));

        mockMvc.perform(post("/api/vouchers/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code": "PETCARE15", "subtotal": 1000000}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.valid").value(true))
            .andExpect(jsonPath("$.discountAmount").value(100000));

        mockMvc.perform(post("/api/vouchers/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code": "COMBO50K", "subtotal": 150000}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.valid").value(false))
            .andExpect(jsonPath("$.discountAmount").value(0));

        mockMvc.perform(post("/api/vouchers/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code": "NOTREAL999", "subtotal": 900000}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.valid").value(false))
            .andExpect(jsonPath("$.discountAmount").value(0));
    }
}
