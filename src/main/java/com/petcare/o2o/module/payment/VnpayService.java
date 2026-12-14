package com.petcare.o2o.module.payment;

import com.petcare.o2o.common.util.HmacUtil;
import com.petcare.o2o.config.AppProperties;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

@Service
public class VnpayService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter VNP_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final AppProperties appProperties;

    public VnpayService(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    public String createPaymentUrl(String txnRef, String orderCode, BigDecimal totalAmount, String ipAddress, int holdMinutes) {
        LocalDateTime now = LocalDateTime.now(VN_ZONE);
        LocalDateTime expire = now.plusMinutes(holdMinutes);

        long vnpAmount = totalAmount.multiply(BigDecimal.valueOf(100)).longValue();

        Map<String, String> params = new TreeMap<>();
        params.put("vnp_Version", "2.1.0");
        params.put("vnp_Command", "pay");
        params.put("vnp_TmnCode", appProperties.vnpay().tmnCode());
        params.put("vnp_Amount", String.valueOf(vnpAmount));
        params.put("vnp_CurrCode", "VND");
        params.put("vnp_TxnRef", txnRef);
        params.put("vnp_OrderInfo", "Thanh toan don hang PetCare " + orderCode);
        params.put("vnp_OrderType", "other");
        params.put("vnp_Locale", "vn");
        params.put("vnp_ReturnUrl", appProperties.vnpay().returnUrl());
        params.put("vnp_IpAddr", ipAddress != null && !ipAddress.isBlank() ? ipAddress : "127.0.0.1");
        params.put("vnp_CreateDate", now.format(VNP_DATE_FMT));
        params.put("vnp_ExpireDate", expire.format(VNP_DATE_FMT));

        String hashData = buildCanonicalQuery(params);
        String secureHash = HmacUtil.hmacSha512Hex(appProperties.vnpay().hashSecret(), hashData);
        return appProperties.vnpay().payUrl() + "?" + hashData + "&vnp_SecureHash=" + secureHash;
    }

    public boolean verifyCallbackSignature(Map<String, String> allParams) {
        String receivedHash = allParams.get("vnp_SecureHash");
        if (receivedHash == null || receivedHash.isBlank()) {
            return false;
        }
        String canonical = buildCanonicalCallbackData(allParams);
        String expected = HmacUtil.hmacSha512Hex(appProperties.vnpay().hashSecret(), canonical);
        return HmacUtil.constantTimeEquals(expected, receivedHash);
    }

    public String buildCanonicalCallbackData(Map<String, String> allParams) {
        Map<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, String> e : allParams.entrySet()) {
            String k = e.getKey();
            String v = e.getValue();
            if (k == null || v == null || v.isEmpty()) continue;
            if ("vnp_SecureHash".equals(k) || "vnp_SecureHashType".equals(k)) continue;
            if (k.startsWith("vnp_")) {
                sorted.put(k, v);
            }
        }
        return buildCanonicalQuery(sorted);
    }

    public String signParamsForTestOrReturn(Map<String, String> params) {
        String canonical = buildCanonicalCallbackData(params);
        return HmacUtil.hmacSha512Hex(appProperties.vnpay().hashSecret(), canonical);
    }

    private String buildCanonicalQuery(Map<String, String> sortedParams) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> entry : sortedParams.entrySet()) {
            if (!first) sb.append('&');
            first = false;
            sb.append(URLEncoder.encode(entry.getKey(), StandardCharsets.US_ASCII));
            sb.append('=');
            sb.append(URLEncoder.encode(entry.getValue(), StandardCharsets.US_ASCII));
        }
        return sb.toString();
    }
}
