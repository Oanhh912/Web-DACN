import json
import os

collection = {
    "info": {
        "_postman_id": "bookora-api-collection-2026",
        "name": "Bookora Website - Full API Collection",
        "description": "Bộ sưu tập API hoàn chỉnh của dự án Website Bán Sách Bookora dành cho kiểm thử trên Postman.\n\nBiến môi trường mặc định:\n- baseUrl: http://localhost:8080\n\nHướng dẫn kiểm thử:\n1. Chạy API 'Đăng nhập (Admin)' hoặc 'Đăng nhập (Khách hàng)'.\n2. Postman sẽ tự động lưu Cookie 'BOOKSTORE_SESSION' để xác thực tất cả các API phía sau.",
        "schema": "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"
    },
    "variable": [
        {
            "key": "baseUrl",
            "value": "http://localhost:8080",
            "type": "string"
        }
    ],
    "item": [
        {
            "name": "1. Xác thực & Tài khoản (Auth & User)",
            "item": [
                {
                    "name": "Đăng nhập Khách hàng (oanh / 123456)",
                    "request": {
                        "method": "POST",
                        "header": [
                            {"key": "Content-Type", "value": "application/x-www-form-urlencoded"}
                        ],
                        "body": {
                            "mode": "urlencoded",
                            "urlencoded": [
                                {"key": "username", "value": "oanh", "type": "text"},
                                {"key": "password", "value": "123456", "type": "text"},
                                {"key": "remember", "value": "true", "type": "text"}
                            ]
                        },
                        "url": {"raw": "{{baseUrl}}/login", "host": ["{{baseUrl}}"], "path": ["login"]},
                        "description": "Đăng nhập tài khoản khách hàng. Postman sẽ tự động lưu cookie BOOKSTORE_SESSION."
                    }
                },
                {
                    "name": "Đăng nhập Quản trị viên (admin / 123456)",
                    "request": {
                        "method": "POST",
                        "header": [
                            {"key": "Content-Type", "value": "application/x-www-form-urlencoded"}
                        ],
                        "body": {
                            "mode": "urlencoded",
                            "urlencoded": [
                                {"key": "username", "value": "admin", "type": "text"},
                                {"key": "password", "value": "123456", "type": "text"},
                                {"key": "remember", "value": "true", "type": "text"}
                            ]
                        },
                        "url": {"raw": "{{baseUrl}}/login", "host": ["{{baseUrl}}"], "path": ["login"]},
                        "description": "Đăng nhập tài khoản Quản trị viên để test các API Admin."
                    }
                },
                {
                    "name": "Lấy thông tin tài khoản hiện tại (/api/me)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/me", "host": ["{{baseUrl}}"], "path": ["api", "me"]},
                        "description": "Kiểm tra thông tin tài khoản đang đăng nhập."
                    }
                },
                {
                    "name": "Kiểm tra email trùng (/api/check-email)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({"email": "oanh.nguyen@gmail.com"})
                        },
                        "url": {"raw": "{{baseUrl}}/api/check-email", "host": ["{{baseUrl}}"], "path": ["api", "check-email"]}
                    }
                },
                {
                    "name": "Đăng ký tài khoản mới (/register)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/x-www-form-urlencoded"}],
                        "body": {
                            "mode": "urlencoded",
                            "urlencoded": [
                                {"key": "username", "value": "testuser2026", "type": "text"},
                                {"key": "password", "value": "123456", "type": "text"},
                                {"key": "confirmPassword", "value": "123456", "type": "text"},
                                {"key": "fullName", "value": "Nguyen Van Test", "type": "text"},
                                {"key": "email", "value": "testuser2026@gmail.com", "type": "text"},
                                {"key": "phone", "value": "0987654321", "type": "text"}
                            ]
                        },
                        "url": {"raw": "{{baseUrl}}/register", "host": ["{{baseUrl}}"], "path": ["register"]}
                    }
                },
                {
                    "name": "Đăng xuất (/logout)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/logout", "host": ["{{baseUrl}}"], "path": ["logout"]}
                    }
                }
            ]
        },
        {
            "name": "2. Quên mật khẩu & OTP (Forgot Password)",
            "item": [
                {
                    "name": "1. Gửi OTP quên mật khẩu",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({"email": "oanh.nguyen@gmail.com"})
                        },
                        "url": {"raw": "{{baseUrl}}/api/forgot-password/send-otp", "host": ["{{baseUrl}}"], "path": ["api", "forgot-password", "send-otp"]}
                    }
                },
                {
                    "name": "2. Xác thực OTP quên mật khẩu",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({"email": "oanh.nguyen@gmail.com", "otp": "123456"})
                        },
                        "url": {"raw": "{{baseUrl}}/api/forgot-password/verify-otp", "host": ["{{baseUrl}}"], "path": ["api", "forgot-password", "verify-otp"]}
                    }
                },
                {
                    "name": "3. Đặt lại mật khẩu mới",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "email": "oanh.nguyen@gmail.com",
                                "newPassword": "Password123@",
                                "confirmPassword": "Password123@"
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/forgot-password/reset-password", "host": ["{{baseUrl}}"], "path": ["api", "forgot-password", "reset-password"]}
                    }
                }
            ]
        },
        {
            "name": "3. Sách & Tìm kiếm (Books & Catalog)",
            "item": [
                {
                    "name": "Lấy danh sách tất cả sách (/api/books)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/books", "host": ["{{baseUrl}}"], "path": ["api", "books"]}
                    }
                },
                {
                    "name": "Tìm kiếm sách theo từ khóa (?q=Nhà Giả Kim)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/books?q=Nh%C3%A0%20Gi%E1%BA%A3%20Kim",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "books"],
                            "query": [{"key": "q", "value": "Nhà Giả Kim"}]
                        }
                    }
                },
                {
                    "name": "Lọc sách theo thể loại & giá (?category=Văn học&maxPrice=100000)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/books?category=V%C4%83n%20h%E1%BB%8Dc&maxPrice=100000",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "books"],
                            "query": [
                                {"key": "category", "value": "Văn học"},
                                {"key": "maxPrice", "value": "100000"}
                            ]
                        }
                    }
                },
                {
                    "name": "Lấy chi tiết 1 cuốn sách theo ID (?id=1)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/books?id=1",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "books"],
                            "query": [{"key": "id", "value": "1"}]
                        }
                    }
                },
                {
                    "name": "Danh sách sách bán chạy (/api/bestseller)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/bestseller", "host": ["{{baseUrl}}"], "path": ["api", "bestseller"]}
                    }
                },
                {
                    "name": "Gợi ý tìm kiếm autocomplete (/api/suggestions?q=Code)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/suggestions?q=Code",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "suggestions"],
                            "query": [{"key": "q", "value": "Code"}]
                        }
                    }
                }
            ]
        },
        {
            "name": "4. Giỏ hàng & Yêu thích (Cart & Wishlist)",
            "item": [
                {
                    "name": "Lấy giỏ hàng của tài khoản (/api/cart)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/cart", "host": ["{{baseUrl}}"], "path": ["api", "cart"]}
                    }
                },
                {
                    "name": "Cập nhật / Đồng bộ giỏ hàng (/api/cart)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps([
                                {"id": 1, "code": "MS001", "title": "Nhà Giả Kim (The Alchemist)", "price": 79000, "quantity": 2, "image": "https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=500"},
                                {"id": 2, "code": "MS002", "title": "Đắc Nhân Tâm", "price": 88000, "quantity": 1, "image": "https://images.unsplash.com/photo-1512820790803-83ca734da794?w=500"}
                            ])
                        },
                        "url": {"raw": "{{baseUrl}}/api/cart", "host": ["{{baseUrl}}"], "path": ["api", "cart"]}
                    }
                },
                {
                    "name": "Lấy danh sách yêu thích (/api/wishlist)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/wishlist", "host": ["{{baseUrl}}"], "path": ["api", "wishlist"]}
                    }
                },
                {
                    "name": "Thêm/Hủy yêu thích sách (/api/wishlist/toggle)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({"bookId": 1})
                        },
                        "url": {"raw": "{{baseUrl}}/api/wishlist/toggle", "host": ["{{baseUrl}}"], "path": ["api", "wishlist", "toggle"]}
                    }
                }
            ]
        },
        {
            "name": "5. Đặt hàng & Thanh toán (Checkout & Orders)",
            "item": [
                {
                    "name": "Lấy thông tin Checkout & Danh sách địa chỉ (/api/checkout/info)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/checkout/info", "host": ["{{baseUrl}}"], "path": ["api", "checkout", "info"]}
                    }
                },
                {
                    "name": "Thêm địa chỉ nhận hàng mới (/api/checkout/address)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "recipientName": "Hoàng Oanh",
                                "phone": "0912345678",
                                "addressDetail": "Số 10 Phạm Văn Bạch",
                                "province": "Hà Nội",
                                "district": "Quận Cầu Giấy",
                                "ward": "Phường Dịch Vọng Hậu",
                                "isDefault": True
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/checkout/address", "host": ["{{baseUrl}}"], "path": ["api", "checkout", "address"]}
                    }
                },
                {
                    "name": "Kiểm tra mã giảm giá (/api/checkout/validate-voucher)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({"code": "BOOKORA2026", "subtotal": 240000})
                        },
                        "url": {"raw": "{{baseUrl}}/api/checkout/validate-voucher", "host": ["{{baseUrl}}"], "path": ["api", "checkout", "validate-voucher"]}
                    }
                },
                {
                    "name": "Đặt hàng COD tiền mặt (/api/checkout/place-order)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "addressId": 1,
                                "paymentMethod": "COD",
                                "voucherCode": "BOOKORA2026",
                                "note": "Giao hàng giờ hành chính",
                                "isBuyNow": False,
                                "items": [
                                    {"bookId": 1, "quantity": 1},
                                    {"bookId": 2, "quantity": 1}
                                ]
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/checkout/place-order", "host": ["{{baseUrl}}"], "path": ["api", "checkout", "place-order"]}
                    }
                },
                {
                    "name": "Tạo yêu cầu thanh toán Online VietQR (/api/checkout/place-order)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "addressId": 1,
                                "paymentMethod": "ONLINE",
                                "voucherCode": "",
                                "note": "Thanh toán chuyển khoản VietQR",
                                "isBuyNow": True,
                                "items": [
                                    {"bookId": 1, "quantity": 1}
                                ]
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/checkout/place-order", "host": ["{{baseUrl}}"], "path": ["api", "checkout", "place-order"]}
                    }
                },
                {
                    "name": "Xác nhận thanh toán Online thành công (/api/payment/confirm-online)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "action": "SUCCESS",
                                "addressId": 1,
                                "voucherCode": "",
                                "note": "Đã chuyển khoản VietQR",
                                "isBuyNow": True,
                                "items": [
                                    {"bookId": 1, "quantity": 1}
                                ]
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/payment/confirm-online", "host": ["{{baseUrl}}"], "path": ["api", "payment", "confirm-online"]}
                    }
                },
                {
                    "name": "Xem lịch sử đơn hàng của tôi (/api/orders/my-orders)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/orders/my-orders", "host": ["{{baseUrl}}"], "path": ["api", "orders", "my-orders"]}
                    }
                },
                {
                    "name": "Chi tiết đơn hàng theo mã (/api/orders/detail?code=...)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/orders/detail?code=ORD-20260925-1001",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "orders", "detail"],
                            "query": [{"key": "code", "value": "ORD-20260925-1001"}]
                        }
                    }
                },
                {
                    "name": "Khách hàng hủy đơn hàng (/api/orders/cancel)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "orderCode": "ORD-20260928-1003",
                                "reason": "Muốn thay đổi địa chỉ nhận hàng"
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/orders/cancel", "host": ["{{baseUrl}}"], "path": ["api", "orders", "cancel"]}
                    }
                }
            ]
        },
        {
            "name": "6. Đánh giá sách (Reviews)",
            "item": [
                {
                    "name": "Lấy danh sách đánh giá của sách (/api/reviews?bookId=1)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/reviews?bookId=1",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "reviews"],
                            "query": [{"key": "bookId", "value": "1"}]
                        }
                    }
                },
                {
                    "name": "Kiểm tra quyền gửi đánh giá (/api/reviews/eligible?bookId=1)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/reviews/eligible?bookId=1",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "reviews", "eligible"],
                            "query": [{"key": "bookId", "value": "1"}]
                        }
                    }
                },
                {
                    "name": "Gửi đánh giá sản phẩm (/api/reviews)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "bookId": 1,
                                "rating": 5,
                                "content": "Sách in đẹp, giấy xốp nhẹ, bọc chống sốc cẩn thận. Rất hài lòng!"
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/reviews", "host": ["{{baseUrl}}"], "path": ["api", "reviews"]}
                    }
                }
            ]
        },
        {
            "name": "7. Trợ lý Chatbot AI (AI Assistant)",
            "item": [
                {
                    "name": "Gửi câu hỏi cho Chatbot AI (/api/chatbot)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "message": "Tôi muốn tìm sách văn học dưới 100 nghìn",
                                "sessionCode": "session_sample_123"
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/chatbot", "host": ["{{baseUrl}}"], "path": ["api", "chatbot"]}
                    }
                },
                {
                    "name": "Test Chatbot TH1: Câu hỏi rỗng (/api/chatbot)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "message": "   "
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/chatbot", "host": ["{{baseUrl}}"], "path": ["api", "chatbot"]}
                    }
                },
                {
                    "name": "Lấy lịch sử hội thoại Chatbot (/api/chatbot/session)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/chatbot/session?sessionCode=session_sample_123&guestId=guest_123",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "chatbot", "session"],
                            "query": [
                                {"key": "sessionCode", "value": "session_sample_123"},
                                {"key": "guestId", "value": "guest_123"}
                            ]
                        }
                    }
                }
            ]
        },
        {
            "name": "8. Quản trị viên - Quản lý Sách (Admin Books)",
            "item": [
                {
                    "name": "Admin: Lấy danh sách quản lý sách (/api/admin/books)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/admin/books", "host": ["{{baseUrl}}"], "path": ["api", "admin", "books"]}
                    }
                },
                {
                    "name": "Admin: Chi tiết sách theo ID (/api/admin/books/detail?id=1)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/admin/books/detail?id=1",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "admin", "books", "detail"],
                            "query": [{"key": "id", "value": "1"}]
                        }
                    }
                },
                {
                    "name": "Admin: Kiểm tra mã sách trùng (/api/admin/books/check-code?code=MS001)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/admin/books/check-code?code=MS001",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "admin", "books", "check-code"],
                            "query": [{"key": "code", "value": "MS001"}]
                        }
                    }
                },
                {
                    "name": "Admin: Thêm sách mới (/api/admin/books/add)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "code": "MS_TEST_999",
                                "title": "Sách Thử Nghiệm API Postman",
                                "author": "Tác Giả Mẫu",
                                "publisher": "NXB Tri Thức",
                                "price": 99000,
                                "originalPrice": 120000,
                                "category": "Công nghệ",
                                "stock": 50,
                                "image": "https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=500",
                                "description": "Mô tả cuốn sách mẫu",
                                "promotion": "Tặng bookmark",
                                "isBestSeller": False,
                                "publishYear": 2026,
                                "pageCount": 300,
                                "weight": 400,
                                "dimensions": "20 x 14 x 2 cm",
                                "coverFormat": "Bìa Mềm"
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/admin/books/add", "host": ["{{baseUrl}}"], "path": ["api", "admin", "books", "add"]}
                    }
                },
                {
                    "name": "Admin: Cập nhật tồn kho nhanh (/api/admin/books/update-stock)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({"bookId": 1, "stock": 40})
                        },
                        "url": {"raw": "{{baseUrl}}/api/admin/books/update-stock", "host": ["{{baseUrl}}"], "path": ["api", "admin", "books", "update-stock"]}
                    }
                },
                {
                    "name": "Admin: Xóa / Ngừng kinh doanh sách (/api/admin/books/delete)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({"id": 1, "force": False})
                        },
                        "url": {"raw": "{{baseUrl}}/api/admin/books/delete", "host": ["{{baseUrl}}"], "path": ["api", "admin", "books", "delete"]}
                    }
                }
            ]
        },
        {
            "name": "9. Quản trị viên - Quản lý Đơn hàng (Admin Orders)",
            "item": [
                {
                    "name": "Admin: Lấy danh sách tất cả đơn hàng (/api/admin/orders)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/admin/orders", "host": ["{{baseUrl}}"], "path": ["api", "admin", "orders"]}
                    }
                },
                {
                    "name": "Admin: Chi tiết đơn hàng (/api/admin/orders/detail?id=101)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {
                            "raw": "{{baseUrl}}/api/admin/orders/detail?id=101",
                            "host": ["{{baseUrl}}"],
                            "path": ["api", "admin", "orders", "detail"],
                            "query": [{"key": "id", "value": "101"}]
                        }
                    }
                },
                {
                    "name": "Admin: Xác nhận đơn hàng (/api/admin/orders/confirm)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({"orderId": 103})
                        },
                        "url": {"raw": "{{baseUrl}}/api/admin/orders/confirm", "host": ["{{baseUrl}}"], "path": ["api", "admin", "orders", "confirm"]}
                    }
                },
                {
                    "name": "Admin: Cập nhật trạng thái đơn hàng (/api/admin/orders/update-status)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({
                                "orderId": 101,
                                "status": "HOAN_THANH",
                                "paymentStatus": "PAID"
                            })
                        },
                        "url": {"raw": "{{baseUrl}}/api/admin/orders/update-status", "host": ["{{baseUrl}}"], "path": ["api", "admin", "orders", "update-status"]}
                    }
                }
            ]
        },
        {
            "name": "10. Quản trị viên - Khách hàng, Thể loại & Báo cáo",
            "item": [
                {
                    "name": "Admin: Danh sách khách hàng (/api/admin/customers)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/admin/customers", "host": ["{{baseUrl}}"], "path": ["api", "admin", "customers"]}
                    }
                },
                {
                    "name": "Admin: Khóa/Mở khóa tài khoản khách (/api/admin/customers/status)",
                    "request": {
                        "method": "POST",
                        "header": [{"key": "Content-Type", "value": "application/json"}],
                        "body": {
                            "mode": "raw",
                            "raw": json.dumps({"username": "khachhang", "status": "ACTIVE"})
                        },
                        "url": {"raw": "{{baseUrl}}/api/admin/customers/status", "host": ["{{baseUrl}}"], "path": ["api", "admin", "customers", "status"]}
                    }
                },
                {
                    "name": "Admin: Danh sách thể loại sách (/api/admin/categories)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/admin/categories", "host": ["{{baseUrl}}"], "path": ["api", "admin", "categories"]}
                    }
                },
                {
                    "name": "Admin: Danh sách mã giảm giá & Khuyến mãi (/api/admin/promotions)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/admin/promotions", "host": ["{{baseUrl}}"], "path": ["api", "admin", "promotions"]}
                    }
                },
                {
                    "name": "Admin: Danh sách đánh giá để duyệt (/api/admin/reviews)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/admin/reviews", "host": ["{{baseUrl}}"], "path": ["api", "admin", "reviews"]}
                    }
                },
                {
                    "name": "Admin: Thống kê & Báo cáo doanh thu (/api/admin/reports)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/admin/reports", "host": ["{{baseUrl}}"], "path": ["api", "admin", "reports"]}
                    }
                },
                {
                    "name": "Admin: Danh sách tri thức Chatbot AI (/api/admin/chatbot/content)",
                    "request": {
                        "method": "GET",
                        "header": [],
                        "url": {"raw": "{{baseUrl}}/api/admin/chatbot/content", "host": ["{{baseUrl}}"], "path": ["api", "admin", "chatbot", "content"]}
                    }
                }
            ]
        }
    ]
}

out_path = os.path.join(r"E:\Web DACN", "Bookora_Postman_Collection.json")
with open(out_path, "w", encoding="utf-8") as f:
    json.dump(collection, f, ensure_ascii=False, indent=2)

print(f"Postman collection created at: {out_path}")
