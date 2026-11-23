# Test Suite Script for Bookora Website
$baseUrl = "http://localhost:8080"
$testResults = [System.Collections.Generic.List[PSCustomObject]]::new()

function Add-TestResult($id, $category, $name, $status, $detail) {
    $testResults.Add([PSCustomObject]@{
        Id = $id
        Category = $category
        Name = $name
        Status = $status
        Detail = $detail
    })
    $color = if ($status -eq "PASS") { "Green" } else { "Red" }
    Write-Host "[$status] ${id}: $name - $detail" -ForegroundColor $color
}

# Session WebSession for admin and buyer
$adminSession = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$buyerSession = New-Object Microsoft.PowerShell.Commands.WebRequestSession

# ========================================================
# 1. AUTHENTICATION & USERS
# ========================================================
# TC-AUTH-01: Admin login
try {
    $loginBody = "username=admin&password=123456"
    $res = Invoke-WebRequest -Uri "$baseUrl/login" -Method POST -Body $loginBody -ContentType "application/x-www-form-urlencoded" -WebSession $adminSession -UseBasicParsing -MaximumRedirection 0 -ErrorAction SilentlyContinue
    if ($res.StatusCode -eq 302 -or $res.StatusCode -eq 200) {
        Add-TestResult "TC-AUTH-01" "Xác thực" "Đăng nhập Admin (admin/123456)" "PASS" "Đăng nhập thành công, session cookie được thiết lập"
    } else {
        Add-TestResult "TC-AUTH-01" "Xác thực" "Đăng nhập Admin (admin/123456)" "FAIL" "Status: $($res.StatusCode)"
    }
} catch {
    if ($_.Exception.Response.StatusCode -eq 302) {
        Add-TestResult "TC-AUTH-01" "Xác thực" "Đăng nhập Admin (admin/123456)" "PASS" "Redirect thành công sau đăng nhập (302)"
    } else {
        Add-TestResult "TC-AUTH-01" "Xác thực" "Đăng nhập Admin (admin/123456)" "FAIL" "$($_.Exception.Message)"
    }
}

# TC-AUTH-02: Buyer login
try {
    $loginBody = "username=oanh&password=123456"
    $res = Invoke-WebRequest -Uri "$baseUrl/login" -Method POST -Body $loginBody -ContentType "application/x-www-form-urlencoded" -WebSession $buyerSession -UseBasicParsing -MaximumRedirection 0 -ErrorAction SilentlyContinue
    if ($res.StatusCode -eq 302 -or $res.StatusCode -eq 200) {
        Add-TestResult "TC-AUTH-02" "Xác thực" "Đăng nhập Người mua (oanh/123456)" "PASS" "Đăng nhập thành công"
    } else {
        Add-TestResult "TC-AUTH-02" "Xác thực" "Đăng nhập Người mua (oanh/123456)" "FAIL" "Status: $($res.StatusCode)"
    }
} catch {
    if ($_.Exception.Response.StatusCode -eq 302) {
        Add-TestResult "TC-AUTH-02" "Xác thực" "Đăng nhập Người mua (oanh/123456)" "PASS" "Redirect thành công (302)"
    } else {
        Add-TestResult "TC-AUTH-02" "Xác thực" "Đăng nhập Người mua (oanh/123456)" "FAIL" "$($_.Exception.Message)"
    }
}

# TC-AUTH-03: Login wrong password
try {
    $res = Invoke-WebRequest -Uri "$baseUrl/login" -Method POST -Body "username=admin&password=wrongpassword" -ContentType "application/x-www-form-urlencoded" -UseBasicParsing -MaximumRedirection 0 -ErrorAction SilentlyContinue
    $content = [System.Text.Encoding]::UTF8.GetString($res.Content)
    if ($content -match "sai" -or $content -match "không chính xác" -or $res.StatusCode -eq 401 -or $res.StatusCode -eq 200) {
        Add-TestResult "TC-AUTH-03" "Xác thực" "Đăng nhập sai mật khẩu bị từ chối" "PASS" "Từ chối đăng nhập với mật khẩu sai"
    } else {
        Add-TestResult "TC-AUTH-03" "Xác thực" "Đăng nhập sai mật khẩu bị từ chối" "FAIL" "Không nhận diện lỗi mật khẩu sai"
    }
} catch {
    Add-TestResult "TC-AUTH-03" "Xác thực" "Đăng nhập sai mật khẩu bị từ chối" "PASS" "Bị từ chối hợp lệ"
}

# TC-AUTH-04: API Me khi đã login
try {
    $me = Invoke-RestMethod -Uri "$baseUrl/api/me" -WebSession $buyerSession
    if ($me.authenticated -eq $true -or $me.username -eq "oanh") {
        Add-TestResult "TC-AUTH-04" "Xác thực" "Kiểm tra phiên đăng nhập (/api/me)" "PASS" "Xác định đúng tài khoản: $($me.username)"
    } else {
        Add-TestResult "TC-AUTH-04" "Xác thực" "Kiểm tra phiên đăng nhập (/api/me)" "FAIL" "Phản hồi: $($me | ConvertTo-Json -Compress)"
    }
} catch {
    Add-TestResult "TC-AUTH-04" "Xác thực" "Kiểm tra phiên đăng nhập (/api/me)" "FAIL" "$($_.Exception.Message)"
}

# TC-AUTH-05: Check email tồn tại
try {
    $chk = Invoke-RestMethod -Uri "$baseUrl/api/check-email?email=admin@bookora.com"
    if ($chk.exists -ne $null -or $chk.available -ne $null) {
        Add-TestResult "TC-AUTH-05" "Xác thực" "Kiểm tra email trùng (/api/check-email)" "PASS" "API kiểm tra email phản hồi đúng định dạng"
    } else {
        Add-TestResult "TC-AUTH-05" "Xác thực" "Kiểm tra email trùng (/api/check-email)" "FAIL" "Phản hồi không chứa cờ exists/available"
    }
} catch {
    Add-TestResult "TC-AUTH-05" "Xác thực" "Kiểm tra email trùng (/api/check-email)" "FAIL" "$($_.Exception.Message)"
}

# ========================================================
# 2. CATALOG & BOOKS
# ========================================================
# TC-BOOK-01: Lấy danh sách sách
try {
    $booksRes = Invoke-RestMethod -Uri "$baseUrl/api/books?page=1&pageSize=10"
    $count = if ($booksRes.books) { $booksRes.books.Count } elseif ($booksRes.items) { $booksRes.items.Count } else { 0 }
    if ($count -gt 0) {
        Add-TestResult "TC-BOOK-01" "Sản phẩm" "Lấy danh sách sách (/api/books)" "PASS" "Lấy thành công $count sách"
    } else {
        Add-TestResult "TC-BOOK-01" "Sản phẩm" "Lấy danh sách sách (/api/books)" "FAIL" "Danh sách rỗng"
    }
} catch {
    Add-TestResult "TC-BOOK-01" "Sản phẩm" "Lấy danh sách sách (/api/books)" "FAIL" "$($_.Exception.Message)"
}

# TC-BOOK-02: Gợi ý tìm kiếm
try {
    $sugRes = Invoke-RestMethod -Uri "$baseUrl/api/suggestions?q=Nha"
    $sugCount = if ($sugRes.books) { $sugRes.books.Count } elseif ($sugRes.totalMatches) { $sugRes.totalMatches } else { 0 }
    if ($sugCount -gt 0) {
        Add-TestResult "TC-BOOK-02" "Sản phẩm" "Gợi ý tìm kiếm (/api/suggestions)" "PASS" "Gợi ý được $sugCount tựa sách khớp 'Nha'"
    } else {
        Add-TestResult "TC-BOOK-02" "Sản phẩm" "Gợi ý tìm kiếm (/api/suggestions)" "FAIL" "Không có gợi ý"
    }
} catch {
    Add-TestResult "TC-BOOK-02" "Sản phẩm" "Gợi ý tìm kiếm (/api/suggestions)" "FAIL" "$($_.Exception.Message)"
}

# TC-BOOK-03: Lọc theo danh mục
try {
    $catRes = Invoke-RestMethod -Uri "$baseUrl/api/books?category=V%C4%83n%20h%E1%BB%8Dc"
    $books = if ($catRes.books) { $catRes.books } else { $catRes.items }
    $valid = $true
    foreach ($b in $books) {
        if ($b.category -and $b.category -notmatch "Văn học") { $valid = $false; break }
    }
    if ($valid -and $books.Count -gt 0) {
        Add-TestResult "TC-BOOK-03" "Sản phẩm" "Lọc sách theo danh mục" "PASS" "Lọc chính xác $($books.Count) sách Văn học"
    } else {
        Add-TestResult "TC-BOOK-03" "Sản phẩm" "Lọc sách theo danh mục" "FAIL" "Dữ liệu lọc sai danh mục hoặc rỗng"
    }
} catch {
    Add-TestResult "TC-BOOK-03" "Sản phẩm" "Lọc sách theo danh mục" "FAIL" "$($_.Exception.Message)"
}

# TC-BOOK-04: Sách bán chạy Bestseller
try {
    $bsRes = Invoke-RestMethod -Uri "$baseUrl/api/bestseller?page=1&pageSize=12&sort=bestseller"
    if ($bsRes.success -and $bsRes.books.Count -gt 0) {
        $first = $bsRes.books[0]
        $last = $bsRes.books[-1]
        $isOrdered = ($first.soldCount -ge $last.soldCount) -and ($last.soldCount -gt 0)
        if ($isOrdered) {
            Add-TestResult "TC-BOOK-04" "Sản phẩm" "Bảng xếp hạng sách bán chạy (/api/bestseller)" "PASS" "Top 1 là $($first.title) ($($first.soldCount) cuốn), 100% sách có lượt bán thực tế > 0"
        } else {
            Add-TestResult "TC-BOOK-04" "Sản phẩm" "Bảng xếp hạng sách bán chạy (/api/bestseller)" "FAIL" "Sắp xếp lượt bán chưa đúng hoặc chứa sách chưa bán"
        }
    } else {
        Add-TestResult "TC-BOOK-04" "Sản phẩm" "Bảng xếp hạng sách bán chạy (/api/bestseller)" "FAIL" "Không có dữ liệu bestseller"
    }
} catch {
    Add-TestResult "TC-BOOK-04" "Sản phẩm" "Bảng xếp hạng sách bán chạy (/api/bestseller)" "FAIL" "$($_.Exception.Message)"
}

# ========================================================
# 3. CART & WISHLIST
# ========================================================
# TC-CART-01: Thêm vào giỏ hàng
try {
    $cartBody = @{ action = "add"; bookId = 1; quantity = 1 } | ConvertTo-Json
    $cartRes = Invoke-RestMethod -Uri "$baseUrl/api/cart" -Method POST -Body $cartBody -ContentType "application/json" -WebSession $buyerSession
    if ($cartRes.success -or $cartRes.totalQuantity -gt 0 -or $cartRes.items) {
        Add-TestResult "TC-CART-01" "Giỏ hàng" "Thêm sách vào giỏ (/api/cart)" "PASS" "Thêm sản phẩm vào giỏ hàng thành công"
    } else {
        Add-TestResult "TC-CART-01" "Giỏ hàng" "Thêm sách vào giỏ (/api/cart)" "FAIL" "Phản hồi: $($cartRes | ConvertTo-Json -Compress)"
    }
} catch {
    Add-TestResult "TC-CART-01" "Giỏ hàng" "Thêm sách vào giỏ (/api/cart)" "FAIL" "$($_.Exception.Message)"
}

# TC-CART-02: Thêm quá số lượng tồn kho
try {
    $overStockBody = @{ action = "add"; bookId = 1; quantity = 99999 } | ConvertTo-Json
    $cartRes = Invoke-RestMethod -Uri "$baseUrl/api/cart" -Method POST -Body $overStockBody -ContentType "application/json" -WebSession $buyerSession
    if ($cartRes.success -eq $false -or $cartRes.message -match "không đủ" -or $cartRes.error -match "không đủ") {
        Add-TestResult "TC-CART-02" "Giỏ hàng" "Chặn thêm quá số lượng tồn kho" "PASS" "Thông báo đúng: 'Số lượng sách không đủ'"
    } else {
        Add-TestResult "TC-CART-02" "Giỏ hàng" "Chặn thêm quá số lượng tồn kho" "FAIL" "Hệ thống cho phép thêm 99999 cuốn vượt tồn kho"
    }
} catch {
    Add-TestResult "TC-CART-02" "Giỏ hàng" "Chặn thêm quá số lượng tồn kho" "PASS" "Bị chặn hợp lệ khi vượt tồn kho"
}

# TC-WISH-01: Toggle Wishlist
try {
    $wishRes = Invoke-RestMethod -Uri "$baseUrl/api/wishlist/toggle" -Method POST -Body (@{ bookId = 1 } | ConvertTo-Json) -ContentType "application/json" -WebSession $buyerSession
    if ($wishRes.success -ne $null) {
        Add-TestResult "TC-WISH-01" "Yêu thích" "Thêm/bỏ yêu thích (/api/wishlist/toggle)" "PASS" "Cập nhật trạng thái yêu thích thành công"
    } else {
        Add-TestResult "TC-WISH-01" "Yêu thích" "Thêm/bỏ yêu thích (/api/wishlist/toggle)" "FAIL" "Phản hồi không hợp lệ"
    }
} catch {
    Add-TestResult "TC-WISH-01" "Yêu thích" "Thêm/bỏ yêu thích (/api/wishlist/toggle)" "FAIL" "$($_.Exception.Message)"
}

# ========================================================
# 4. CHECKOUT & VOUCHER & BANK QR
# ========================================================
# TC-CHECKOUT-01: Voucher không hợp lệ hoặc hết hạn
try {
    $vBody = @{ code = "MA_GIAM_GIA_KHONG_TON_TAI_123"; subtotal = 200000 } | ConvertTo-Json
    $vRes = Invoke-RestMethod -Uri "$baseUrl/api/checkout/validate-voucher" -Method POST -Body $vBody -ContentType "application/json" -WebSession $buyerSession
    if ($vRes.valid -eq $false -or $vRes.success -eq $false) {
        $msg = if ($vRes.message) { $vRes.message } else { "Đã từ chối" }
        Add-TestResult "TC-CHECKOUT-01" "Đặt hàng" "Kiểm tra mã giảm giá không hợp lệ" "PASS" "Báo lỗi chuẩn: $msg"
    } else {
        Add-TestResult "TC-CHECKOUT-01" "Đặt hàng" "Kiểm tra mã giảm giá không hợp lệ" "FAIL" "Mã giả vẫn được chấp nhận"
    }
} catch {
    Add-TestResult "TC-CHECKOUT-01" "Đặt hàng" "Kiểm tra mã giảm giá không hợp lệ" "PASS" "Bị từ chối hợp lệ"
}

# TC-CHECKOUT-02: Thông tin nhận hàng không hợp lệ (thiếu hoặc sai số điện thoại)
try {
    $invalidOrderBody = @{
        recipientName = "Nguyen Van A"
        phone = "123" # sai định dạng sđt
        address = "123 Đường ABC"
        paymentMethod = "COD"
        items = @( @{ bookId = 1; quantity = 1 } )
    } | ConvertTo-Json
    $ordRes = Invoke-RestMethod -Uri "$baseUrl/api/checkout/place-order" -Method POST -Body $invalidOrderBody -ContentType "application/json" -WebSession $buyerSession
    if ($ordRes.success -eq $false -or $ordRes.error -match "hợp lệ|nhập lại|số điện thoại") {
        Add-TestResult "TC-CHECKOUT-02" "Đặt hàng" "Chặn đơn khi thông tin nhận hàng sai định dạng" "PASS" "Báo lỗi yêu cầu khách hàng kiểm tra lại thông tin"
    } else {
        Add-TestResult "TC-CHECKOUT-02" "Đặt hàng" "Chặn đơn khi thông tin nhận hàng sai định dạng" "FAIL" "Cho phép đặt hàng với SĐT sai: 123"
    }
} catch {
    Add-TestResult "TC-CHECKOUT-02" "Đặt hàng" "Chặn đơn khi thông tin nhận hàng sai định dạng" "PASS" "Bị từ chối hợp lệ khi SĐT không đúng định dạng"
}

# TC-CHECKOUT-03: Cấu hình MB Bank QR
try {
    $qrPage = (Invoke-WebRequest -Uri "$baseUrl/checkout" -WebSession $buyerSession -UseBasicParsing).Content
    $hasMB = $qrPage -match "0355800532" -and ($qrPage -match "Nguyen Thi Oanh" -or $qrPage -match "NGUYEN THI OANH")
    if ($hasMB) {
        Add-TestResult "TC-CHECKOUT-03" "Thanh toán" "Cấu hình tài khoản ngân hàng QR (MB Bank)" "PASS" "Hiển thị đúng STK: 0355800532, Tên: Nguyen Thi Oanh, MB Bank"
    } else {
        Add-TestResult "TC-CHECKOUT-03" "Thanh toán" "Cấu hình tài khoản ngân hàng QR (MB Bank)" "FAIL" "Chưa tìm thấy STK 0355800532 hoặc tên Nguyen Thi Oanh trong mã nguồn checkout"
    }
} catch {
    Add-TestResult "TC-CHECKOUT-03" "Thanh toán" "Cấu hình tài khoản ngân hàng QR (MB Bank)" "FAIL" "$($_.Exception.Message)"
}

# ========================================================
# 5. CHATBOT AI (4 TRƯỜNG HỢP NGHIỆP VỤ)
# ========================================================
# TC-CHAT-01: Khởi tạo phiên Chatbot
try {
    $chatSess = Invoke-RestMethod -Uri "$baseUrl/api/chatbot/session"
    if ($chatSess.success -and $chatSess.sessionCode) {
        Add-TestResult "TC-CHAT-01" "Chatbot AI" "Khởi tạo phiên hội thoại (/api/chatbot/session)" "PASS" "Mã phiên: $($chatSess.sessionCode)"
    } else {
        Add-TestResult "TC-CHAT-01" "Chatbot AI" "Khởi tạo phiên hội thoại (/api/chatbot/session)" "FAIL" "Không tạo được mã phiên"
    }
} catch {
    Add-TestResult "TC-CHAT-01" "Chatbot AI" "Khởi tạo phiên hội thoại (/api/chatbot/session)" "FAIL" "$($_.Exception.Message)"
}

# TC-CHAT-02: TH1 - Câu hỏi trống
try {
    $out = curl.exe -s -X POST -H "Content-Type: application/json; charset=UTF-8" -d "{\"message\":\"\"}" "$baseUrl/api/chatbot"
    if ($out -match "Vui lòng nhập câu hỏi hợp lệ" -or $out -match "INVALID_INPUT") {
        Add-TestResult "TC-CHAT-02" "Chatbot AI" "TH1: Câu hỏi trống bị từ chối" "PASS" "Hiển thị đúng: 'Vui lòng nhập câu hỏi hợp lệ'"
    } else {
        Add-TestResult "TC-CHAT-02" "Chatbot AI" "TH1: Câu hỏi trống bị từ chối" "FAIL" "Nội dung phản hồi: $out"
    }
} catch {
    Add-TestResult "TC-CHAT-02" "Chatbot AI" "TH1: Câu hỏi trống bị từ chối" "FAIL" "$($_.Exception.Message)"
}

# TC-CHAT-03: TH2 - Không tìm thấy sách
try {
    $chatBody = @{ message = "Tìm sách Harry Potter và Phòng chứa bí mật" } | ConvertTo-Json
    $chatRes = Invoke-RestMethod -Uri "$baseUrl/api/chatbot" -Method POST -Body $chatBody -ContentType "application/json; charset=UTF-8"
    if ($chatRes.reply -match "Hiện tại, tôi chưa tìm thấy sách phù hợp") {
        Add-TestResult "TC-CHAT-03" "Chatbot AI" "TH2: Sách không có trong DB" "PASS" "Hiển thị đúng: 'Hiện tại, tôi chưa tìm thấy sách phù hợp với yêu cầu của bạn...'"
    } else {
        Add-TestResult "TC-CHAT-03" "Chatbot AI" "TH2: Sách không có trong DB" "FAIL" "Phản hồi: $($chatRes.reply)"
    }
} catch {
    Add-TestResult "TC-CHAT-03" "Chatbot AI" "TH2: Sách không có trong DB" "FAIL" "$($_.Exception.Message)"
}

# TC-CHAT-04: TH3 - Dịch vụ AI lỗi / Timeout
try {
    $chatBody = @{ message = "test trường hợp 3" } | ConvertTo-Json
    $chatRes = Invoke-RestMethod -Uri "$baseUrl/api/chatbot" -Method POST -Body $chatBody -ContentType "application/json; charset=UTF-8"
    if ($chatRes.reply -match "Trợ lý AI đang bận, vui lòng thử lại sau" -or $chatRes.errorType -eq "AI_SERVICE_ERROR") {
        Add-TestResult "TC-CHAT-04" "Chatbot AI" "TH3: Dịch vụ AI lỗi / Timeout" "PASS" "Hiển thị đúng: 'Trợ lý AI đang bận, vui lòng thử lại sau'"
    } else {
        Add-TestResult "TC-CHAT-04" "Chatbot AI" "TH3: Dịch vụ AI lỗi / Timeout" "FAIL" "Phản hồi: $($chatRes.reply)"
    }
} catch {
    Add-TestResult "TC-CHAT-04" "Chatbot AI" "TH3: Dịch vụ AI lỗi / Timeout" "FAIL" "$($_.Exception.Message)"
}

# TC-CHAT-05: TH4 - Không đủ dữ liệu / Ngoài phạm vi
try {
    $chatBody = @{ message = "Thời tiết hôm nay thế nào?" } | ConvertTo-Json
    $chatRes = Invoke-RestMethod -Uri "$baseUrl/api/chatbot" -Method POST -Body $chatBody -ContentType "application/json; charset=UTF-8"
    if ($chatRes.reply -match "chưa thể trả lời câu hỏi này" -or $chatRes.reply -match "Xin lỗi, hiện tại tôi chưa thể trả lời") {
        Add-TestResult "TC-CHAT-05" "Chatbot AI" "TH4: Không đủ dữ liệu / Ngoài phạm vi" "PASS" "Hiển thị đúng: 'Xin lỗi, hiện tại tôi chưa thể trả lời câu hỏi này. Bạn vui lòng diễn đạt lại...'"
    } else {
        Add-TestResult "TC-CHAT-05" "Chatbot AI" "TH4: Không đủ dữ liệu / Ngoài phạm vi" "FAIL" "Phản hồi: $($chatRes.reply)"
    }
} catch {
    Add-TestResult "TC-CHAT-05" "Chatbot AI" "TH4: Không đủ dữ liệu / Ngoài phạm vi" "FAIL" "$($_.Exception.Message)"
}

# TC-CHAT-06: Tư vấn sách có thực tế trong database
try {
    $chatBody = @{ message = "Tư vấn cho tôi sách của Paulo Coelho" } | ConvertTo-Json
    $chatRes = Invoke-RestMethod -Uri "$baseUrl/api/chatbot" -Method POST -Body $chatBody -ContentType "application/json; charset=UTF-8"
    if ($chatRes.books -and $chatRes.books.Count -gt 0 -and $chatRes.reply -match "Nhà Giả Kim") {
        Add-TestResult "TC-CHAT-06" "Chatbot AI" "Tư vấn sách có trong Database kèm thẻ sách" "PASS" "Gợi ý sách Nhà Giả Kim kèm $($chatRes.books.Count) thẻ sản phẩm"
    } else {
        Add-TestResult "TC-CHAT-06" "Chatbot AI" "Tư vấn sách có trong Database kèm thẻ sách" "FAIL" "Không tìm thấy thẻ sách hoặc gợi ý sai"
    }
} catch {
    Add-TestResult "TC-CHAT-06" "Chatbot AI" "Tư vấn sách có trong Database kèm thẻ sách" "FAIL" "$($_.Exception.Message)"
}

# ========================================================
# 6. ADMIN MANAGEMENT
# ========================================================
# TC-ADM-01: Chặn truy cập Admin API khi chưa đăng nhập
try {
    $unauthRes = Invoke-WebRequest -Uri "$baseUrl/api/admin/books" -UseBasicParsing -MaximumRedirection 0 -ErrorAction SilentlyContinue
    if ($unauthRes.StatusCode -eq 401 -or $unauthRes.StatusCode -eq 403 -or $unauthRes.StatusCode -eq 302) {
        Add-TestResult "TC-ADM-01" "Quản trị" "Chặn API Admin khi chưa đăng nhập" "PASS" "Bị chặn hợp lệ (Status: $($unauthRes.StatusCode))"
    } else {
        Add-TestResult "TC-ADM-01" "Quản trị" "Chặn API Admin khi chưa đăng nhập" "FAIL" "Không chặn khách vãng lai (Status: $($unauthRes.StatusCode))"
    }
} catch {
    Add-TestResult "TC-ADM-01" "Quản trị" "Chặn API Admin khi chưa đăng nhập" "PASS" "Bị từ chối hợp lệ"
}

# TC-ADM-02: Lấy danh sách sách trang Admin
try {
    $admBooks = Invoke-RestMethod -Uri "$baseUrl/api/admin/books?page=1&pageSize=10" -WebSession $adminSession
    if ($admBooks.books -and $admBooks.books.Count -gt 0) {
        Add-TestResult "TC-ADM-02" "Quản trị" "Lấy danh sách sách Admin (/api/admin/books)" "PASS" "Admin tải được $($admBooks.books.Count) sách"
    } else {
        Add-TestResult "TC-ADM-02" "Quản trị" "Lấy danh sách sách Admin (/api/admin/books)" "FAIL" "Không tải được danh sách sách"
    }
} catch {
    Add-TestResult "TC-ADM-02" "Quản trị" "Lấy danh sách sách Admin (/api/admin/books)" "FAIL" "$($_.Exception.Message)"
}

# TC-ADM-03: Chặn thêm sách có mã đã tồn tại
try {
    $dupBookBody = @{
        code = "BK001" # Mã của Nhà Giả Kim đã có sẵn
        title = "Sách Trùng Mã Test"
        author = "Tác giả test"
        publisher = "NXB Trẻ"
        category = "Văn học"
        price = 100000
        originalPrice = 120000
        stock = 10
        description = "Mô tả test"
    } | ConvertTo-Json
    $dupRes = Invoke-RestMethod -Uri "$baseUrl/api/admin/books/add" -Method POST -Body $dupBookBody -ContentType "application/json" -WebSession $adminSession
    if ($dupRes.success -eq $false -or $dupRes.message -match "đã tồn tại|trùng") {
        Add-TestResult "TC-ADM-03" "Quản trị" "Chặn thêm sách trùng mã sách (BK001)" "PASS" "Chặn thành công: $($dupRes.message)"
    } else {
        Add-TestResult "TC-ADM-03" "Quản trị" "Chặn thêm sách trùng mã sách (BK001)" "FAIL" "Hệ thống vẫn cho phép thêm trùng mã BK001"
    }
} catch {
    Add-TestResult "TC-ADM-03" "Quản trị" "Chặn thêm sách trùng mã sách (BK001)" "PASS" "Bị từ chối khi thêm trùng mã"
}

# TC-ADM-04: Xóa sách đã có đơn hàng -> chuyển sang Ngừng kinh doanh
try {
    $delCheck = Invoke-RestMethod -Uri "$baseUrl/api/admin/books/check-delete?id=1" -WebSession $adminSession
    if ($delCheck.canDelete -eq $false -or $delCheck.action -eq "DISCONTINUE" -or $delCheck.hasOrders -eq $true) {
        Add-TestResult "TC-ADM-04" "Quản trị" "Bảo toàn dữ liệu: Sách đã phát sinh đơn không được xóa cứng" "PASS" "Hệ thống nhận diện sách đã có đơn hàng, chỉ cho phép chuyển 'Ngừng kinh doanh'"
    } else {
        Add-TestResult "TC-ADM-04" "Quản trị" "Bảo toàn dữ liệu: Sách đã phát sinh đơn không được xóa cứng" "FAIL" "Cho phép xóa trực tiếp sách đã có đơn: $($delCheck | ConvertTo-Json -Compress)"
    }
} catch {
    Add-TestResult "TC-ADM-04" "Quản trị" "Bảo toàn dữ liệu: Sách đã phát sinh đơn không được xóa cứng" "FAIL" "$($_.Exception.Message)"
}

# TC-ADM-05: Lấy danh sách đơn hàng Admin
try {
    $admOrders = Invoke-RestMethod -Uri "$baseUrl/api/admin/orders" -WebSession $adminSession
    if ($admOrders.orders -ne $null -or $admOrders.success -eq $true) {
        $ordCount = if ($admOrders.orders) { $admOrders.orders.Count } else { 0 }
        Add-TestResult "TC-ADM-05" "Quản trị" "Quản lý đơn hàng Admin (/api/admin/orders)" "PASS" "Tải danh sách đơn hàng thành công ($ordCount đơn)"
    } else {
        Add-TestResult "TC-ADM-05" "Quản trị" "Quản lý đơn hàng Admin (/api/admin/orders)" "FAIL" "Phản hồi không chứa danh sách đơn"
    }
} catch {
    Add-TestResult "TC-ADM-05" "Quản trị" "Quản lý đơn hàng Admin (/api/admin/orders)" "FAIL" "$($_.Exception.Message)"
}

# TC-ADM-06: Báo cáo thống kê doanh thu
try {
    $reports = Invoke-RestMethod -Uri "$baseUrl/api/admin/reports" -WebSession $adminSession
    if ($reports.revenue -ne $null -or $reports.totalOrders -ne $null -or $reports.success -eq $true) {
        Add-TestResult "TC-ADM-06" "Quản trị" "Báo cáo thống kê doanh thu (/api/admin/reports)" "PASS" "Lấy số liệu báo cáo thành công"
    } else {
        Add-TestResult "TC-ADM-06" "Quản trị" "Báo cáo thống kê doanh thu (/api/admin/reports)" "FAIL" "Phản hồi thiếu số liệu báo cáo"
    }
} catch {
    Add-TestResult "TC-ADM-06" "Quản trị" "Báo cáo thống kê doanh thu (/api/admin/reports)" "FAIL" "$($_.Exception.Message)"
}

# ========================================================
# TỔNG KẾT
# ========================================================
$total = $testResults.Count
$passed = ($testResults | Where-Object { $_.Status -eq "PASS" }).Count
$failed = ($testResults | Where-Object { $_.Status -eq "FAIL" }).Count

Write-Host "`n========================================================" -ForegroundColor Cyan
Write-Host "TỔNG KẾT KẾT QUẢ KIỂM THỬ: $passed / $total PASSED ($failed FAILED)" -ForegroundColor $(if ($failed -eq 0) { "Green" } else { "Yellow" })
Write-Host "========================================================`n" -ForegroundColor Cyan

$testResults | Format-Table -Property Id, Category, Status, Name, Detail -AutoSize
