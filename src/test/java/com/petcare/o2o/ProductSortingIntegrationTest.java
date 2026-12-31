package com.petcare.o2o;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProductSortingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;

    @BeforeEach
    void catalog() {
        for (String code : new String[]{"sort-a", "sort-b", "sort-c", "sort-d"}) {
            db.update("""
                INSERT INTO products (id, code, sku, slug, name, short_description, description,
                    category, pet_type, brand, price, stock_qty, image_url)
                VALUES (?, ?, ?, ?, 'Thức ăn thử nghiệm', 'Test', 'Test', 'FOOD', 'CAT', 'Test', 10000, 50, '/test.webp')
                """, UUID.randomUUID(), code, code, code);
        }
    }

    @Test
    void newestUsesInsertionTimeWithStableTiesAndUndatedProductsLast() throws Exception {
        db.update("UPDATE products SET created_at = NULL WHERE code='sort-a'");
        db.update("UPDATE products SET created_at = TIMESTAMP '2020-01-01 00:00:00' WHERE code IN ('sort-b','sort-c')");
        mvc.perform(get("/api/products").param("sortBy", "newest").param("pageSize", "1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].code").value("sort-d"));
        mvc.perform(get("/api/products").param("sortBy", "newest").param("search", "thuc an thu nghiem"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[*].code").value(org.hamcrest.Matchers.contains("sort-d","sort-b","sort-c","sort-a")));
    }

    @Test
    void bestSellingCountsPaidUnitsBeforePagingAndKeepsUnsoldProducts() throws Exception {
        purchase("sort-b", 2, "PAID", null);
        purchase("sort-b", 2, "COMPLETED", null);
        purchase("sort-d", 5, "PROCESSING", "SUCCESS");
        purchase("sort-a", 12, "PROCESSING", "PENDING");
        purchase("sort-a", 12, "CANCELLED", "SUCCESS");
        purchase("sort-a", 12, "PENDING_PAYMENT", "PENDING");
        purchase("sort-c", 12, "COMPLETED", "REFUNDED");
        mvc.perform(get("/api/products").param("sortBy", "best_selling").param("pageSize", "1")
                .param("category", "FOOD").param("petType", "CAT"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].code").value("sort-d"));
        mvc.perform(get("/api/products").param("sortBy", "best_selling").param("pageSize", "1").param("page", "2")
                .param("category", "FOOD").param("petType", "CAT"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].code").value("sort-b"));
        mvc.perform(get("/api/products").param("sortBy", "best_selling").param("search", "thuc an thu nghiem"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[*].code").value(org.hamcrest.Matchers.contains("sort-d","sort-b","sort-a","sort-c")));
    }

    private void purchase(String code, int quantity, String status, String payment) {
        UUID id = UUID.randomUUID();
        db.update("""
            INSERT INTO orders (id, user_id, order_code, order_type, delivery_method, status, customer_name,
                customer_email, customer_phone, subtotal, total_amount, expires_at, created_at, refund_status)
            SELECT ?, id, ?, 'PRODUCT', 'HOME_DELIVERY', ?, 'Test', 'buyer@example.invalid', '0909123456',
                ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, ? FROM users WHERE role='CUSTOMER' LIMIT 1
            """, id, id.toString().substring(0, 12), status, quantity * 10000, quantity * 10000,
            "REFUNDED".equals(payment) ? payment : null);
        db.update("""
            INSERT INTO order_items (id, order_id, product_id, product_name_snapshot, unit_price_snapshot, quantity)
            SELECT ?, ?, id, name, price, ? FROM products WHERE code=?
            """, UUID.randomUUID(), id, quantity, code);
        if (payment != null) {
            db.update("""
                INSERT INTO payment_transactions (id, order_id, txn_ref, amount, status, created_at)
                VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                """, UUID.randomUUID(), id, id.toString(), quantity * 10000, payment);
        }
    }
}
