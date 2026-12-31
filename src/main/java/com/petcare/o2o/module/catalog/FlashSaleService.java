package com.petcare.o2o.module.catalog;

import com.petcare.o2o.common.exception.BadRequestException;
import com.petcare.o2o.common.exception.ConflictException;
import com.petcare.o2o.common.exception.ResourceNotFoundException;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class FlashSaleService {
    public record Campaign(UUID id, UUID productId, String name, BigDecimal salePrice, OffsetDateTime startsAt,
        OffsetDateTime endsAt, boolean enabled, int quota, int sold) {}

    public record Input(@NotNull UUID productId, @NotBlank @Size(max = 160) String name,
        @NotNull @Positive @Digits(integer = 12, fraction = 0) BigDecimal salePrice,
        @NotNull OffsetDateTime startsAt, @NotNull OffsetDateTime endsAt, @NotNull Boolean enabled,
        @NotNull @Positive Integer quota) {}

    private final JdbcClient db;

    public FlashSaleService(JdbcClient db) {
        this.db = db;
    }

    private static final String ACTIVE = """
        SELECT f.* FROM flash_sales f JOIN products p ON p.id = f.product_id
        WHERE f.enabled AND f.starts_at <= :now AND f.ends_at > :now AND f.sold < f.quota
          AND p.price > f.sale_price AND p.stock_qty > 0
        """;

    public Map<UUID, Campaign> active() {
        return db.sql(ACTIVE).param("now", OffsetDateTime.now(ZoneOffset.UTC)).query(Campaign.class).list()
            .stream().collect(Collectors.toMap(Campaign::productId, Function.identity()));
    }

    public List<Campaign> list() {
        return db.sql("SELECT * FROM flash_sales ORDER BY starts_at DESC, id").query(Campaign.class).list();
    }

    private BigDecimal lockProduct(UUID productId) {
        return db.sql("SELECT price FROM products WHERE id = :id FOR UPDATE").param("id", productId)
            .query(BigDecimal.class).optional().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm."));
    }

    public void checkRegularPrice(UUID productId, BigDecimal price) {
        lockProduct(productId);
        if (db.sql("""
            SELECT COUNT(*) FROM flash_sales WHERE product_id = :id AND enabled AND ends_at > :now AND sale_price >= :price
            """).param("id", productId).param("now", OffsetDateTime.now()).param("price", price).query(Long.class).single() > 0) {
            throw new ConflictException("Giá thường phải cao hơn giá Flash Sale. Hãy điều chỉnh chiến dịch trước.");
        }
    }

    @Transactional
    public Campaign save(UUID existingId, Input input) {
        BigDecimal regular = lockProduct(input.productId());
        UUID id = existingId == null ? UUID.randomUUID() : existingId;
        if (!input.endsAt().isAfter(input.startsAt()) || (input.enabled() && !input.endsAt().isAfter(OffsetDateTime.now()))) {
            throw new BadRequestException("Giờ kết thúc phải sau giờ bắt đầu và chưa qua khi bật chiến dịch.");
        }
        if (input.enabled() && input.salePrice().compareTo(regular) >= 0) {
            throw new BadRequestException("Giá Flash Sale phải thấp hơn giá thường.");
        }
        if (input.enabled() && db.sql("""
            SELECT COUNT(*) FROM flash_sales WHERE product_id = :product AND id <> :id AND enabled
               AND starts_at < :ends AND ends_at > :starts
            """).param("product", input.productId()).param("id", id).param("ends", input.endsAt())
                .param("starts", input.startsAt()).query(Long.class).single() > 0) {
            throw new ConflictException("Sản phẩm đã có Flash Sale trùng thời gian.");
        }
        if (existingId != null) {
            Campaign current = find(id);
            if (!current.productId().equals(input.productId())) throw new BadRequestException("Không thể đổi sản phẩm của chiến dịch.");
            if (current.sold() > input.quota()) throw new ConflictException("Số suất thấp hơn số đã bán hoặc đang giữ.");
            if (!current.endsAt().isAfter(OffsetDateTime.now())) throw new ConflictException("Chiến dịch đã kết thúc. Hãy tạo đợt mới.");
        }
        String statement = existingId == null ? """
            INSERT INTO flash_sales(id, product_id, name, sale_price, starts_at, ends_at, enabled, quota)
            VALUES (:id, :product, :name, :price, :starts, :ends, :enabled, :quota)
            """ : """
            UPDATE flash_sales SET name=:name, sale_price=:price, starts_at=:starts, ends_at=:ends, enabled=:enabled,
                quota=:quota WHERE id=:id AND product_id=:product
            """;
        db.sql(statement).param("id", id).param("product", input.productId()).param("name", input.name().strip())
            .param("price", input.salePrice()).param("starts", input.startsAt()).param("ends", input.endsAt())
            .param("enabled", input.enabled()).param("quota", input.quota()).update();
        return find(id);
    }

    private Campaign find(UUID id) {
        return db.sql("SELECT * FROM flash_sales WHERE id=:id").param("id", id).query(Campaign.class)
            .optional().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chiến dịch."));
    }

    // Called before stock changes. All writers lock product first, then the offer.
    @Transactional
    public Campaign reserve(Product product, int qty, Set<UUID> heldProducts) {
        UUID productId = product.getId();
        BigDecimal price = lockProduct(productId);
        if (price.compareTo(product.getPrice()) != 0) throw new ConflictException("Giá đã đổi. Hãy kiểm tra lại giỏ hàng.");
        Campaign offer = db.sql(ACTIVE + " AND f.product_id=:id").param("id", productId)
            .param("now", OffsetDateTime.now()).query(Campaign.class).optional().orElse(null);
        if (offer == null) {
            if (heldProducts.contains(productId)) throw new ConflictException("Không đủ suất Flash Sale cho toàn bộ số lượng.");
            return null;
        }
        int count = db.sql("""
            UPDATE flash_sales SET sold=sold+:qty WHERE id=:id AND enabled AND ends_at>:now AND quota-sold>=:qty
            """).param("id", offer.id()).param("now", OffsetDateTime.now()).param("qty", qty).update();
        if (count != 1) throw new ConflictException("Flash Sale đã kết thúc hoặc không đủ suất. Hãy kiểm tra giỏ hàng.");
        heldProducts.add(productId);
        return offer;
    }

    @Transactional
    public void release(UUID campaignId, int qty) {
        if (campaignId != null) {
            db.sql("UPDATE flash_sales SET sold=GREATEST(0, sold-:qty) WHERE id=:id")
                .param("id", campaignId).param("qty", qty).update();
        }
    }
}
