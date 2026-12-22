package com.bookstore.model;

import java.time.LocalDate;

/**
 * Đại diện cho mã giảm giá / khuyến mại áp dụng khi đặt hàng (Bảng MA_GIAM_GIA)
 */
public class Voucher {
    private int id;
    private String code;
    private String title;
    private String description;
    private String discountType; // "PERCENT" hoặc "FIXED"
    private double discountValue;
    private double minOrderAmount;
    private double maxOrderAmount; // 0 = Không giới hạn đơn tối đa
    private double maxDiscountAmount;
    private String startDate; // yyyy-MM-dd
    private String endDate;   // yyyy-MM-dd
    private boolean isActive;
    private int usageLimit;
    private int usedCount;

    public Voucher() {}

    public Voucher(int id, String code, String title, String description, String discountType,
                   double discountValue, double minOrderAmount, double maxDiscountAmount,
                   String startDate, String endDate, boolean isActive, int usageLimit, int usedCount) {
        this(id, code, title, description, discountType, discountValue, minOrderAmount, 0, maxDiscountAmount,
             startDate, endDate, isActive, usageLimit, usedCount);
    }

    public Voucher(int id, String code, String title, String description, String discountType,
                   double discountValue, double minOrderAmount, double maxOrderAmount, double maxDiscountAmount,
                   String startDate, String endDate, boolean isActive, int usageLimit, int usedCount) {
        this.id = id;
        this.code = code;
        this.title = title;
        this.description = description;
        this.discountType = discountType;
        this.discountValue = discountValue;
        this.minOrderAmount = minOrderAmount;
        this.maxOrderAmount = maxOrderAmount;
        this.maxDiscountAmount = maxDiscountAmount;
        this.startDate = startDate;
        this.endDate = endDate;
        this.isActive = isActive;
        this.usageLimit = usageLimit;
        this.usedCount = usedCount;
    }

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getDiscountType() { return discountType; }
    public void setDiscountType(String discountType) { this.discountType = discountType; }

    public double getDiscountValue() { return discountValue; }
    public void setDiscountValue(double discountValue) { this.discountValue = discountValue; }

    public double getMinOrderAmount() { return minOrderAmount; }
    public void setMinOrderAmount(double minOrderAmount) { this.minOrderAmount = minOrderAmount; }

    public double getMaxOrderAmount() { return maxOrderAmount; }
    public void setMaxOrderAmount(double maxOrderAmount) { this.maxOrderAmount = maxOrderAmount; }

    public double getMaxDiscountAmount() { return maxDiscountAmount; }
    public void setMaxDiscountAmount(double maxDiscountAmount) { this.maxDiscountAmount = maxDiscountAmount; }

    public String getStartDate() { return startDate; }
    public void setStartDate(String startDate) { this.startDate = startDate; }

    public String getEndDate() { return endDate; }
    public void setEndDate(String endDate) { this.endDate = endDate; }

    public boolean isActive() { return isActive; }
    public void setActive(boolean active) { isActive = active; }

    public int getUsageLimit() { return usageLimit; }
    public void setUsageLimit(int usageLimit) { this.usageLimit = usageLimit; }

    public int getUsedCount() { return usedCount; }
    public void setUsedCount(int usedCount) { this.usedCount = usedCount; }

    /**
     * Phân loại mã giảm giá: "PRODUCT" (Giảm giá đơn hàng/sản phẩm) hoặc "SHIPPING" (Giảm phí vận chuyển/Freeship)
     */
    public String getVoucherType() {
        if (code != null && code.toUpperCase().startsWith("FREESHIP")) {
            return "SHIPPING";
        }
        if (title != null) {
            String t = title.toLowerCase();
            if (t.contains("vận chuyển") || t.contains("giao hàng") || t.contains("freeship") || t.contains("phí ship")) {
                return "SHIPPING";
            }
        }
        if (description != null) {
            String d = description.toLowerCase();
            if (d.contains("vận chuyển") || d.contains("giao hàng") || d.contains("phí ship") || d.contains("phí giao hàng")) {
                return "SHIPPING";
            }
        }
        return "PRODUCT";
    }

    public boolean isShippingVoucher() {
        return "SHIPPING".equalsIgnoreCase(getVoucherType());
    }

    public boolean isProductVoucher() {
        return !isShippingVoucher();
    }

    /**
     * Xác định mã trạng thái danh mục voucher (DISABLED, SCHEDULED, EXPIRED, DEPLETED, ACTIVE)
     */
    public String getStatusCode() {
        if (!isActive) return "DISABLED";
        LocalDate today = LocalDate.now();
        if (startDate != null && !startDate.trim().isEmpty()) {
            try {
                LocalDate start = LocalDate.parse(startDate.trim());
                if (today.isBefore(start)) return "SCHEDULED";
            } catch (Exception ignored) {}
        }
        if (endDate != null && !endDate.trim().isEmpty()) {
            try {
                LocalDate end = LocalDate.parse(endDate.trim());
                if (today.isAfter(end)) return "EXPIRED";
            } catch (Exception ignored) {}
        }
        if (usageLimit > 0 && usedCount >= usageLimit) return "DEPLETED";
        return "ACTIVE";
    }

    /**
     * Hiển thị nhãn trạng thái tiếng Việt
     */
    public String getStatusText() {
        String status = getStatusCode();
        switch (status) {
            case "DISABLED": return "Đã tắt";
            case "SCHEDULED": return "Chưa bắt đầu";
            case "EXPIRED": return "Đã hết hạn";
            case "DEPLETED": return "Đã hết lượt";
            case "ACTIVE":
            default: return "Đang hoạt động";
        }
    }

    /**
     * Kiểm tra điều kiện áp dụng mã giảm giá theo quy tắc nghiệp vụ
     * @param subtotal Tổng tiền hàng hiện tại
     * @return Thông báo lỗi nếu không hợp lệ, hoặc null nếu hợp lệ
     */
    public String validate(double subtotal) {
        if (!isActive) {
            return "Mã giảm giá không hợp lệ hoặc đã ngưng áp dụng. Vui lòng kiểm tra lại mã giảm giá!";
        }

        LocalDate today = LocalDate.now();
        if (startDate != null && !startDate.trim().isEmpty()) {
            try {
                LocalDate start = LocalDate.parse(startDate.trim());
                if (today.isBefore(start)) {
                    return "Mã giảm giá chưa đến thời gian sử dụng. Vui lòng kiểm tra lại mã giảm giá!";
                }
            } catch (Exception ignored) {}
        }

        if (endDate != null && !endDate.trim().isEmpty()) {
            try {
                LocalDate end = LocalDate.parse(endDate.trim());
                if (today.isAfter(end)) {
                    return "Mã giảm giá đã hết hạn sử dụng. Vui lòng kiểm tra lại mã giảm giá!";
                }
            } catch (Exception ignored) {}
        }

        if (usageLimit > 0 && usedCount >= usageLimit) {
            return "Mã giảm giá đã hết số lượt sử dụng. Vui lòng kiểm tra lại mã giảm giá!";
        }

        if (minOrderAmount > 0 && subtotal < minOrderAmount) {
            String minStr = String.format(java.util.Locale.US, "%,.0fđ", minOrderAmount).replace(',', '.');
            return "Đơn hàng chưa đạt giá trị tối thiểu (" + minStr + ") để áp dụng mã. Vui lòng kiểm tra lại mã giảm giá!";
        }

        if (maxOrderAmount > 0 && subtotal > maxOrderAmount) {
            String maxStr = String.format(java.util.Locale.US, "%,.0fđ", maxOrderAmount).replace(',', '.');
            return "Đơn hàng vượt quá giá trị tối đa cho phép (" + maxStr + ") để áp dụng mã. Vui lòng kiểm tra lại mã giảm giá!";
        }

        return null; // Hợp lệ
    }

    /**
     * Tính toán số tiền thực tế được giảm
     * @param subtotal Tổng tiền hàng
     * @return Số tiền được chiết khấu
     */
    public double calculateDiscount(double subtotal) {
        if (validate(subtotal) != null) return 0;

        double discount = 0;
        if ("PERCENT".equalsIgnoreCase(discountType)) {
            discount = subtotal * (discountValue / 100.0);
            if (maxDiscountAmount > 0 && discount > maxDiscountAmount) {
                discount = maxDiscountAmount;
            }
        } else {
            discount = discountValue;
        }

        if (discount > subtotal) {
            discount = subtotal;
        }
        return Math.round(discount);
    }

    /**
     * Tính toán số tiền giảm phí vận chuyển theo điều kiện giá trị đơn hàng (subtotal)
     * và áp dụng mức giảm lên phí vận chuyển (shippingFee).
     */
    public double calculateShippingDiscount(double subtotal, double shippingFee) {
        if (shippingFee <= 0 || validate(subtotal) != null) return 0;

        double discount = 0;
        if ("PERCENT".equalsIgnoreCase(discountType)) {
            discount = shippingFee * (discountValue / 100.0);
            if (maxDiscountAmount > 0 && discount > maxDiscountAmount) {
                discount = maxDiscountAmount;
            }
        } else {
            discount = discountValue;
        }

        if (discount > shippingFee) {
            discount = shippingFee;
        }
        return Math.round(discount);
    }
}
