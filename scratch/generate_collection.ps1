$collection = @{
    info = @{
        _postman_id = "bookora-api-collection-2026"
        name = "Bookora Website - Full API Collection"
        description = "Bo suu tap API hoan chinh cua du an Website Ban Sach Bookora danh cho kiem thu tren Postman.`n`nBien moi truong mac dinh:`n- baseUrl: http://localhost:8080`n`nHuong dan kiem thu:`n1. Chay API 'Dang nhap' (Admin hoac Khach hang).`n2. Postman se tu dong luu Cookie 'BOOKSTORE_SESSION' de xac thuc tat ca cac API phia sau."
        schema = "https://schema.getpostman.com/json/collection/v2.1.0/collection.json"
    }
    variable = @(
        @{
            key = "baseUrl"
            value = "http://localhost:8080"
            type = "string"
        }
    )
    item = @(
        @{
            name = "1. Xac thuc & Tai khoan (Auth & User)"
            item = @(
                @{
                    name = "Dang nhap Khach hang (oanh / 123456)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/x-www-form-urlencoded" })
                        body = @{
                            mode = "urlencoded"
                            urlencoded = @(
                                @{ key = "username"; value = "oanh"; type = "text" },
                                @{ key = "password"; value = "123456"; type = "text" },
                                @{ key = "remember"; value = "true"; type = "text" }
                            )
                        }
                        url = @{ raw = "{{baseUrl}}/login"; host = @("{{baseUrl}}"); path = @("login") }
                        description = "Dang nhap tai khoan khach hang. Postman tu dong luu Cookie BOOKSTORE_SESSION."
                    }
                },
                @{
                    name = "Dang nhap Quan tri vien (admin / 123456)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/x-www-form-urlencoded" })
                        body = @{
                            mode = "urlencoded"
                            urlencoded = @(
                                @{ key = "username"; value = "admin"; type = "text" },
                                @{ key = "password"; value = "123456"; type = "text" },
                                @{ key = "remember"; value = "true"; type = "text" }
                            )
                        }
                        url = @{ raw = "{{baseUrl}}/login"; host = @("{{baseUrl}}"); path = @("login") }
                        description = "Dang nhap tai khoan Quan tri vien de kiem thu cac API /api/admin/*"
                    }
                },
                @{
                    name = "Lay thong tin tai khoan hien tai (/api/me)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/me"; host = @("{{baseUrl}}"); path = @("api", "me") }
                    }
                },
                @{
                    name = "Kiem tra email da ton tai chua (/api/check-email)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"email":"oanh.nguyen@gmail.com"}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/check-email"; host = @("{{baseUrl}}"); path = @("api", "check-email") }
                    }
                },
                @{
                    name = "Dang ky tai khoan moi (/register)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/x-www-form-urlencoded" })
                        body = @{
                            mode = "urlencoded"
                            urlencoded = @(
                                @{ key = "username"; value = "testuser2026"; type = "text" },
                                @{ key = "password"; value = "123456"; type = "text" },
                                @{ key = "confirmPassword"; value = "123456"; type = "text" },
                                @{ key = "fullName"; value = "Nguyen Van Test"; type = "text" },
                                @{ key = "email"; value = "testuser2026@gmail.com"; type = "text" },
                                @{ key = "phone"; value = "0987654321"; type = "text" }
                            )
                        }
                        url = @{ raw = "{{baseUrl}}/register"; host = @("{{baseUrl}}"); path = @("register") }
                    }
                },
                @{
                    name = "Dang xuat (/logout)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/logout"; host = @("{{baseUrl}}"); path = @("logout") }
                    }
                }
            )
        },
        @{
            name = "2. Quen mat khau & OTP (Forgot Password)"
            item = @(
                @{
                    name = "1. Gui OTP quen mat khau"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"email":"oanh.nguyen@gmail.com"}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/forgot-password/send-otp"; host = @("{{baseUrl}}"); path = @("api", "forgot-password", "send-otp") }
                    }
                },
                @{
                    name = "2. Xac thuc ma OTP"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"email":"oanh.nguyen@gmail.com","otp":"123456"}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/forgot-password/verify-otp"; host = @("{{baseUrl}}"); path = @("api", "forgot-password", "verify-otp") }
                    }
                },
                @{
                    name = "3. Dat lai mat khau moi"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"email":"oanh.nguyen@gmail.com","newPassword":"Password123@","confirmPassword":"Password123@"}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/forgot-password/reset-password"; host = @("{{baseUrl}}"); path = @("api", "forgot-password", "reset-password") }
                    }
                }
            )
        },
        @{
            name = "3. Sach & Tim kiem (Books & Catalog)"
            item = @(
                @{
                    name = "Lay danh sach tat ca sach (/api/books)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/books"; host = @("{{baseUrl}}"); path = @("api", "books") }
                    }
                },
                @{
                    name = "Tim kiem sach theo tu khoa (?q=Nha Gia Kim)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/books?q=Nh%C3%A0%20Gi%E1%BA%A3%20Kim"; host = @("{{baseUrl}}"); path = @("api", "books"); query = @(@{ key = "q"; value = "Nhà Giả Kim" }) }
                    }
                },
                @{
                    name = "Loc sach theo the loai & muc gia (?category=Van hoc&maxPrice=100000)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{
                            raw = "{{baseUrl}}/api/books?category=V%C4%83n%20h%E1%BB%8Dc&maxPrice=100000"
                            host = @("{{baseUrl}}")
                            path = @("api", "books")
                            query = @(
                                @{ key = "category"; value = "Văn học" },
                                @{ key = "maxPrice"; value = "100000" }
                            )
                        }
                    }
                },
                @{
                    name = "Lay chi tiet 1 cuon sach theo ID (?id=1)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/books?id=1"; host = @("{{baseUrl}}"); path = @("api", "books"); query = @(@{ key = "id"; value = "1" }) }
                    }
                },
                @{
                    name = "Danh sach sach ban chay (/api/bestseller)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/bestseller"; host = @("{{baseUrl}}"); path = @("api", "bestseller") }
                    }
                },
                @{
                    name = "Goi y tim kiem autocomplete (/api/suggestions?q=Code)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/suggestions?q=Code"; host = @("{{baseUrl}}"); path = @("api", "suggestions"); query = @(@{ key = "q"; value = "Code" }) }
                    }
                }
            )
        },
        @{
            name = "4. Gio hang & Yeu thich (Cart & Wishlist)"
            item = @(
                @{
                    name = "Lay danh sach gio hang (/api/cart)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/cart"; host = @("{{baseUrl}}"); path = @("api", "cart") }
                    }
                },
                @{
                    name = "Cap nhat / Dong bo gio hang (/api/cart)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '[{"id":1,"code":"MS001","title":"Nhà Giả Kim (The Alchemist)","price":79000,"quantity":2,"image":"https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=500"}]'
                        }
                        url = @{ raw = "{{baseUrl}}/api/cart"; host = @("{{baseUrl}}"); path = @("api", "cart") }
                    }
                },
                @{
                    name = "Lay danh sach sach yeu thich (/api/wishlist)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/wishlist"; host = @("{{baseUrl}}"); path = @("api", "wishlist") }
                    }
                },
                @{
                    name = "Them / Bo sach yeu thich (/api/wishlist/toggle)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"bookId":1}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/wishlist/toggle"; host = @("{{baseUrl}}"); path = @("api", "wishlist", "toggle") }
                    }
                }
            )
        },
        @{
            name = "5. Dat hang & Thanh toan (Checkout & Orders)"
            item = @(
                @{
                    name = "Lay thong tin Checkout & So dia chi (/api/checkout/info)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/checkout/info"; host = @("{{baseUrl}}"); path = @("api", "checkout", "info") }
                    }
                },
                @{
                    name = "Them dia chi nhan hang moi (/api/checkout/address)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"recipientName":"Hoàng Oanh","phone":"0912345678","addressDetail":"Số 10 Phạm Văn Bạch","province":"Hà Nội","district":"Quận Cầu Giấy","ward":"Phường Dịch Vọng Hậu","isDefault":true}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/checkout/address"; host = @("{{baseUrl}}"); path = @("api", "checkout", "address") }
                    }
                },
                @{
                    name = "Kiem tra ma giam gia (/api/checkout/validate-voucher)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"code":"BOOKORA2026","subtotal":240000}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/checkout/validate-voucher"; host = @("{{baseUrl}}"); path = @("api", "checkout", "validate-voucher") }
                    }
                },
                @{
                    name = "Dat hang COD tien mat (/api/checkout/place-order)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"addressId":1,"paymentMethod":"COD","voucherCode":"BOOKORA2026","note":"Giao gio hanh chinh","isBuyNow":false,"items":[{"bookId":1,"quantity":1}]}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/checkout/place-order"; host = @("{{baseUrl}}"); path = @("api", "checkout", "place-order") }
                    }
                },
                @{
                    name = "Tao yeu cau thanh toan Online VietQR (/api/checkout/place-order)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"addressId":1,"paymentMethod":"ONLINE","voucherCode":"","note":"Chuyen khoan QR","isBuyNow":true,"items":[{"bookId":1,"quantity":1}]}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/checkout/place-order"; host = @("{{baseUrl}}"); path = @("api", "checkout", "place-order") }
                    }
                },
                @{
                    name = "Mo phong xac nhan thanh toan Online thanh cong (/api/payment/confirm-online)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"action":"SUCCESS","addressId":1,"voucherCode":"","note":"Da chuyen khoan","isBuyNow":true,"items":[{"bookId":1,"quantity":1}]}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/payment/confirm-online"; host = @("{{baseUrl}}"); path = @("api", "payment", "confirm-online") }
                    }
                },
                @{
                    name = "Xem danh sach don hang cua toi (/api/orders/my-orders)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/orders/my-orders"; host = @("{{baseUrl}}"); path = @("api", "orders", "my-orders") }
                    }
                },
                @{
                    name = "Xem chi tiet don hang theo ma (/api/orders/detail?code=...)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/orders/detail?code=ORD-20260925-1001"; host = @("{{baseUrl}}"); path = @("api", "orders", "detail"); query = @(@{ key = "code"; value = "ORD-20260925-1001" }) }
                    }
                },
                @{
                    name = "Khach hang huy don hang (/api/orders/cancel)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"orderCode":"ORD-20260928-1003","reason":"Muon doi sang cuon sach khac"}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/orders/cancel"; host = @("{{baseUrl}}"); path = @("api", "orders", "cancel") }
                    }
                }
            )
        },
        @{
            name = "6. Danh gia san pham (Reviews)"
            item = @(
                @{
                    name = "Lay danh sach danh gia cua sach (/api/reviews?bookId=1)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/reviews?bookId=1"; host = @("{{baseUrl}}"); path = @("api", "reviews"); query = @(@{ key = "bookId"; value = "1" }) }
                    }
                },
                @{
                    name = "Kiem tra du dieu kien danh gia (/api/reviews/eligible?bookId=1)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/reviews/eligible?bookId=1"; host = @("{{baseUrl}}"); path = @("api", "reviews", "eligible"); query = @(@{ key = "bookId"; value = "1" }) }
                    }
                },
                @{
                    name = "Gui danh gia san pham (/api/reviews)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"bookId":1,"rating":5,"content":"Sach in dep, noi dung rat y nghia va truyen cam hung!"}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/reviews"; host = @("{{baseUrl}}"); path = @("api", "reviews") }
                    }
                }
            )
        },
        @{
            name = "7. Tro ly Chatbot AI (AI Assistant)"
            item = @(
                @{
                    name = "Gui cau hoi cho Chatbot AI (/api/chatbot)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"message":"Toi muon tim sach van hoc duoi 100 nghin","sessionCode":"session_sample_123"}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/chatbot"; host = @("{{baseUrl}}"); path = @("api", "chatbot") }
                    }
                },
                @{
                    name = "Test Chatbot TH1: Cau hoi rong (/api/chatbot)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"message":"   "}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/chatbot"; host = @("{{baseUrl}}"); path = @("api", "chatbot") }
                    }
                },
                @{
                    name = "Lay lich su hoi thoai Chatbot (/api/chatbot/session)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/chatbot/session?sessionCode=session_sample_123&guestId=guest_123"; host = @("{{baseUrl}}"); path = @("api", "chatbot", "session"); query = @(@{ key = "sessionCode"; value = "session_sample_123" }, @{ key = "guestId"; value = "guest_123" }) }
                    }
                }
            )
        },
        @{
            name = "8. Quan tri vien - Quan ly Sach (Admin Books)"
            item = @(
                @{
                    name = "Admin: Lay danh sach quan ly sach (/api/admin/books)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/books"; host = @("{{baseUrl}}"); path = @("api", "admin", "books") }
                    }
                },
                @{
                    name = "Admin: Chi tiet sach (/api/admin/books/detail?id=1)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/books/detail?id=1"; host = @("{{baseUrl}}"); path = @("api", "admin", "books", "detail"); query = @(@{ key = "id"; value = "1" }) }
                    }
                },
                @{
                    name = "Admin: Kiem tra ma sach trung (/api/admin/books/check-code?code=MS001)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/books/check-code?code=MS001"; host = @("{{baseUrl}}"); path = @("api", "admin", "books", "check-code"); query = @(@{ key = "code"; value = "MS001" }) }
                    }
                },
                @{
                    name = "Admin: Them sach moi (/api/admin/books/add)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"code":"MS_POSTMAN_01","title":"Sách Mới Test Postman","author":"Tác Giả Postman","publisher":"NXB Tri Thức","price":99000,"originalPrice":120000,"category":"Công nghệ","stock":50,"image":"https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=500","description":"Mô tả test","promotion":"Tặng bookmark","isBestSeller":false,"publishYear":2026,"pageCount":300,"weight":400,"dimensions":"20 x 14 x 2 cm","coverFormat":"Bìa Mềm"}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/admin/books/add"; host = @("{{baseUrl}}"); path = @("api", "admin", "books", "add") }
                    }
                },
                @{
                    name = "Admin: Cap nhat ton kho (/api/admin/books/update-stock)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"bookId":1,"stock":40}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/admin/books/update-stock"; host = @("{{baseUrl}}"); path = @("api", "admin", "books", "update-stock") }
                    }
                },
                @{
                    name = "Admin: Kiem tra co the xoa sach khong (/api/admin/books/check-delete?id=1)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/books/check-delete?id=1"; host = @("{{baseUrl}}"); path = @("api", "admin", "books", "check-delete"); query = @(@{ key = "id"; value = "1" }) }
                    }
                },
                @{
                    name = "Admin: Xoa / Ngung kinh doanh sach (/api/admin/books/delete)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"id":1,"force":false}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/admin/books/delete"; host = @("{{baseUrl}}"); path = @("api", "admin", "books", "delete") }
                    }
                }
            )
        },
        @{
            name = "9. Quan tri vien - Quan ly Don hang (Admin Orders)"
            item = @(
                @{
                    name = "Admin: Danh sach tat ca don hang (/api/admin/orders)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/orders"; host = @("{{baseUrl}}"); path = @("api", "admin", "orders") }
                    }
                },
                @{
                    name = "Admin: Chi tiet don hang (/api/admin/orders/detail?id=101)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/orders/detail?id=101"; host = @("{{baseUrl}}"); path = @("api", "admin", "orders", "detail"); query = @(@{ key = "id"; value = "101" }) }
                    }
                },
                @{
                    name = "Admin: Xac nhan don hang (/api/admin/orders/confirm)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"orderId":103}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/admin/orders/confirm"; host = @("{{baseUrl}}"); path = @("api", "admin", "orders", "confirm") }
                    }
                },
                @{
                    name = "Admin: Cap nhat trang thai don (/api/admin/orders/update-status)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"orderId":101,"status":"HOAN_THANH","paymentStatus":"PAID"}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/admin/orders/update-status"; host = @("{{baseUrl}}"); path = @("api", "admin", "orders", "update-status") }
                    }
                }
            )
        },
        @{
            name = "10. Quan tri vien - Khach hang, The loai, Khuyen mai & Bao cao"
            item = @(
                @{
                    name = "Admin: Danh sach khach hang (/api/admin/customers)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/customers"; host = @("{{baseUrl}}"); path = @("api", "admin", "customers") }
                    }
                },
                @{
                    name = "Admin: Khoa / Kich hoat tai khoan khach (/api/admin/customers/status)"
                    request = @{
                        method = "POST"
                        header = @(@{ key = "Content-Type"; value = "application/json" })
                        body = @{
                            mode = "raw"
                            raw = '{"username":"khachhang","status":"ACTIVE"}'
                        }
                        url = @{ raw = "{{baseUrl}}/api/admin/customers/status"; host = @("{{baseUrl}}"); path = @("api", "admin", "customers", "status") }
                    }
                },
                @{
                    name = "Admin: Danh sach the loai (/api/admin/categories)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/categories"; host = @("{{baseUrl}}"); path = @("api", "admin", "categories") }
                    }
                },
                @{
                    name = "Admin: Danh sach khuyen mai (/api/admin/promotions)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/promotions"; host = @("{{baseUrl}}"); path = @("api", "admin", "promotions") }
                    }
                },
                @{
                    name = "Admin: Danh sach danh gia de duyet (/api/admin/reviews)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/reviews"; host = @("{{baseUrl}}"); path = @("api", "admin", "reviews") }
                    }
                },
                @{
                    name = "Admin: Thong ke bao cao doanh thu (/api/admin/reports)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/reports"; host = @("{{baseUrl}}"); path = @("api", "admin", "reports") }
                    }
                },
                @{
                    name = "Admin: Danh sach tri thuc Chatbot (/api/admin/chatbot/content)"
                    request = @{
                        method = "GET"
                        header = @()
                        url = @{ raw = "{{baseUrl}}/api/admin/chatbot/content"; host = @("{{baseUrl}}"); path = @("api", "admin", "chatbot", "content") }
                    }
                }
            )
        }
    )
}

$json = $collection | ConvertTo-Json -Depth 10
$destPath = "E:\Web DACN\Bookora_Postman_Collection.json"
[System.IO.File]::WriteAllText($destPath, $json, [System.Text.Encoding]::UTF8)
Write-Host "Postman collection generated successfully at: $destPath"
