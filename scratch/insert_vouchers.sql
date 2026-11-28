INSERT INTO ma_giam_gia (code, title, description, discount_type, discount_value, min_order_amount, max_discount_amount, start_date, end_date, is_active, usage_limit, used_count)
VALUES 
('BTSPN35', 'Ưu đãi đặc biệt giảm 35.000đ', 'Giảm trực tiếp 35.000đ cho đơn từ 400.000đ', 'FIXED', 35000, 400000, 0, '2026-01-01', '2026-12-31', 1, 500, 0),
('BTSPN25', 'Ưu đãi đặc biệt giảm 25.000đ', 'Giảm trực tiếp 25.000đ cho đơn từ 300.000đ', 'FIXED', 25000, 300000, 0, '2026-01-01', '2026-12-31', 1, 500, 0),
('BTSPN50', 'Ưu đãi đặc biệt giảm 50.000đ', 'Giảm trực tiếp 50.000đ cho đơn từ 500.000đ', 'FIXED', 50000, 500000, 0, '2026-01-01', '2026-12-31', 1, 500, 0),
('FREESHIP29K', 'Miễn phí vận chuyển 29.000đ', 'Giảm 29.000đ phí giao hàng cho đơn từ 400.000đ', 'FIXED', 29000, 400000, 0, '2026-01-01', '2026-12-31', 1, 500, 0)
ON DUPLICATE KEY UPDATE end_date = '2026-12-31', is_active = 1;
