package com.bookstore.server;

import com.bookstore.config.AppConfig;
import com.bookstore.data.DataStore;
import com.bookstore.model.Address;
import com.bookstore.model.Book;
import com.bookstore.model.Category;
import com.bookstore.model.ChatbotContent;
import com.bookstore.model.Order;
import com.bookstore.model.OrderItem;
import com.bookstore.model.PaymentMethod;
import com.bookstore.model.Review;
import com.bookstore.model.User;
import com.bookstore.model.Voucher;
import com.bookstore.service.ContentFilterService;
import com.bookstore.service.PasswordValidator;
import com.bookstore.util.HttpUtils;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Máy chủ Java độc lập (Standalone Java Web Server) - Bookora.
 *
 * Phân chia trách nhiệm:
 *   - Cấu hình tập trung : AppConfig.java  (config/)
 *   - Utility methods    : HttpUtils.java   (util/)
 *   - Truy cập DB        : DataStore.java   (data/)
 *   - Business logic     : *Service.java    (service/)
 *   - Giao diện          : frontend/        (HTML/CSS/JS)
 */
public class BookstoreApp {
    // Cấu hình cổng lấy từ AppConfig (mặc định 8080, có thể override bằng -Dserver.port=...)
    private static final int DEFAULT_PORT = AppConfig.DEFAULT_PORT;
    // Đường dẫn frontend lấy động từ AppConfig (tự động tìm cấu trúc mới hoặc cũ)
    private static final Path WEBAPP_DIR = AppConfig.getWebappDir();
    // Bộ nhớ quản lý session: Token -> Username
    private static final Map<String, String> activeSessions = new ConcurrentHashMap<>();

    public static void invalidateUserSessions(String username) {
        if (username == null || username.trim().isEmpty()) return;
        String cleanUser = username.trim().toLowerCase();
        activeSessions.entrySet().removeIf(entry -> cleanUser.equals(entry.getValue()));
    }
    // Chống đặt trùng đơn khi nhấn nhiều lần (Idempotency / Anti-spam)
    private static final Set<String> processedRequestIds = Collections.synchronizedSet(new HashSet<>());
    private static final Map<String, Long> userLastOrderTime = new ConcurrentHashMap<>();

    public static void main(String[] args) {
        int port = DEFAULT_PORT;
        HttpServer server = null;
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
        } catch (IOException e) {
            try {
                port = 8082;
                server = HttpServer.create(new InetSocketAddress(port), 0);
            } catch (IOException ex) {
                System.err.println("Không thể khởi động server: " + ex.getMessage());
                return;
            }
        }

        // Định tuyến các đường dẫn
        server.createContext("/", new RootHandler());
        server.createContext("/login", new LoginHandler());
        server.createContext("/register", new RegisterHandler());
        server.createContext("/forgot-password", new ForgotPasswordPageHandler());
        server.createContext("/home", new HomeHandler());
        server.createContext("/category", new CategoryHandler());
        server.createContext("/category.html", new CategoryHandler());
        server.createContext("/book", new BookDetailHandler());
        server.createContext("/cart", new CartHandler());
        server.createContext("/checkout", new CheckoutHandler());
        server.createContext("/order-success", new OrderSuccessHandler());
        server.createContext("/about", new AboutHandler());
        server.createContext("/contact", new ContactHandler());
        server.createContext("/promotions", new PromotionsHandler());
        server.createContext("/profile", new ProfileHandler());
        server.createContext("/logout", new LogoutHandler());
        server.createContext("/api/books", new ApiBooksHandler());
        server.createContext("/api/suggestions", new ApiSuggestionsHandler());
        server.createContext("/api/chatbot", new ApiChatbotHandler());
        server.createContext("/api/chatbot/session", new ApiChatbotSessionHandler());
        server.createContext("/api/me", new ApiMeHandler());
        server.createContext("/api/cart", new ApiCartHandler());
        server.createContext("/api/wishlist", new ApiWishlistHandler());
        server.createContext("/api/wishlist/toggle", new ApiWishlistToggleHandler());
        server.createContext("/api/wishlist/remove", new ApiWishlistRemoveHandler());
        server.createContext("/api/send-otp", new SendOtpHandler());
        server.createContext("/api/verify-otp", new VerifyOtpHandler());
        server.createContext("/api/forgot-password/send-otp", new ApiForgotPasswordSendOtpHandler());
        server.createContext("/api/forgot-password/verify-otp", new ApiForgotPasswordVerifyOtpHandler());
        server.createContext("/api/forgot-password/reset-password", new ApiForgotPasswordResetHandler());
        server.createContext("/api/check-email", new ApiCheckEmailHandler());
        server.createContext("/api/checkout/info", new ApiCheckoutInfoHandler());
        server.createContext("/api/checkout/address", new ApiCheckoutAddressHandler());
        server.createContext("/api/checkout/validate-voucher", new ApiValidateVoucherHandler());
        server.createContext("/api/checkout/place-order", new ApiPlaceOrderHandler());
        server.createContext("/api/payment/confirm-online", new ApiConfirmOnlinePaymentHandler());
        server.createContext("/api/orders/detail", new ApiGetOrderDetailHandler());
        server.createContext("/api/orders/my-orders", new ApiMyOrdersHandler());
        server.createContext("/api/orders/cancel", new ApiCustomerOrderCancelHandler());
        server.createContext("/api/orders/return", new ApiCustomerOrderReturnHandler());
        server.createContext("/api/orders/return-upload-image", new ApiUploadReturnImageHandler());
        server.createContext("/api/admin/orders", new ApiAdminOrdersHandler());
        server.createContext("/api/admin/orders/detail", new ApiAdminOrderDetailHandler());
        server.createContext("/api/admin/orders/confirm", new ApiAdminOrderConfirmHandler());
        server.createContext("/api/admin/orders/update-status", new ApiAdminOrderStatusHandler());
        server.createContext("/api/admin/orders/cancel", new ApiAdminOrderCancelHandler());
        server.createContext("/api/admin/orders/cancel-decision", new ApiAdminOrderCancelDecisionHandler());
        server.createContext("/api/admin/orders/return-decision", new ApiAdminOrderReturnDecisionHandler());
        server.createContext("/api/upload-avatar", new ApiUploadAvatarHandler());

        // API Đánh giá & Phản hồi Sách (Book Reviews & Rating)
        server.createContext("/api/reviews", new ApiReviewsHandler());
        server.createContext("/api/reviews/eligible", new ApiReviewEligibilityHandler());
        server.createContext("/api/reviews/upload-image", new ApiUploadReviewImageHandler());
        server.createContext("/api/admin/reviews", new ApiAdminReviewsHandler());
        server.createContext("/api/admin/reviews/status", new ApiAdminReviewStatusHandler());

        server.createContext("/api/admin/books", new ApiAdminBooksHandler());
        server.createContext("/api/admin/books/detail", new ApiAdminBookDetailHandler());
        server.createContext("/api/admin/books/check-code", new ApiAdminBookCheckCodeHandler());
        server.createContext("/api/admin/books/add", new ApiAdminBookAddHandler());
        server.createContext("/api/admin/books/edit", new ApiAdminBookEditHandler());
        server.createContext("/api/admin/books/update-stock", new ApiAdminStockUpdateHandler());
        server.createContext("/api/admin/books/check-delete", new ApiAdminBookCheckDeleteHandler());
        server.createContext("/api/admin/books/delete", new ApiAdminBookDeleteHandler());
        server.createContext("/api/admin/books/reactivate", new ApiAdminBookReactivateHandler());
        server.createContext("/api/admin/books/upload-cover", new ApiAdminBookUploadCoverHandler());
        server.createContext("/api/admin/customers", new ApiAdminCustomersHandler());
        server.createContext("/api/admin/customers/detail", new ApiAdminCustomerDetailHandler());
        server.createContext("/api/admin/customers/status", new ApiAdminCustomerStatusHandler());
        server.createContext("/api/admin/customers/order-detail", new ApiAdminCustomerOrderDetailHandler());
        server.createContext("/api/admin/categories", new ApiAdminCategoriesHandler());
        server.createContext("/api/admin/categories/detail", new ApiAdminCategoryDetailHandler());
        server.createContext("/api/admin/categories/add", new ApiAdminCategoryAddHandler());
        server.createContext("/api/admin/categories/edit", new ApiAdminCategoryEditHandler());
        server.createContext("/api/admin/categories/delete", new ApiAdminCategoryDeleteHandler());
        server.createContext("/api/admin/promotions", new ApiAdminPromotionsHandler());
        server.createContext("/api/admin/promotions/detail", new ApiAdminPromotionDetailHandler());
        server.createContext("/api/admin/promotions/add", new ApiAdminPromotionAddHandler());
        server.createContext("/api/admin/promotions/edit", new ApiAdminPromotionEditHandler());
        server.createContext("/api/admin/promotions/delete", new ApiAdminPromotionDeleteHandler());
        server.createContext("/api/admin/promotions/status", new ApiAdminPromotionStatusHandler());
        server.createContext("/api/admin/reports", new ApiAdminReportsHandler());
        server.createContext("/api/admin/reports/export", new ApiAdminReportsExportHandler());
        server.createContext("/api/admin/chatbot/content", new ApiAdminChatbotContentHandler());
        server.createContext("/api/admin/chatbot/content/detail", new ApiAdminChatbotDetailHandler());
        server.createContext("/api/admin/chatbot/content/add", new ApiAdminChatbotAddHandler());
        server.createContext("/api/admin/chatbot/content/edit", new ApiAdminChatbotEditHandler());
        server.createContext("/api/admin/chatbot/content/delete", new ApiAdminChatbotDeleteHandler());
        server.createContext("/api/admin/chatbot/content/sync", new ApiAdminChatbotSyncHandler());
        // API Thông báo Admin (Admin Notifications System)
        server.createContext("/api/admin/notifications", new ApiAdminNotificationsHandler());
        server.createContext("/api/admin/notifications/unread-count", new ApiAdminNotificationsUnreadCountHandler());
        server.createContext("/api/admin/notifications/mark-read", new ApiAdminNotificationMarkReadHandler());
        server.createContext("/api/admin/notifications/mark-all-read", new ApiAdminNotificationMarkAllReadHandler());
        server.createContext("/api/contact/submit", new ApiContactSubmitHandler());

        server.createContext("/bestseller", new BestSellerHandler());
        server.createContext("/bestseller.html", new BestSellerHandler());
        server.createContext("/api/bestseller", new ApiBestSellerHandler());
        server.createContext("/db", new DatabaseViewerHandler());
        server.createContext("/admin", new AdminHandler());
        server.createContext("/admin/books", new AdminHandler());
        server.createContext("/admin/orders", new AdminHandler());
        server.createContext("/admin/customers", new AdminHandler());
        server.createContext("/admin/categories", new AdminHandler());
        server.createContext("/admin/promotions", new AdminHandler());
        server.createContext("/admin/reports", new AdminHandler());
        server.createContext("/admin/chatbot", new AdminHandler());
        server.createContext("/admin/css/", new StaticFileHandler());
        server.createContext("/admin/js/", new StaticFileHandler());
        server.createContext("/css/", new StaticFileHandler());
        server.createContext("/js/", new StaticFileHandler());
        server.createContext("/images/", new StaticFileHandler());
        server.createContext("/uploads/", new StaticFileHandler());


        // Tự động kiểm tra và khởi động MySQL nếu chưa chạy
        boolean dbConnected = com.bookstore.data.DBContext.testConnection();
        if (!dbConnected) {
            System.out.println("⚠️ Chưa kết nối MySQL. Đang thử tự động khởi động MySQL từ XAMPP...");
            try {
                java.io.File xamppMysql = new java.io.File("C:\\xampp\\mysql\\bin\\mysqld.exe");
                if (xamppMysql.exists()) {
                    new ProcessBuilder("C:\\xampp\\mysql\\bin\\mysqld.exe", "--defaults-file=C:\\xampp\\mysql\\bin\\my.ini", "--standalone").start();
                    Thread.sleep(2000);
                    dbConnected = com.bookstore.data.DBContext.testConnection();
                }
            } catch (Exception ignored) {}
        }

        server.setExecutor(null); // Sử dụng executor mặc định
        server.start();

        System.out.println("===============================================================");
        System.out.println("🚀 MÁY CHỦ JAVA BOOKSTORE ĐÃ KHỞI CHẠY THÀNH CÔNG!");
        System.out.println("🗄️  Trạng thái MySQL Database: " + (dbConnected ? "✅ ĐÃ KẾT NỐI (web_bookora)" : "⚠️ CHƯA KẾT NỐI (Đang dùng bộ nhớ dự phòng)"));
        System.out.println("🌐 Địa chỉ truy cập: http://localhost:" + port + "/login");
        System.out.println("📌 Tài khoản mẫu:");
        System.out.println("   - Admin:     admin     / 123456");
        System.out.println("   - Người mua: oanh      / 123456");
        System.out.println("   - Khách:     khachhang / 123456");
        System.out.println("===============================================================");
    }


    /**
     * Điều hướng trang gốc /
     */
    static class RootHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/")) {
                redirect(exchange, "/home");
            } else if (path.equals("/category") || path.equals("/category.html")) {
                new CategoryHandler().handle(exchange);
            } else if (path.equals("/bestseller") || path.equals("/bestseller.html")) {
                new BestSellerHandler().handle(exchange);
            } else {
                new StaticFileHandler().handle(exchange);
            }
        }
    }

    /**
     * Xử lý GET/POST cho trang Đăng nhập (/login)
     */
    static class LoginHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String method = exchange.getRequestMethod();

            if ("GET".equalsIgnoreCase(method)) {
                User user = getAuthenticatedUser(exchange);
                if (user != null) {
                    if ("ADMIN".equalsIgnoreCase(user.getRole())) {
                        redirect(exchange, "/admin");
                    } else {
                        redirect(exchange, "/home");
                    }
                    return;
                }

                String query = exchange.getRequestURI().getQuery();
                String message = "";
                if (query != null && query.contains("logged_out")) {
                    message = "Bạn đã đăng xuất an toàn khỏi hệ thống!";
                } else if (query != null && query.contains("require_login")) {
                    message = "Vui lòng đăng nhập để tiếp tục truy cập trang chủ!";
                } else if (query != null && query.contains("register_success")) {
                    message = "Đăng ký tài khoản thành công! Vui lòng đăng nhập để tiếp tục.";
                } else if (query != null && query.contains("reset_pwd_success")) {
                    message = "Đặt lại mật khẩu thành công! Vui lòng đăng nhập bằng mật khẩu mới.";
                }

                String html = renderLoginPage("", message, "");
                sendResponse(exchange, 200, "text/html; charset=UTF-8", html);

            } else if ("POST".equalsIgnoreCase(method)) {
                Map<String, String> params = parseFormData(exchange);
                String username = params.getOrDefault("username", "").trim();
                String password = params.getOrDefault("password", "").trim();
                String remember = params.getOrDefault("remember", "");
                String redirectUrl = params.getOrDefault("redirect", "");
                if (redirectUrl.isEmpty()) {
                    String query = exchange.getRequestURI().getQuery();
                    if (query != null) {
                        Map<String, String> qp = parseQueryString(query);
                        redirectUrl = qp.getOrDefault("redirect", "");
                    }
                }

                if (username.isEmpty() || password.isEmpty()) {
                    String html = renderLoginPage("Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu!", "", username);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                    return;
                }

                // 1. Kiểm tra tài khoản có đang bị khóa do nhập sai quá 5 lần không
                if (DataStore.isAccountLocked(username)) {
                    String html = renderLoginPage(DataStore.MSG_ACCOUNT_LOCKED_ATTEMPTS, "", username);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                    return;
                }

                // 2. Xác thực thông tin đăng nhập
                if (DataStore.validateUser(username, password)) {
                    User loggedInUser = DataStore.findUserByUsernameOrEmail(username);
                    if (loggedInUser != null && "LOCKED".equalsIgnoreCase(loggedInUser.getStatus())) {
                        String html = renderLoginPage("Tài khoản của bạn đã bị khóa. Vui lòng liên hệ quản trị viên.", "", username);
                        sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                        return;
                    }

                    // Đăng nhập thành công -> Reset số lần đăng nhập sai
                    DataStore.recordSuccessfulLogin(username);

                    // Tự động nâng cấp sang băm an toàn nếu là mật khẩu văn bản thuần cũ
                    if (loggedInUser != null) {
                        DataStore.upgradeUserPasswordHash(loggedInUser.getUsername(), password);
                    }

                    // Đăng nhập thành công -> Tạo session token
                    String token = UUID.randomUUID().toString();
                    String actualUsername = (loggedInUser != null) ? loggedInUser.getUsername() : username;
                    activeSessions.put(token, actualUsername.toLowerCase());

                    String cookieHeader = "BOOKSTORE_SESSION=" + token + "; Path=/; HttpOnly";
                    if ("on".equals(remember) || "true".equals(remember)) {
                        cookieHeader += "; Max-Age=" + (7 * 24 * 3600); // 7 ngày
                    }
                    exchange.getResponseHeaders().add("Set-Cookie", cookieHeader);

                    if (loggedInUser != null && "ADMIN".equalsIgnoreCase(loggedInUser.getRole())) {
                        if (redirectUrl != null && !redirectUrl.isEmpty() && redirectUrl.startsWith("/admin")) {
                            redirect(exchange, redirectUrl);
                        } else {
                            redirect(exchange, "/admin");
                        }
                    } else {
                        if (redirectUrl != null && !redirectUrl.isEmpty() && redirectUrl.startsWith("/") && !redirectUrl.startsWith("/admin")) {
                            redirect(exchange, redirectUrl);
                        } else {
                            redirect(exchange, "/home");
                        }
                    }
                } else {
                    // Đăng nhập thất bại -> Ghi nhận lần nhập sai
                    int failedCount = DataStore.recordFailedLogin(username);
                    String errMsg;
                    if (failedCount >= DataStore.MAX_FAILED_LOGIN_ATTEMPTS) {
                        errMsg = DataStore.MSG_ACCOUNT_LOCKED_ATTEMPTS;
                    } else {
                        errMsg = DataStore.MSG_INVALID_CREDENTIALS;
                    }
                    String html = renderLoginPage(errMsg, "", username);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                }
            } else {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
            }
        }
    }

    /**
     * Xử lý giao diện và phân quyền cho khu vực Quản trị viên (/admin/*)
     */
    static class AdminHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            // 1. Kiểm tra xác thực (Authentication)
            if (user == null) {
                String reqUri = exchange.getRequestURI().toString();
                redirect(exchange, "/login?require_login=true&redirect=" + reqUri);
                return;
            }

            // 2. Kiểm tra phân quyền (Authorization - RBAC)
            if (!"ADMIN".equalsIgnoreCase(user.getRole())) {
                // Khách hàng (CUSTOMER) cố tình truy cập trực tiếp URL Admin -> Chặn và chuyển hướng về trang chủ khách hàng
                redirect(exchange, "/home");
                return;
            }

            String path = exchange.getRequestURI().getPath();
            String fileName = "index.html";
            if (path.equals("/admin/books")) {
                fileName = "books.html";
            } else if (path.equals("/admin/orders")) {
                fileName = "orders.html";
            } else if (path.equals("/admin/customers")) {
                fileName = "customers.html";
            } else if (path.equals("/admin/categories")) {
                fileName = "categories.html";
            } else if (path.equals("/admin/promotions")) {
                fileName = "promotions.html";
            } else if (path.equals("/admin/reports")) {
                fileName = "reports.html";
            } else if (path.equals("/admin/chatbot")) {
                fileName = "chatbot.html";
            } else if (path.startsWith("/admin/css/") || path.startsWith("/admin/js/")) {
                new StaticFileHandler().handle(exchange);
                return;
            }

            Path filePath = WEBAPP_DIR.resolve("admin").resolve(fileName);
            if (!Files.exists(filePath)) {
                filePath = WEBAPP_DIR.resolve("admin").resolve("index.html");
            }

            String content = Files.readString(filePath, StandardCharsets.UTF_8);

            // Thay thế thông tin Admin cá nhân
            String adminFullName = (user.getFullName() != null && !user.getFullName().isEmpty()) ? user.getFullName() : user.getUsername();
            String adminAvatar = (user.getAvatar() != null && !user.getAvatar().isEmpty()) ? user.getAvatar() : "https://images.unsplash.com/photo-1534528741775-53994a69daeb?w=150";

            content = content.replace("${adminFullName}", escapeHtml(adminFullName));
            content = content.replace("${adminUsername}", escapeHtml(user.getUsername()));
            content = content.replace("${adminAvatar}", escapeAttr(adminAvatar));

            // Thay thế dữ liệu thống kê tổng quan (Dashboard stats)
            content = content.replace("${totalBooks}", String.valueOf(DataStore.getAllBooks().size()));
            content = content.replace("${totalCustomers}", String.valueOf(DataStore.getAllUsers().size()));
            content = content.replace("${totalOrders}", String.valueOf(DataStore.getAllOrders().size()));
            content = content.replace("${totalRevenue}", "587,000 đ");
            
            // Tính số lượng sách sắp hết hàng (stock <= 5)
            long lowStock = DataStore.getAllBooks().stream().filter(b -> b.getStock() <= 5).count();
            content = content.replace("${lowStockCount}", String.valueOf(lowStock));

            sendResponse(exchange, 200, "text/html; charset=UTF-8", content);
        }
    }

    /**
     * Xử lý GET/POST cho trang Đăng ký (/register)
     */
    static class RegisterHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String method = exchange.getRequestMethod();

            if ("GET".equalsIgnoreCase(method)) {
                User user = getAuthenticatedUser(exchange);
                if (user != null) {
                    redirect(exchange, "/home");
                    return;
                }

                String query = exchange.getRequestURI().getQuery();
                Map<String, String> qp = (query != null) ? parseQueryString(query) : Collections.emptyMap();
                String qFullName = qp.getOrDefault("fullName", "");
                String qUsername = qp.getOrDefault("username", "");
                String qEmail = qp.getOrDefault("email", "");
                String qPhone = qp.getOrDefault("phone", "");
                String qPassword = qp.getOrDefault("password", "");
                String qConfirmPassword = qp.getOrDefault("confirmPassword", "");
                boolean qAgree = "true".equalsIgnoreCase(qp.getOrDefault("agreeTerms", "")) || "1".equals(qp.getOrDefault("agreeTerms", ""));

                String html = renderRegisterPage("", qFullName, qUsername, qEmail, qPhone, qPassword, qConfirmPassword, qAgree);
                sendResponse(exchange, 200, "text/html; charset=UTF-8", html);

            } else if ("POST".equalsIgnoreCase(method)) {
                Map<String, String> params = parseFormData(exchange);
                String fullName = params.getOrDefault("fullName", "").trim();
                String username = params.getOrDefault("username", "").trim();
                String email = params.getOrDefault("email", "").trim();
                String phone = params.getOrDefault("phone", "").trim();
                String password = params.getOrDefault("password", "").trim();
                String confirmPassword = params.getOrDefault("confirmPassword", "").trim();

                if (fullName.isEmpty() || username.isEmpty() || email.isEmpty() || password.isEmpty() || confirmPassword.isEmpty()) {
                    String html = renderRegisterPage("Vui lòng nhập đầy đủ các trường thông tin bắt buộc!", fullName, username, email, phone);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                    return;
                }

                String agreeTerms = params.getOrDefault("agreeTerms", "").trim();
                if (!"true".equalsIgnoreCase(agreeTerms) && !"on".equalsIgnoreCase(agreeTerms) && !"1".equalsIgnoreCase(agreeTerms)) {
                    String html = renderRegisterPage("Bạn chưa đồng ý điều khoản! Yêu cầu phải đồng ý với Điều khoản sử dụng & Chính sách bảo mật mới được đăng ký tài khoản.", fullName, username, email, phone);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                    return;
                }

                if (!com.bookstore.service.EmailValidator.isValid(email)) {
                    String html = renderRegisterPage("Bạn đang nhập sai định dạng email! Vui lòng nhập đúng định dạng email chuẩn (ví dụ: yourname@gmail.com).", fullName, username, email, phone);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                    return;
                }

                if (DataStore.isEmailExists(email)) {
                    String html = renderRegisterPage("Email đã tồn tại! Mỗi email chỉ được đăng ký 1 tài khoản duy nhất. Vui lòng sử dụng email khác hoặc đăng nhập.", fullName, username, email, phone);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                    return;
                }

                if (!isStrongPassword(password)) {
                    String html = renderRegisterPage(PasswordValidator.PASSWORD_REQUIREMENT_MESSAGE, fullName, username, email, phone);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                    return;
                }

                if (!password.equals(confirmPassword)) {
                    String html = renderRegisterPage("Mật khẩu xác nhận không khớp! Vui lòng thử lại.", fullName, username, email, phone);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                    return;
                }

                if (DataStore.findUser(username) != null) {
                    String html = renderRegisterPage("Tên đăng nhập '" + username + "' đã được sử dụng! Vui lòng chọn tên khác.", fullName, "", email, phone);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                    return;
                }

                User newUser = new User(
                        username,
                        password,
                        fullName,
                        email,
                        phone,
                        "CUSTOMER",
                        "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150"
                );

                boolean success = DataStore.registerUser(newUser);
                if (success) {
                    redirect(exchange, "/login?message=register_success");
                } else {
                    String html = renderRegisterPage("Có lỗi khi tạo tài khoản trong cơ sở dữ liệu. Vui lòng thử lại!", fullName, username, email, phone);
                    sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
                }
            } else {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
            }
        }
    }

    /**
     * API kiểm tra định dạng và tính duy nhất của Email (/api/check-email)
     */
    static class ApiCheckEmailHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String email = "";
            if ("GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                String query = exchange.getRequestURI().getQuery();
                if (query != null) {
                    Map<String, String> qp = parseQueryString(query);
                    email = qp.getOrDefault("email", "").trim();
                }
            } else if ("POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                Map<String, String> params = parseFormData(exchange);
                email = params.getOrDefault("email", "").trim();
            }

            if (email.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8",
                        "{\"success\":false,\"code\":\"EMPTY_EMAIL\",\"message\":\"Vui lòng nhập địa chỉ email!\"}");
                return;
            }

            if (!com.bookstore.service.EmailValidator.isValid(email)) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8",
                        "{\"success\":false,\"code\":\"INVALID_EMAIL\",\"message\":\"Bạn đang nhập sai định dạng email! Vui lòng kiểm tra lại cấu trúc email (ví dụ: yourname@gmail.com).\"}");
                return;
            }

            if (DataStore.isEmailExists(email)) {
                sendResponse(exchange, 409, "application/json; charset=UTF-8",
                        "{\"success\":false,\"exists\":true,\"code\":\"EMAIL_EXISTS\",\"message\":\"Email đã tồn tại! Mỗi email chỉ được đăng ký 1 tài khoản duy nhất. Vui lòng sử dụng email khác hoặc đăng nhập.\"}");
                return;
            }

            sendResponse(exchange, 200, "application/json; charset=UTF-8",
                    "{\"success\":true,\"exists\":false,\"message\":\"Email hợp lệ và có thể đăng ký!\"}");
        }
    }

    /**
     * API gửi mã xác thực OTP đăng ký (/api/send-otp)
     */
    static class SendOtpHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            Map<String, String> params = parseFormData(exchange);
            String fullName = params.getOrDefault("fullName", "").trim();
            String username = params.getOrDefault("username", "").trim();
            String email = params.getOrDefault("email", "").trim();
            String phone = params.getOrDefault("phone", "").trim();
            String password = params.getOrDefault("password", "").trim();
            String confirmPassword = params.getOrDefault("confirmPassword", "").trim();
            String channel = params.getOrDefault("otpChannel", "").trim();

            if (fullName.isEmpty() || username.isEmpty() || password.isEmpty() || confirmPassword.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng điền đầy đủ các thông tin bắt buộc!\"}");
                return;
            }

            if (email.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng nhập địa chỉ Email để nhận mã xác thực OTP!\"}");
                return;
            }

            if (!com.bookstore.service.EmailValidator.isValid(email)) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"code\":\"INVALID_EMAIL\",\"message\":\"Bạn đang nhập sai định dạng email! Vui lòng nhập đúng định dạng email chuẩn (ví dụ: yourname@gmail.com).\"}");
                return;
            }

            String agreeTerms = params.getOrDefault("agreeTerms", "").trim();
            if (!"true".equalsIgnoreCase(agreeTerms) && !"on".equalsIgnoreCase(agreeTerms) && !"1".equalsIgnoreCase(agreeTerms)) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"code\":\"TERMS_NOT_AGREED\",\"message\":\"Bạn chưa đồng ý điều khoản và yêu cầu phải đồng ý điều khoản mới được đăng ký tài khoản.\"}");
                return;
            }

            if (DataStore.isEmailExists(email)) {
                sendResponse(exchange, 409, "application/json; charset=UTF-8", "{\"success\":false,\"code\":\"EMAIL_EXISTS\",\"message\":\"Email đã tồn tại! Mỗi email chỉ được đăng ký 1 tài khoản duy nhất. Vui lòng sử dụng email khác hoặc đăng nhập bằng tài khoản hiện có.\"}");
                return;
            }

            if (!isStrongPassword(password)) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"" + escapeJson(PasswordValidator.PASSWORD_REQUIREMENT_MESSAGE) + "\"}");
                return;
            }

            if (!password.equals(confirmPassword)) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Mật khẩu xác nhận không trùng khớp!\"}");
                return;
            }

            channel = "email";

            if (DataStore.findUser(username) != null) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tên đăng nhập '" + escapeJson(username).replace("\"", "") + "' đã được sử dụng! Vui lòng chọn tên khác.\"}");
                return;
            }

            User pendingUser = new User(
                    username,
                    password,
                    fullName,
                    email,
                    phone,
                    "CUSTOMER",
                    "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150"
            );

            DataStore.OtpSession session = DataStore.createOtpSession(pendingUser, channel);
            boolean realSmsConfigured = com.bookstore.service.OtpSenderService.isConfigured();
            boolean realEmailConfigured = com.bookstore.service.EmailService.isConfigured();

            String jsonResponse = String.format(
                    "{\"success\":true,\"message\":\"Mã xác thực OTP đã được gửi thành công!\",\"channel\":%s,\"target\":%s,\"isRealSms\":%b,\"isRealEmail\":%b}",
                    escapeJson(session.getChannel()),
                    escapeJson(session.getTarget()),
                    realSmsConfigured,
                    realEmailConfigured
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", jsonResponse);
        }
    }

    /**
     * API xác thực mã OTP và hoàn tất đăng ký (/api/verify-otp)
     */
    static class VerifyOtpHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            Map<String, String> params = parseFormData(exchange);
            String username = params.getOrDefault("username", "").trim();
            String otp = params.getOrDefault("otp", "").trim();

            if (username.isEmpty() || otp.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng nhập mã xác thực OTP 6 số!\"}");
                return;
            }

            DataStore.OtpSession session = DataStore.getOtpSession(username);
            if (session == null) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Phiên xác thực không tồn tại hoặc đã hết hạn. Vui lòng thử lại!\"}");
                return;
            }

            if (session.isExpired()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Mã OTP đã hết hạn (sau 2 phút). Vui lòng bấm gửi lại mã mới!\"}");
                return;
            }

            if (!session.getCode().equals(otp)) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Mã OTP không chính xác! Vui lòng kiểm tra lại.\"}");
                return;
            }

            boolean registered = DataStore.verifyAndRegister(username, otp);
            if (registered) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Đăng ký tài khoản thành công!\",\"redirect\":\"login?message=register_success\"}");
            } else {
                sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Có lỗi khi lưu vào cơ sở dữ liệu MySQL. Vui lòng thử lại!\"}");
            }
        }
    }

    /**
     * Xử lý giao diện trang Quên mật khẩu (/forgot-password)
     */
    static class ForgotPasswordPageHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }
            Path templatePath = WEBAPP_DIR.resolve("forgot-password.html");
            String content;
            try {
                content = Files.readString(templatePath, StandardCharsets.UTF_8);
            } catch (IOException e) {
                content = "<h1>Forgot Password Template Missing</h1>";
            }
            sendResponse(exchange, 200, "text/html; charset=UTF-8", content);
        }
    }

    /**
     * API gửi mã OTP quên mật khẩu đến Gmail (/api/forgot-password/send-otp)
     */
    static class ApiForgotPasswordSendOtpHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            Map<String, String> params = parseFormData(exchange);
            String email = params.getOrDefault("email", "").trim();
            if (email.isEmpty()) {
                try {
                    String body = readRequestBody(exchange);
                    if (body != null && body.contains("\"email\"")) {
                        int start = body.indexOf("\"email\"");
                        int valStart = body.indexOf(":", start) + 1;
                        int valEnd = body.indexOf("\"", body.indexOf("\"", valStart) + 1);
                        if (valStart > 0 && valEnd > valStart) {
                            email = body.substring(body.indexOf("\"", valStart) + 1, valEnd).trim();
                        }
                    }
                } catch (Exception ignored) {}
            }

            if (email.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng nhập địa chỉ email của bạn!\"}");
                return;
            }

            DataStore.PasswordResetResult result = DataStore.requestPasswordResetOtp(email);
            int statusCode = result.success ? 200 : 400;
            String json = String.format("{\"success\":%b,\"message\":%s,\"cooldown\":%d}",
                    result.success, escapeJson(result.message), result.cooldownSeconds);
            sendResponse(exchange, statusCode, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API xác thực mã OTP quên mật khẩu (/api/forgot-password/verify-otp)
     */
    static class ApiForgotPasswordVerifyOtpHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            Map<String, String> params = parseFormData(exchange);
            String email = params.getOrDefault("email", "").trim();
            String otp = params.getOrDefault("otp", "").trim();

            if (email.isEmpty() || otp.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng nhập đầy đủ email và mã OTP!\"}");
                return;
            }

            DataStore.PasswordResetVerifyResult result = DataStore.verifyPasswordResetOtp(email, otp);
            int statusCode = result.success ? 200 : 400;
            String json = String.format("{\"success\":%b,\"message\":%s,\"resetToken\":%s}",
                    result.success, escapeJson(result.message), escapeJson(result.resetToken));
            sendResponse(exchange, statusCode, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API thiết lập mật khẩu mới (/api/forgot-password/reset-password)
     */
    static class ApiForgotPasswordResetHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            Map<String, String> params = parseFormData(exchange);
            String email = params.getOrDefault("email", "").trim();
            String resetToken = params.getOrDefault("resetToken", "").trim();
            String newPassword = params.getOrDefault("newPassword", "");
            String confirmPassword = params.getOrDefault("confirmPassword", "");

            if (email.isEmpty() || resetToken.isEmpty() || newPassword.isEmpty() || confirmPassword.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng điền đầy đủ các thông tin bắt buộc!\"}");
                return;
            }

            DataStore.PasswordResetResult result = DataStore.executePasswordReset(email, resetToken, newPassword, confirmPassword);
            if (result.success) {
                User user = DataStore.findUserByEmail(email);
                if (user != null) {
                    invalidateUserSessions(user.getUsername());
                }
            }

            int statusCode = result.success ? 200 : 400;
            String json = String.format("{\"success\":%b,\"message\":%s}",
                    result.success, escapeJson(result.message));
            sendResponse(exchange, statusCode, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * Xử lý GET cho trang Chủ (/home)
     */
    static class HomeHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/home/css/") || path.startsWith("/home/js/") || path.startsWith("/home/images/")) {
                new StaticFileHandler().handle(exchange);
                return;
            }

            User user = getAuthenticatedUser(exchange);

            // Đọc các tham số tìm kiếm & lọc đa tiêu chí
            String query = exchange.getRequestURI().getQuery();
            String keyword = "";
            String category = "Tất cả";
            String author = "Tất cả";
            String publisher = "Tất cả";
            String stockStatus = "all";
            Double minPrice = null;
            Double maxPrice = null;

            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                if (qp.containsKey("q")) keyword = qp.get("q");
                if (qp.containsKey("category")) category = qp.get("category");
                if (qp.containsKey("author")) author = qp.get("author");
                if (qp.containsKey("publisher")) publisher = qp.get("publisher");
                if (qp.containsKey("stockStatus")) stockStatus = qp.get("stockStatus");
                if (qp.containsKey("minPrice")) {
                    try { minPrice = Double.parseDouble(qp.get("minPrice")); } catch (NumberFormatException ignored) {}
                }
                if (qp.containsKey("maxPrice")) {
                    try { maxPrice = Double.parseDouble(qp.get("maxPrice")); } catch (NumberFormatException ignored) {}
                }
            }

            List<Book> books = DataStore.searchBooks(keyword, category, author, publisher, minPrice, maxPrice, stockStatus);
            List<String> categories = DataStore.getCategories();
            List<String> authors = DataStore.getAuthors();
            List<String> publishers = DataStore.getPublishers();
            List<DataStore.PromotionItem> promotions = DataStore.getPromotions();

            String html = renderHomePage(user, books, categories, authors, publishers, promotions,
                                         category, author, publisher, minPrice, maxPrice, stockStatus, keyword);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    /**
     * Xử lý Đăng xuất (/logout)
     */
    static class LogoutHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String token = getSessionToken(exchange);
            if (token != null) {
                activeSessions.remove(token);
            }
            exchange.getResponseHeaders().add("Set-Cookie", "BOOKSTORE_SESSION=; Path=/; Max-Age=0");
            redirect(exchange, "/login?message=logged_out");
        }
    }

    /**
     * Xử lý GET/POST cho trang Hồ sơ tài khoản (/profile)
     */
    static class ProfileHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                redirect(exchange, "/login?require_login=true");
                return;
            }

            User freshUser = DataStore.findUser(user.getUsername());
            if (freshUser != null) {
                user = freshUser;
            }

            String method = exchange.getRequestMethod();
            if ("GET".equalsIgnoreCase(method)) {
                String query = exchange.getRequestURI().getQuery();
                String activeTab = "profile";
                if (query != null && (query.contains("tab=orders") || query.contains("orders"))) {
                    activeTab = "orders";
                } else if (query != null && (query.contains("tab=password") || query.contains("password"))) {
                    activeTab = "password";
                }
                String html = renderProfilePage(user, activeTab, "", "");
                sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
            } else if ("POST".equalsIgnoreCase(method)) {
                Map<String, String> params = parseFormData(exchange);
                String action = params.getOrDefault("action", "").trim();
                String activeTab = "profile";
                String successMsg = "";
                String errorMsg = "";

                if ("updateProfile".equalsIgnoreCase(action)) {
                    String fullName = params.getOrDefault("fullName", "").trim();
                    String email = params.getOrDefault("email", "").trim();
                    String phone = params.getOrDefault("phone", "").trim();
                    String avatar = params.getOrDefault("avatar", "").trim();

                    if (fullName.isEmpty()) {
                        errorMsg = "Họ và tên không được để trống!";
                    } else {
                        boolean ok = DataStore.updateUserProfile(user.getUsername(), fullName, email, phone, avatar);
                        if (ok) {
                            successMsg = "Cập nhật hồ sơ tài khoản thành công!";
                            User updated = DataStore.findUser(user.getUsername());
                            if (updated != null) user = updated;
                        } else {
                            errorMsg = "Có lỗi xảy ra khi lưu thông tin vào cơ sở dữ liệu!";
                        }
                    }
                    activeTab = "profile";

                } else if ("changePassword".equalsIgnoreCase(action)) {
                    activeTab = "password";
                    String oldPassword = params.getOrDefault("oldPassword", "").trim();
                    String newPassword = params.getOrDefault("newPassword", "").trim();
                    String confirmPassword = params.getOrDefault("confirmPassword", "").trim();

                    if (oldPassword.isEmpty()) {
                        errorMsg = "Vui lòng nhập mật khẩu hiện tại!";
                    } else if (newPassword.isEmpty()) {
                        errorMsg = "Vui lòng nhập mật khẩu mới!";
                    } else if (newPassword.length() < 8) {
                        errorMsg = "Mật khẩu mới phải có tối thiểu 8 ký tự!";
                    } else if (!isStrongPassword(newPassword)) {
                        errorMsg = PasswordValidator.PASSWORD_REQUIREMENT_MESSAGE;
                    } else if (!newPassword.equals(confirmPassword)) {
                        errorMsg = "Mật khẩu xác nhận không trùng khớp!";
                    } else {
                        String result = DataStore.changePassword(user.getUsername(), oldPassword, newPassword);
                        if (result == null) {
                            successMsg = "Đổi mật khẩu thành công! Hãy ghi nhớ mật khẩu mới của bạn.";
                        } else {
                            errorMsg = result;
                        }
                    }
                }

                // Hỗ trợ phản hồi AJAX JSON nếu gọi qua fetch/XMLHttpRequest
                String accept = exchange.getRequestHeaders().getFirst("Accept");
                String requestedWith = exchange.getRequestHeaders().getFirst("X-Requested-With");
                if ((accept != null && accept.contains("application/json")) || "XMLHttpRequest".equalsIgnoreCase(requestedWith)) {
                    boolean isSuccess = errorMsg.isEmpty();
                    String json = String.format("{\"success\":%b,\"message\":%s,\"activeTab\":%s}",
                            isSuccess,
                            escapeJson(isSuccess ? successMsg : errorMsg),
                            escapeJson(activeTab));
                    sendResponse(exchange, isSuccess ? 200 : 400, "application/json; charset=UTF-8", json);
                    return;
                }

                String html = renderProfilePage(user, activeTab, successMsg, errorMsg);
                sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
            } else {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
            }
        }
    }

    /**
     * Xử lý điều hướng và hiển thị trang Giỏ hàng (/cart)
     */
    /**
     * Xử lý điều hướng và hiển thị trang Giỏ hàng (/cart)
     */
    static class CartHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                redirect(exchange, "/login?redirect=/cart&require_login=true");
                return;
            }
            String html = renderCartPage(user);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    /**
     * Xử lý hiển thị trang Đặt hàng & Thanh toán (/checkout)
     * Nghiệp vụ: Kiểm tra đã đăng nhập chưa, nếu chưa yêu cầu đăng nhập.
     */
    static class CheckoutHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                redirect(exchange, "/login?redirect=/checkout&require_login=true");
                return;
            }
            String html = renderContentPage("checkout.html", user);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    /**
     * Xử lý hiển thị trang Xác nhận đơn hàng thành công (/order-success)
     */
    static class OrderSuccessHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            String html = renderContentPage("order-success.html", user);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    /**
     * API lấy thông tin người dùng, danh sách địa chỉ, voucher và phương thức thanh toán
     */
    static class ApiCheckoutInfoHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"needLogin\":true,\"message\":\"Vui lòng đăng nhập để tiếp tục đặt hàng!\"}");
                return;
            }

            List<Address> addresses = DataStore.getAddressesByUsername(user.getUsername());
            List<Voucher> vouchers = DataStore.getActiveVouchers();
            List<PaymentMethod> pms = DataStore.getPaymentMethods();

            StringBuilder sb = new StringBuilder("{");
            sb.append("\"success\":true,");
            sb.append("\"user\":{")
              .append("\"username\":").append(escapeJson(user.getUsername())).append(",")
              .append("\"fullName\":").append(escapeJson(user.getFullName())).append(",")
              .append("\"phone\":").append(escapeJson(user.getPhone() != null ? user.getPhone() : "")).append(",")
              .append("\"email\":").append(escapeJson(user.getEmail() != null ? user.getEmail() : "")).append("},");

            // Danh sách địa chỉ (DIA_CHI)
            sb.append("\"addresses\":[");
            for (int i = 0; i < addresses.size(); i++) {
                Address a = addresses.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format("{\"id\":%d,\"recipientName\":%s,\"phone\":%s,\"addressDetail\":%s,\"province\":%s,\"district\":%s,\"ward\":%s,\"fullAddress\":%s,\"isDefault\":%b}",
                        a.getId(),
                        escapeJson(a.getRecipientName()),
                        escapeJson(a.getPhone()),
                        escapeJson(a.getAddressDetail()),
                        escapeJson(a.getProvince()),
                        escapeJson(a.getDistrict()),
                        escapeJson(a.getWard()),
                        escapeJson(a.getFullAddress()),
                        a.isDefault()
                ));
            }
            sb.append("],");

            // Danh sách mã giảm giá (MA_GIAM_GIA) - Chỉ hiển thị mã còn hiệu lực sử dụng
            sb.append("\"vouchers\":[");
            boolean firstVoucher = true;
            for (int i = 0; i < vouchers.size(); i++) {
                Voucher v = vouchers.get(i);
                if (!"ACTIVE".equalsIgnoreCase(v.getStatusCode())) continue;
                if (!firstVoucher) sb.append(",");
                firstVoucher = false;
                sb.append(String.format("{\"id\":%d,\"code\":%s,\"title\":%s,\"description\":%s,\"discountType\":%s,\"discountValue\":%.0f,\"minOrderAmount\":%.0f,\"maxOrderAmount\":%.0f,\"maxDiscountAmount\":%.0f,\"startDate\":%s,\"endDate\":%s,\"usageLimit\":%d,\"usedCount\":%d,\"category\":%s,\"voucherType\":%s}",
                        v.getId(),
                        escapeJson(v.getCode()),
                        escapeJson(v.getTitle()),
                        escapeJson(v.getDescription()),
                        escapeJson(v.getDiscountType()),
                        v.getDiscountValue(),
                        v.getMinOrderAmount(),
                        v.getMaxOrderAmount(),
                        v.getMaxDiscountAmount(),
                        escapeJson(v.getStartDate() != null ? v.getStartDate() : ""),
                        escapeJson(v.getEndDate() != null ? v.getEndDate() : ""),
                        v.getUsageLimit(),
                        v.getUsedCount(),
                        escapeJson(v.getVoucherType()),
                        escapeJson(v.getVoucherType())
                ));
            }
            sb.append("],");

            // Danh sách phương thức thanh toán (PHUONG_THUC_TT)
            sb.append("\"paymentMethods\":[");
            for (int i = 0; i < pms.size(); i++) {
                PaymentMethod pm = pms.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format("{\"id\":%d,\"code\":%s,\"name\":%s,\"description\":%s}",
                        pm.getId(),
                        escapeJson(pm.getCode()),
                        escapeJson(pm.getName()),
                        escapeJson(pm.getDescription())
                ));
            }
            sb.append("]}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }
    }

    /**
     * API thêm địa chỉ nhận hàng mới cho tài khoản đang đăng nhập (Bảng DIA_CHI)
     */
    static class ApiCheckoutAddressHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"needLogin\":true,\"message\":\"Vui lòng đăng nhập!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String recipientName = extractJsonString(body, "recipientName");
            String phone = extractJsonString(body, "phone");
            String addressDetail = extractJsonString(body, "addressDetail");
            String province = extractJsonString(body, "province");
            String district = extractJsonString(body, "district");
            String ward = extractJsonString(body, "ward");
            boolean isDefault = extractJsonBoolean(body, "isDefault", false);

            String cleanPhone = phone != null ? phone.replaceAll("[\\s.-]", "") : "";
            if (recipientName == null || recipientName.trim().isEmpty() ||
                cleanPhone.isEmpty() || !cleanPhone.matches("^[0-9]{9,11}$") ||
                addressDetail == null || addressDetail.trim().isEmpty() ||
                province == null || province.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ. Vui lòng nhập lại thông tin nhận hàng!\"}");
                return;
            }

            int addressId = extractJsonInt(body, "id", 0);
            if (addressId <= 0) {
                addressId = extractJsonInt(body, "addressId", 0);
            }

            Address addr;
            String successMsg;
            if (addressId > 0) {
                addr = DataStore.updateAddress(addressId, user.getUsername(), recipientName, phone, addressDetail, province, district, ward, isDefault);
                successMsg = "Đã cập nhật địa chỉ nhận hàng thành công!";
            } else {
                addr = DataStore.addAddress(user.getUsername(), recipientName, phone, addressDetail, province, district, ward, isDefault);
                successMsg = "Đã thêm địa chỉ nhận hàng thành công!";
            }

            if (addr == null) {
                sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không thể lưu địa chỉ nhận hàng!\"}");
                return;
            }

            String json = String.format("{\"success\":true,\"message\":%s,\"address\":{\"id\":%d,\"recipientName\":%s,\"phone\":%s,\"addressDetail\":%s,\"province\":%s,\"district\":%s,\"ward\":%s,\"fullAddress\":%s,\"isDefault\":%b}}",
                    escapeJson(successMsg),
                    addr.getId(),
                    escapeJson(addr.getRecipientName()),
                    escapeJson(addr.getPhone()),
                    escapeJson(addr.getAddressDetail()),
                    escapeJson(addr.getProvince()),
                    escapeJson(addr.getDistrict()),
                    escapeJson(addr.getWard()),
                    escapeJson(addr.getFullAddress()),
                    addr.isDefault()
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    static class CalculatedDiscounts {
        Voucher productVoucher;
        Voucher shippingVoucher;
        double productDiscount;
        double shippingDiscount;
        double baseShippingFee;
        double effectiveShippingFee;
        double totalDiscount;
        double finalTotal;
        String combinedVoucherCode = "";
    }

    static CalculatedDiscounts calculateDiscounts(String productCode, String shippingCode, String fallbackCode, double subtotal) {
        CalculatedDiscounts cd = new CalculatedDiscounts();
        cd.baseShippingFee = subtotal >= 250000 ? 0 : 30000;

        Voucher prodV = null;
        Voucher shipV = null;

        if (productCode != null && !productCode.trim().isEmpty()) {
            Voucher v = DataStore.findVoucher(productCode.trim());
            if (v != null && !v.isShippingVoucher()) prodV = v;
        }
        if (shippingCode != null && !shippingCode.trim().isEmpty()) {
            Voucher v = DataStore.findVoucher(shippingCode.trim());
            if (v != null && v.isShippingVoucher()) shipV = v;
        }

        if (prodV == null && shipV == null && fallbackCode != null && !fallbackCode.trim().isEmpty()) {
            String[] parts = fallbackCode.split("[,+]");
            for (String part : parts) {
                String c = part.trim();
                if (!c.isEmpty()) {
                    Voucher v = DataStore.findVoucher(c);
                    if (v != null) {
                        if (v.isShippingVoucher() && shipV == null) {
                            shipV = v;
                        } else if (!v.isShippingVoucher() && prodV == null) {
                            prodV = v;
                        }
                    }
                }
            }
        }

        if (prodV != null && prodV.validate(subtotal) == null) {
            cd.productVoucher = prodV;
            cd.productDiscount = prodV.calculateDiscount(subtotal);
        }

        if (shipV != null && shipV.validate(subtotal) == null) {
            cd.shippingVoucher = shipV;
            cd.shippingDiscount = shipV.calculateShippingDiscount(subtotal, cd.baseShippingFee);
        }

        cd.effectiveShippingFee = Math.max(0, cd.baseShippingFee - cd.shippingDiscount);
        cd.totalDiscount = cd.productDiscount + cd.shippingDiscount;
        cd.finalTotal = Math.max(0, subtotal - cd.productDiscount + cd.effectiveShippingFee);

        List<String> codes = new ArrayList<>();
        if (cd.productVoucher != null) codes.add(cd.productVoucher.getCode());
        if (cd.shippingVoucher != null) codes.add(cd.shippingVoucher.getCode());
        cd.combinedVoucherCode = String.join(", ", codes);

        return cd;
    }

    /**
     * API kiểm tra mã giảm giá (Bước 4 - Hỗ trợ cả 2 loại mã: Giảm giá sản phẩm & Vận chuyển)
     */
    static class ApiValidateVoucherHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String code = extractJsonString(body, "code");
            String productCode = extractJsonString(body, "productCode");
            String shippingCode = extractJsonString(body, "shippingCode");

            if ((code == null || code.trim().isEmpty()) &&
                (productCode == null || productCode.trim().isEmpty()) &&
                (shippingCode == null || shippingCode.trim().isEmpty())) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng nhập mã giảm giá!\"}");
                return;
            }

            List<OrderItemReq> items = extractOrderItems(body);
            if (items.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Đơn hàng chưa có sản phẩm nào để tính giảm giá!\"}");
                return;
            }

            // Tự tính lại tổng tiền từ DB/DataStore - Không tin giá frontend gửi lên
            double subtotal = 0;
            for (OrderItemReq req : items) {
                Book b = DataStore.getBookById(req.bookId);
                if (b != null) {
                    subtotal += b.getPrice() * req.quantity;
                }
            }

            double baseShippingFee = subtotal >= 250000 ? 0 : 30000;

            // Nếu chỉ truyền 1 mã `code` đơn lẻ
            if (code != null && !code.trim().isEmpty() && (productCode == null || productCode.trim().isEmpty()) && (shippingCode == null || shippingCode.trim().isEmpty())) {
                Voucher v = DataStore.findVoucher(code);
                if (v == null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson("Mã giảm giá '" + code.trim().toUpperCase() + "' không hợp lệ hoặc không tồn tại. Vui lòng kiểm tra lại mã giảm giá!") + "}");
                    return;
                }

                String validationError = v.validate(subtotal);
                if (validationError != null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson(validationError) + "}");
                    return;
                }

                String category = v.getVoucherType();
                double discountAmount = 0;
                double effectiveShippingFee = baseShippingFee;

                if ("SHIPPING".equalsIgnoreCase(category)) {
                    double shipDiscount = v.calculateShippingDiscount(subtotal, baseShippingFee);
                    discountAmount = shipDiscount;
                    effectiveShippingFee = Math.max(0, baseShippingFee - shipDiscount);
                } else {
                    discountAmount = v.calculateDiscount(subtotal);
                }

                double finalTotal = Math.max(0, subtotal - (("PRODUCT".equalsIgnoreCase(category)) ? discountAmount : 0) + effectiveShippingFee);

                String json = String.format("{\"success\":true,\"message\":\"Áp dụng mã giảm giá thành công!\",\"code\":%s,\"title\":%s,\"category\":%s,\"voucherType\":%s,\"discountAmount\":%.0f,\"subtotal\":%.0f,\"shippingFee\":%.0f,\"effectiveShippingFee\":%.0f,\"finalTotal\":%.0f}",
                        escapeJson(v.getCode()),
                        escapeJson(v.getTitle()),
                        escapeJson(category),
                        escapeJson(category),
                        discountAmount,
                        subtotal,
                        baseShippingFee,
                        effectiveShippingFee,
                        finalTotal
                );
                sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
                return;
            }

            // Nếu truyền đồng thời hoặc riêng biệt productCode / shippingCode
            Voucher prodV = null;
            double prodDiscount = 0;
            if (productCode != null && !productCode.trim().isEmpty()) {
                prodV = DataStore.findVoucher(productCode);
                if (prodV == null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson("Mã giảm giá sản phẩm '" + productCode.trim().toUpperCase() + "' không tồn tại!") + "}");
                    return;
                }
                if (prodV.isShippingVoucher()) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson("Mã '" + productCode.trim().toUpperCase() + "' là mã vận chuyển, không được dùng làm mã sản phẩm!") + "}");
                    return;
                }
                String err = prodV.validate(subtotal);
                if (err != null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson(err) + "}");
                    return;
                }
                prodDiscount = prodV.calculateDiscount(subtotal);
            }

            Voucher shipV = null;
            double shipDiscount = 0;
            if (shippingCode != null && !shippingCode.trim().isEmpty()) {
                shipV = DataStore.findVoucher(shippingCode);
                if (shipV == null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson("Mã miễn phí vận chuyển '" + shippingCode.trim().toUpperCase() + "' không tồn tại!") + "}");
                    return;
                }
                if (!shipV.isShippingVoucher()) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson("Mã '" + shippingCode.trim().toUpperCase() + "' là mã sản phẩm, không được dùng làm mã vận chuyển!") + "}");
                    return;
                }
                String err = shipV.validate(subtotal);
                if (err != null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson(err) + "}");
                    return;
                }
                shipDiscount = shipV.calculateShippingDiscount(subtotal, baseShippingFee);
            }

            double effectiveShippingFee = Math.max(0, baseShippingFee - shipDiscount);
            double totalDiscount = prodDiscount + shipDiscount;
            double finalTotal = Math.max(0, subtotal - prodDiscount + effectiveShippingFee);

            String json = String.format("{\"success\":true,\"message\":\"Áp dụng mã giảm giá thành công!\"," +
                    "\"productCode\":%s,\"productTitle\":%s,\"productDiscount\":%.0f," +
                    "\"shippingCode\":%s,\"shippingTitle\":%s,\"shippingDiscount\":%.0f," +
                    "\"subtotal\":%.0f,\"shippingFee\":%.0f,\"effectiveShippingFee\":%.0f,\"totalDiscount\":%.0f,\"finalTotal\":%.0f}",
                    escapeJson(prodV != null ? prodV.getCode() : ""),
                    escapeJson(prodV != null ? prodV.getTitle() : ""),
                    prodDiscount,
                    escapeJson(shipV != null ? shipV.getCode() : ""),
                    escapeJson(shipV != null ? shipV.getTitle() : ""),
                    shipDiscount,
                    subtotal,
                    baseShippingFee,
                    effectiveShippingFee,
                    totalDiscount,
                    finalTotal
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API Đặt hàng chính (Bước 5 & 6 - Kiểm tra tồn kho KHO, tự tính giá, tạo đơn, trừ kho)
     */
    static class ApiPlaceOrderHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            // Kiểm tra đăng nhập
            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"needLogin\":true,\"message\":\"Vui lòng đăng nhập để tiếp tục đặt hàng!\"}");
                return;
            }

            String body = readRequestBody(exchange);

            // Kiểm tra chống nhấn Đặt hàng nhiều lần (Anti-duplicate / Debouncing)
            String clientRequestId = extractJsonString(body, "clientRequestId");
            if (clientRequestId != null && !clientRequestId.trim().isEmpty()) {
                if (processedRequestIds.contains(clientRequestId)) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Yêu cầu đặt hàng đang được xử lý, vui lòng không nhấn gửi lại nhiều lần!\"}");
                    return;
                }
                processedRequestIds.add(clientRequestId);
            }

            Long lastOrderTime = userLastOrderTime.get(user.getUsername().toLowerCase());
            if (lastOrderTime != null && System.currentTimeMillis() - lastOrderTime < 1500) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thao tác đặt hàng quá nhanh, vui lòng chờ trong giây lát!\"}");
                return;
            }
            userLastOrderTime.put(user.getUsername().toLowerCase(), System.currentTimeMillis());

            int addressId = extractJsonInt(body, "addressId", 0);
            String paymentMethod = extractJsonString(body, "paymentMethod");
            if (paymentMethod == null || paymentMethod.trim().isEmpty()) paymentMethod = "COD";
            paymentMethod = paymentMethod.trim().toUpperCase();

            String voucherCode = extractJsonString(body, "voucherCode");
            String productVoucherCode = extractJsonString(body, "productVoucherCode");
            String shippingVoucherCode = extractJsonString(body, "shippingVoucherCode");
            String note = extractJsonString(body, "note");
            if (note == null) note = "";
            boolean isBuyNow = extractJsonBoolean(body, "isBuyNow", false);

            List<OrderItemReq> reqItems = extractOrderItems(body);
            if (reqItems.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Danh sách sản phẩm đang trống! Vui lòng chọn ít nhất một cuốn sách để đặt hàng.\"}");
                return;
            }

            // Kiểm tra thông tin nhận hàng (Chỉ cho phép địa chỉ thuộc tài khoản và hợp lệ, đầy đủ)
            Address address = DataStore.getAddressById(addressId, user.getUsername());
            if (address == null) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ. Vui lòng nhập lại thông tin nhận hàng!\"}");
                return;
            }

            String cleanPhone = address.getPhone() != null ? address.getPhone().replaceAll("[\\s.-]", "") : "";
            if (address.getRecipientName() == null || address.getRecipientName().trim().isEmpty() ||
                cleanPhone.isEmpty() || !cleanPhone.matches("^[0-9]{9,11}$") ||
                address.getAddressDetail() == null || address.getAddressDetail().trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ. Vui lòng nhập lại thông tin nhận hàng!\"}");
                return;
            }

            // Xây dựng danh sách chi tiết đơn hàng và TỰ TÍNH LẠI GIÁ BẰNG BACKEND
            List<OrderItem> orderItems = new ArrayList<>();
            double subtotal = 0;
            for (OrderItemReq req : reqItems) {
                Book b = DataStore.getBookById(req.bookId);
                if (b == null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Sản phẩm có mã ID " + req.bookId + " không tồn tại trên hệ thống!\"}");
                    return;
                }
                if (b.isDiscontinued()) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Sản phẩm '" + escapeJson(b.getTitle()) + "' đã ngừng kinh doanh, không thể đặt hàng!\"}");
                    return;
                }
                OrderItem oi = new OrderItem(b.getId(), b.getCode(), b.getTitle(), b.getImage(), b.getPrice(), req.quantity);
                orderItems.add(oi);
                subtotal += b.getPrice() * req.quantity;
            }

            // Bước 2: KIỂM TRA TỒN KHO (KHO)
            StringBuilder stockErrorMsg = new StringBuilder();
            if (!DataStore.checkStockAvailable(orderItems, stockErrorMsg)) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"stockError\":true,\"message\":" + escapeJson(stockErrorMsg.toString()) + "}");
                return;
            }

            // Bước 4: Kiểm tra và tính mã giảm giá (Hỗ trợ 1 mã sản phẩm + 1 mã vận chuyển)
            if (productVoucherCode != null && !productVoucherCode.trim().isEmpty()) {
                Voucher pv = DataStore.findVoucher(productVoucherCode.trim());
                if (pv == null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson("Mã giảm giá sản phẩm '" + productVoucherCode.trim().toUpperCase() + "' không tồn tại!") + "}");
                    return;
                }
                if (pv.isShippingVoucher()) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson("Mã '" + pv.getCode() + "' là mã vận chuyển, không được dùng làm mã sản phẩm!") + "}");
                    return;
                }
                String err = pv.validate(subtotal);
                if (err != null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson(err) + "}");
                    return;
                }
            }

            if (shippingVoucherCode != null && !shippingVoucherCode.trim().isEmpty()) {
                Voucher sv = DataStore.findVoucher(shippingVoucherCode.trim());
                if (sv == null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson("Mã vận chuyển '" + shippingVoucherCode.trim().toUpperCase() + "' không tồn tại!") + "}");
                    return;
                }
                if (!sv.isShippingVoucher()) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson("Mã '" + sv.getCode() + "' là mã sản phẩm, không được dùng làm mã vận chuyển!") + "}");
                    return;
                }
                String err = sv.validate(subtotal);
                if (err != null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":" + escapeJson(err) + "}");
                    return;
                }
            }

            CalculatedDiscounts cd = calculateDiscounts(productVoucherCode, shippingVoucherCode, voucherCode, subtotal);
            double discountAmount = cd.totalDiscount;
            double shippingFee = cd.effectiveShippingFee;
            double totalAmount = cd.finalTotal;
            String finalVoucherCode = cd.combinedVoucherCode;

            // BƯỚC 6: XỬ LÝ PHƯƠNG THỨC THANH TOÁN
            if ("ONLINE".equalsIgnoreCase(paymentMethod)) {
                // Thanh toán trực tuyến: Trả về thông tin chuyển khoản / cổng thanh toán (CHƯA TRỪ KHO)
                StringBuilder itemsJson = new StringBuilder("[");
                for (int i = 0; i < orderItems.size(); i++) {
                    OrderItem oi = orderItems.get(i);
                    if (i > 0) itemsJson.append(",");
                    itemsJson.append(String.format("{\"bookId\":%d,\"bookTitle\":%s,\"quantity\":%d,\"price\":%.0f,\"subtotal\":%.0f}",
                            oi.getBookId(),
                            escapeJson(oi.getBookTitle()),
                            oi.getQuantity(),
                            oi.getPrice(),
                            oi.getSubtotal()
                    ));
                }
                itemsJson.append("]");

                String json = String.format("{\"success\":true,\"needsOnlineModal\":true,\"subtotal\":%.0f,\"discountAmount\":%.0f,\"shippingFee\":%.0f,\"totalAmount\":%.0f,\"recipientName\":%s,\"recipientPhone\":%s,\"deliveryAddress\":%s,\"voucherCode\":%s,\"productVoucherCode\":%s,\"shippingVoucherCode\":%s,\"addressId\":%d,\"note\":%s,\"items\":%s,\"isBuyNow\":%b}",
                        subtotal,
                        discountAmount,
                        shippingFee,
                        totalAmount,
                        escapeJson(address.getRecipientName()),
                        escapeJson(address.getPhone()),
                        escapeJson(address.getFullAddress()),
                        escapeJson(finalVoucherCode),
                        escapeJson(cd.productVoucher != null ? cd.productVoucher.getCode() : ""),
                        escapeJson(cd.shippingVoucher != null ? cd.shippingVoucher.getCode() : ""),
                        address.getId(),
                        escapeJson(note),
                        itemsJson.toString(),
                        isBuyNow
                );
                sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
                return;
            }

            // Thanh toán COD (Tiền mặt khi nhận hàng):
            // 1. Trừ kho nguyên tử (Atomic deduction)
            boolean deducted = DataStore.deductStock(orderItems);
            if (!deducted) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Số lượng sản phẩm trong kho vừa thay đổi, không đủ để hoàn tất đơn hàng!\"}");
                return;
            }

            // 2. Tạo đơn hàng và chi tiết đơn hàng (DON_HANG, CT_DON_HANG)
            Order order = DataStore.createOrder(
                    user.getUsername(),
                    address,
                    orderItems,
                    finalVoucherCode,
                    subtotal,
                    discountAmount,
                    shippingFee,
                    totalAmount,
                    "COD",
                    "PENDING",
                    "CHO_XAC_NHAN",
                    note,
                    null
            );

            // 3. Xóa giỏ hàng trên DB & Client nếu không phải Mua ngay
            if (!isBuyNow) {
                DataStore.syncCartToDb(user.getUsername(), Collections.emptyList());
            }

            String json = String.format("{\"success\":true,\"message\":\"Đặt hàng thành công!\",\"orderCode\":%s,\"totalAmount\":%.0f,\"paymentMethod\":\"COD\",\"redirectUrl\":%s}",
                    escapeJson(order.getOrderCode()),
                    totalAmount,
                    escapeJson("/order-success?code=" + order.getOrderCode())
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API xác nhận thanh toán trực tuyến mô phỏng (ONLINE)
     * - Nếu action = "SUCCESS": Trừ kho, tạo DON_HANG, CT_DON_HANG, cập nhật trạng thái PAID, xóa giỏ hàng
     * - Nếu action = "FAILED": KHÔNG TRỪ KHO, thông báo "Thanh toán thất bại", cho phép thanh toán lại hoặc chọn COD
     */
    static class ApiConfirmOnlinePaymentHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"needLogin\":true,\"message\":\"Vui lòng đăng nhập!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String action = extractJsonString(body, "action"); // "SUCCESS" hoặc "FAILED"
            int addressId = extractJsonInt(body, "addressId", 0);
            String voucherCode = extractJsonString(body, "voucherCode");
            String note = extractJsonString(body, "note");
            if (note == null) note = "";
            boolean isBuyNow = extractJsonBoolean(body, "isBuyNow", false);

            List<OrderItemReq> reqItems = extractOrderItems(body);

            // TRƯỜNG HỢP: THANH TOÁN THẤT BẠI (Bắt buộc theo Nghiệp vụ mục 3 & 4)
            if ("FAILED".equalsIgnoreCase(action)) {
                // Tuyệt đối KHÔNG trừ kho, giữ nguyên giỏ hàng, cho phép thử lại hoặc đổi COD
                sendResponse(exchange, 200, "application/json; charset=UTF-8",
                        "{\"success\":false,\"paymentFailed\":true,\"message\":\"Thanh toán thất bại! Giao dịch trực tuyến đã bị từ chối hoặc do quý khách hủy bỏ. Kho hàng không bị trừ. Bạn có thể thử thanh toán lại hoặc chọn phương thức Thanh toán khi nhận hàng (COD).\",\"canRetry\":true,\"allowCodSwitch\":true}");
                return;
            }

            // TRƯỜNG HỢP: THANH TOÁN THÀNH CÔNG
            Address address = DataStore.getAddressById(addressId, user.getUsername());
            if (address == null) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Địa chỉ nhận hàng không hợp lệ!\"}");
                return;
            }

            List<OrderItem> orderItems = new ArrayList<>();
            double subtotal = 0;
            for (OrderItemReq req : reqItems) {
                Book b = DataStore.getBookById(req.bookId);
                if (b == null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Sách không tồn tại!\"}");
                    return;
                }
                OrderItem oi = new OrderItem(b.getId(), b.getCode(), b.getTitle(), b.getImage(), b.getPrice(), req.quantity);
                orderItems.add(oi);
                subtotal += b.getPrice() * req.quantity;
            }

            // Kiểm tra tồn kho
            StringBuilder stockErr = new StringBuilder();
            if (!DataStore.checkStockAvailable(orderItems, stockErr)) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"stockError\":true,\"message\":" + escapeJson(stockErr.toString()) + "}");
                return;
            }

            // Trừ tồn kho
            boolean deducted = DataStore.deductStock(orderItems);
            if (!deducted) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tồn kho không đủ để hoàn tất thanh toán!\"}");
                return;
            }

            String productVoucherCode = extractJsonString(body, "productVoucherCode");
            String shippingVoucherCode = extractJsonString(body, "shippingVoucherCode");
            CalculatedDiscounts cd = calculateDiscounts(productVoucherCode, shippingVoucherCode, voucherCode, subtotal);
            double discountAmount = cd.totalDiscount;
            double shippingFee = cd.effectiveShippingFee;
            double totalAmount = cd.finalTotal;
            String finalVoucherCode = cd.combinedVoucherCode;

            String transactionId = "VNQR" + System.currentTimeMillis();
            Order order = DataStore.createOrder(
                    user.getUsername(),
                    address,
                    orderItems,
                    finalVoucherCode,
                    subtotal,
                    discountAmount,
                    shippingFee,
                    totalAmount,
                    "ONLINE",
                    "PAID",
                    "DANG_XU_LY",
                    note,
                    transactionId
            );

            // Xóa giỏ hàng nếu không phải Mua ngay
            if (!isBuyNow) {
                DataStore.syncCartToDb(user.getUsername(), Collections.emptyList());
            }

            String json = String.format("{\"success\":true,\"message\":\"Thanh toán trực tuyến thành công!\",\"orderCode\":%s,\"totalAmount\":%.0f,\"paymentMethod\":\"ONLINE\",\"transactionId\":%s,\"redirectUrl\":%s}",
                    escapeJson(order.getOrderCode()),
                    totalAmount,
                    escapeJson(transactionId),
                    escapeJson("/order-success?code=" + order.getOrderCode())
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API tra cứu chi tiết đơn hàng (Dành cho trang /order-success và tra cứu)
     */
    private static String buildOrderCancelMetaJson(Order o) {
        DataStore.CancelEligibility elig = DataStore.evaluateCustomerCancelEligibility(o);
        DataStore.CancelEligibility retElig = DataStore.evaluateCustomerReturnEligibility(o);
        return String.format(
                ",\"handedOverCarrier\":%b,\"cancelRequestStatus\":%s,\"cancelAdminNote\":%s," +
                "\"refundStatus\":%s,\"refundAmount\":%.0f,\"formattedRefundAmount\":%s,\"refundAt\":%s," +
                "\"canRequestCancel\":%b,\"cancelEligibilityCode\":%s,\"cancelEligibilityMessage\":%s," +
                "\"returnRequestStatus\":%s,\"returnType\":%s,\"returnReason\":%s," +
                "\"returnRefundInfo\":%s,\"returnImages\":%s,\"returnAdminNote\":%s," +
                "\"deliveredAt\":%s,\"canRequestReturn\":%b,\"returnEligibilityCode\":%s,\"returnEligibilityMessage\":%s",
                o.isHandedOverCarrier(),
                escapeJson(o.getCancelRequestStatus()),
                escapeJson(o.getCancelAdminNote()),
                escapeJson(o.getRefundStatus()),
                o.getRefundAmount(),
                escapeJson(o.getFormattedRefundAmount()),
                escapeJson(o.getRefundAt()),
                elig.isAllowed(),
                escapeJson(elig.getCode()),
                escapeJson(elig.getMessage()),
                escapeJson(o.getReturnRequestStatus()),
                escapeJson(o.getReturnType()),
                escapeJson(o.getReturnReason()),
                escapeJson(o.getReturnRefundInfo()),
                escapeJson(o.getReturnImages()),
                escapeJson(o.getReturnAdminNote()),
                escapeJson(o.getDeliveredAt()),
                retElig.isAllowed(),
                escapeJson(retElig.getCode()),
                escapeJson(retElig.getMessage())
        );
    }

    static class ApiGetOrderDetailHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            String query = exchange.getRequestURI().getQuery();
            String code = "";
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                if (qp.containsKey("code")) code = qp.get("code");
            }

            if (code.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã đơn hàng!\"}");
                return;
            }

            Order order = DataStore.getOrderByCode(code, user != null ? user.getUsername() : null);
            if (order == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không tìm thấy đơn hàng hoặc đơn hàng không thuộc quyền xem của bạn!\"}");
                return;
            }

            StringBuilder itemsJson = new StringBuilder("[");
            for (int i = 0; i < order.getItems().size(); i++) {
                OrderItem it = order.getItems().get(i);
                if (i > 0) itemsJson.append(",");
                itemsJson.append(String.format("{\"bookId\":%d,\"bookCode\":%s,\"bookTitle\":%s,\"bookImage\":%s,\"price\":%.0f,\"quantity\":%d,\"subtotal\":%.0f,\"formattedPrice\":%s,\"formattedSubtotal\":%s}",
                        it.getBookId(),
                        escapeJson(it.getBookCode()),
                        escapeJson(it.getBookTitle()),
                        escapeJson(it.getBookImage()),
                        it.getPrice(),
                        it.getQuantity(),
                        it.getSubtotal(),
                        escapeJson(it.getFormattedPrice()),
                        escapeJson(it.getFormattedSubtotal())
                ));
            }
            itemsJson.append("]");

            String json = String.format("{\"success\":true,\"order\":{\"id\":%d,\"orderCode\":%s,\"username\":%s,\"recipientName\":%s,\"recipientPhone\":%s,\"deliveryAddress\":%s,\"voucherCode\":%s,\"subtotal\":%.0f,\"discountAmount\":%.0f,\"shippingFee\":%.0f,\"totalAmount\":%.0f,\"formattedSubtotal\":%s,\"formattedDiscount\":%s,\"formattedShipping\":%s,\"formattedTotal\":%s,\"paymentMethodCode\":%s,\"paymentMethodName\":%s,\"paymentStatus\":%s,\"orderStatus\":%s,\"orderStatusText\":%s,\"note\":%s,\"cancelReason\":%s,\"transactionId\":%s,\"createdAt\":%s%s,\"items\":%s}}",
                    order.getId(),
                    escapeJson(order.getOrderCode()),
                    escapeJson(order.getUsername()),
                    escapeJson(order.getRecipientName()),
                    escapeJson(order.getRecipientPhone()),
                    escapeJson(order.getDeliveryAddress()),
                    escapeJson(order.getVoucherCode() != null ? order.getVoucherCode() : ""),
                    order.getSubtotal(),
                    order.getDiscountAmount(),
                    order.getShippingFee(),
                    order.getTotalAmount(),
                    escapeJson(order.getFormattedSubtotal()),
                    escapeJson(order.getFormattedDiscount()),
                    escapeJson(order.getFormattedShipping()),
                    escapeJson(order.getFormattedTotal()),
                    escapeJson(order.getPaymentMethodCode()),
                    escapeJson(order.getPaymentMethodName()),
                    escapeJson(order.getPaymentStatus()),
                    escapeJson(order.getOrderStatus()),
                    escapeJson(order.getOrderStatusText()),
                    escapeJson(order.getNote() != null ? order.getNote() : ""),
                    escapeJson(order.getCancelReason()),
                    escapeJson(order.getTransactionId() != null ? order.getTransactionId() : ""),
                    escapeJson(order.getCreatedAt()),
                    buildOrderCancelMetaJson(order),
                    itemsJson.toString()
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API: GET /api/orders/my-orders
     * Trả về danh sách đơn hàng của người dùng đang đăng nhập (DON_HANG)
     */
    static class ApiMyOrdersHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8",
                        "{\"success\":false,\"message\":\"Vui lòng đăng nhập!\",\"needLogin\":true}");
                return;
            }

            List<Order> orders = DataStore.getOrdersByUsername(user.getUsername());
            Set<Integer> reviewedBookIds = DataStore.getReviewedBookIdsByUser(user.getUsername());

            StringBuilder sb = new StringBuilder("{\"success\":true,\"orders\":[");
            for (int i = 0; i < orders.size(); i++) {
                Order o = orders.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format(
                    "{\"id\":%d,\"orderCode\":%s,\"recipientName\":%s,\"recipientPhone\":%s," +
                    "\"deliveryAddress\":%s,\"subtotal\":%.0f,\"discountAmount\":%.0f,\"shippingFee\":%.0f,\"totalAmount\":%.0f,\"formattedTotal\":%s," +
                    "\"paymentMethodCode\":%s,\"paymentMethodName\":%s,\"paymentStatus\":%s,\"orderStatus\":%s,\"orderStatusText\":%s,\"note\":%s,\"cancelReason\":%s,\"createdAt\":%s%s,\"items\":[",
                    o.getId(),
                    escapeJson(o.getOrderCode()),
                    escapeJson(o.getRecipientName()),
                    escapeJson(o.getRecipientPhone()),
                    escapeJson(o.getDeliveryAddress()),
                    o.getSubtotal(),
                    o.getDiscountAmount(),
                    o.getShippingFee(),
                    o.getTotalAmount(),
                    escapeJson(o.getFormattedTotal()),
                    escapeJson(o.getPaymentMethodCode()),
                    escapeJson(o.getPaymentMethodName()),
                    escapeJson(o.getPaymentStatus()),
                    escapeJson(o.getOrderStatus()),
                    escapeJson(o.getOrderStatusText()),
                    escapeJson(o.getNote() != null ? o.getNote() : ""),
                    escapeJson(o.getCancelReason()),
                    escapeJson(o.getCreatedAt()),
                    buildOrderCancelMetaJson(o)
                ));
                List<OrderItem> items = o.getItems();
                if (items != null) {
                    for (int j = 0; j < items.size(); j++) {
                        OrderItem item = items.get(j);
                        if (j > 0) sb.append(",");
                        sb.append(String.format(
                            "{\"id\":%d,\"bookId\":%d,\"bookCode\":%s,\"bookTitle\":%s,\"bookImage\":%s,\"price\":%.0f,\"quantity\":%d,\"subtotal\":%.0f,\"hasReviewed\":%b}",
                            item.getId(),
                            item.getBookId(),
                            escapeJson(item.getBookCode()),
                            escapeJson(item.getBookTitle()),
                            escapeJson(item.getBookImage()),
                            item.getPrice(),
                            item.getQuantity(),
                            item.getSubtotal(),
                            reviewedBookIds.contains(item.getBookId())
                        ));
                    }
                }
                sb.append("]}");
            }
            sb.append("]}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }
    }

    /**
     * API Khách hàng yêu cầu hủy đơn hàng (/api/orders/cancel)
     * - Chỉ hủy được đơn hàng của chính tài khoản đang đăng nhập
     * - Chỉ hủy được khi đơn ở trạng thái CHO_XAC_NHAN
     * - Thông báo thành công: "Đơn hàng đã được hủy thành công."
     * - Thông báo lỗi: "Không thể hủy đơn hàng ở trạng thái hiện tại."
     */
    static class ApiCustomerOrderCancelHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"needLogin\":true,\"message\":\"Vui lòng đăng nhập!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String orderCode = extractJsonString(body, "orderCode");
            String reason = extractJsonString(body, "reason");
            if (orderCode == null || orderCode.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã đơn hàng!\"}");
                return;
            }

            DataStore.OrderResult result = DataStore.submitCustomerCancelRequest(orderCode, user.getUsername(), reason);
            int statusCode = result.isSuccess() ? 200 : 400;
            Order ord = result.getOrder();
            String json = String.format(
                    "{\"success\":%b,\"code\":%s,\"message\":%s,\"orderStatus\":%s,\"cancelRequestStatus\":%s,\"handedOverCarrier\":%b}",
                    result.isSuccess(),
                    escapeJson(result.getCode()),
                    escapeJson(result.getMessage()),
                    escapeJson(ord != null ? ord.getOrderStatus() : ""),
                    escapeJson(ord != null ? ord.getCancelRequestStatus() : "NONE"),
                    ord != null && ord.isHandedOverCarrier()
            );
            sendResponse(exchange, statusCode, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API Admin: Lấy danh sách đơn hàng phân trang, tìm kiếm & bộ lọc (/api/admin/orders)
     */
    static class ApiAdminOrdersHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String search = "";
            String status = "ALL";
            String fromDate = "";
            String toDate = "";
            int page = 1;
            int limit = 10;

            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                search = qp.getOrDefault("search", "").trim();
                status = qp.getOrDefault("status", "ALL").trim();
                fromDate = qp.getOrDefault("fromDate", "").trim();
                toDate = qp.getOrDefault("toDate", "").trim();
                try {
                    if (qp.containsKey("page")) page = Integer.parseInt(qp.get("page").trim());
                    if (qp.containsKey("limit")) limit = Integer.parseInt(qp.get("limit").trim());
                } catch (NumberFormatException ignored) {}
            }

            DataStore.OrderPageResult pageResult = DataStore.getAdminOrders(search, status, fromDate, toDate, page, limit);

            StringBuilder sb = new StringBuilder();
            sb.append(String.format("{\"success\":true,\"total\":%d,\"totalPages\":%d,\"currentPage\":%d,\"pageSize\":%d,\"orders\":[",
                    pageResult.getTotalOrders(), pageResult.getTotalPages(), pageResult.getCurrentPage(), pageResult.getPageSize()));

            List<Order> orders = pageResult.getOrders();
            for (int i = 0; i < orders.size(); i++) {
                Order o = orders.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format(
                    "{\"id\":%d,\"orderCode\":%s,\"username\":%s,\"recipientName\":%s,\"recipientPhone\":%s," +
                    "\"deliveryAddress\":%s,\"subtotal\":%.0f,\"discountAmount\":%.0f,\"shippingFee\":%.0f," +
                    "\"totalAmount\":%.0f,\"formattedTotal\":%s,\"paymentMethodCode\":%s,\"paymentMethodName\":%s," +
                    "\"paymentStatus\":%s,\"orderStatus\":%s,\"orderStatusText\":%s,\"note\":%s,\"cancelReason\":%s," +
                    "\"transactionId\":%s,\"createdAt\":%s,\"itemCount\":%d%s}",
                    o.getId(),
                    escapeJson(o.getOrderCode()),
                    escapeJson(o.getUsername()),
                    escapeJson(o.getRecipientName()),
                    escapeJson(o.getRecipientPhone()),
                    escapeJson(o.getDeliveryAddress()),
                    o.getSubtotal(),
                    o.getDiscountAmount(),
                    o.getShippingFee(),
                    o.getTotalAmount(),
                    escapeJson(o.getFormattedTotal()),
                    escapeJson(o.getPaymentMethodCode()),
                    escapeJson(o.getPaymentMethodName()),
                    escapeJson(o.getPaymentStatus()),
                    escapeJson(o.getOrderStatus()),
                    escapeJson(o.getOrderStatusText()),
                    escapeJson(o.getNote() != null ? o.getNote() : ""),
                    escapeJson(o.getCancelReason()),
                    escapeJson(o.getTransactionId() != null ? o.getTransactionId() : ""),
                    escapeJson(o.getCreatedAt()),
                    o.getItems() != null ? o.getItems().size() : 0,
                    buildOrderCancelMetaJson(o)
                ));
            }
            sb.append("]}");
            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }
    }

    /**
     * API Admin: Lấy chi tiết đơn hàng (/api/admin/orders/detail)
     */
    static class ApiAdminOrderDetailHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String code = "";
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                code = qp.getOrDefault("code", "").trim();
            }

            if (code.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã đơn hàng!\"}");
                return;
            }

            Order order = DataStore.getOrderByCode(code, null);
            if (order == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không tìm thấy đơn hàng!\"}");
                return;
            }

            StringBuilder itemsJson = new StringBuilder("[");
            for (int i = 0; i < order.getItems().size(); i++) {
                OrderItem it = order.getItems().get(i);
                if (i > 0) itemsJson.append(",");
                Book b = DataStore.getBookById(it.getBookId());
                int currentStock = b != null ? b.getStock() : 0;
                itemsJson.append(String.format("{\"bookId\":%d,\"bookCode\":%s,\"bookTitle\":%s,\"bookImage\":%s,\"price\":%.0f,\"quantity\":%d,\"subtotal\":%.0f,\"formattedPrice\":%s,\"formattedSubtotal\":%s,\"currentStock\":%d}",
                        it.getBookId(),
                        escapeJson(it.getBookCode()),
                        escapeJson(it.getBookTitle()),
                        escapeJson(it.getBookImage()),
                        it.getPrice(),
                        it.getQuantity(),
                        it.getSubtotal(),
                        escapeJson(it.getFormattedPrice()),
                        escapeJson(it.getFormattedSubtotal()),
                        currentStock
                ));
            }
            itemsJson.append("]");

            String json = String.format("{\"success\":true,\"order\":{\"id\":%d,\"orderCode\":%s,\"username\":%s,\"recipientName\":%s,\"recipientPhone\":%s,\"deliveryAddress\":%s,\"voucherCode\":%s,\"subtotal\":%.0f,\"discountAmount\":%.0f,\"shippingFee\":%.0f,\"totalAmount\":%.0f,\"formattedSubtotal\":%s,\"formattedDiscount\":%s,\"formattedShipping\":%s,\"formattedTotal\":%s,\"paymentMethodCode\":%s,\"paymentMethodName\":%s,\"paymentStatus\":%s,\"orderStatus\":%s,\"orderStatusText\":%s,\"note\":%s,\"cancelReason\":%s,\"transactionId\":%s,\"createdAt\":%s%s,\"items\":%s}}",
                    order.getId(),
                    escapeJson(order.getOrderCode()),
                    escapeJson(order.getUsername()),
                    escapeJson(order.getRecipientName()),
                    escapeJson(order.getRecipientPhone()),
                    escapeJson(order.getDeliveryAddress()),
                    escapeJson(order.getVoucherCode() != null ? order.getVoucherCode() : ""),
                    order.getSubtotal(),
                    order.getDiscountAmount(),
                    order.getShippingFee(),
                    order.getTotalAmount(),
                    escapeJson(order.getFormattedSubtotal()),
                    escapeJson(order.getFormattedDiscount()),
                    escapeJson(order.getFormattedShipping()),
                    escapeJson(order.getFormattedTotal()),
                    escapeJson(order.getPaymentMethodCode()),
                    escapeJson(order.getPaymentMethodName()),
                    escapeJson(order.getPaymentStatus()),
                    escapeJson(order.getOrderStatus()),
                    escapeJson(order.getOrderStatusText()),
                    escapeJson(order.getNote() != null ? order.getNote() : ""),
                    escapeJson(order.getCancelReason()),
                    escapeJson(order.getTransactionId() != null ? order.getTransactionId() : ""),
                    escapeJson(order.getCreatedAt()),
                    buildOrderCancelMetaJson(order),
                    itemsJson.toString()
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API Admin Xác nhận đơn hàng (/api/admin/orders/confirm)
     * Chuyển trạng thái từ "Chờ xác nhận" (CHO_XAC_NHAN) sang "Đang xử lý" (DANG_XU_LY)
     */
    static class ApiAdminOrderConfirmHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền thực hiện thao tác này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String orderCode = extractJsonString(body, "orderCode");
            if (orderCode == null || orderCode.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã đơn hàng!\"}");
                return;
            }

            DataStore.OrderResult result = DataStore.confirmOrder(orderCode);
            int statusCode = result.isSuccess() ? 200 : 400;
            sendResponse(exchange, statusCode, "application/json; charset=UTF-8",
                    String.format("{\"success\":%b,\"message\":%s}", result.isSuccess(), escapeJson(result.getMessage())));
        }
    }

    /**
     * API Admin Cập nhật trạng thái giao hàng (/api/admin/orders/update-status)
     * Chuyển đổi trạng thái theo luồng: DANG_XU_LY -> DANG_GIAO -> HOAN_THANH
     */
    static class ApiAdminOrderStatusHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền thực hiện thao tác này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String orderCode = extractJsonString(body, "orderCode");
            String status = extractJsonString(body, "status");
            if (orderCode == null || orderCode.trim().isEmpty() || status == null || status.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã đơn hàng hoặc trạng thái cần chuyển!\"}");
                return;
            }

            DataStore.OrderResult result = DataStore.updateDeliveryStatus(orderCode, status);
            int statusCode = result.isSuccess() ? 200 : 400;
            sendResponse(exchange, statusCode, "application/json; charset=UTF-8",
                    String.format("{\"success\":%b,\"message\":%s}", result.isSuccess(), escapeJson(result.getMessage())));
        }
    }

    /**
     * API Admin Hủy đơn hàng (/api/admin/orders/cancel)
     * Ghi nhận lý do hủy và tự động hoàn trả tồn kho nguyên tử
     */
    static class ApiAdminOrderCancelHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền thực hiện thao tác này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String orderCode = extractJsonString(body, "orderCode");
            String reason = extractJsonString(body, "reason");
            if (orderCode == null || orderCode.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã đơn hàng!\"}");
                return;
            }

            DataStore.OrderResult result = DataStore.cancelOrder(orderCode, user.getUsername(), true, reason);
            int statusCode = result.isSuccess() ? 200 : 400;
            Order ord = result.getOrder();
            sendResponse(exchange, statusCode, "application/json; charset=UTF-8",
                    String.format("{\"success\":%b,\"message\":%s,\"refundStatus\":%s,\"refundAmount\":%.0f}",
                            result.isSuccess(),
                            escapeJson(result.getMessage()),
                            escapeJson(ord != null ? ord.getRefundStatus() : "NONE"),
                            ord != null ? ord.getRefundAmount() : 0));
        }
    }

    /**
     * API Admin Chấp nhận / Từ chối yêu cầu hủy đơn hàng của khách (/api/admin/orders/cancel-decision)
     */
    static class ApiAdminOrderCancelDecisionHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền thực hiện thao tác này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String orderCode = extractJsonString(body, "orderCode");
            String decision = extractJsonString(body, "decision");
            String adminNote = extractJsonString(body, "adminNote");
            if (orderCode == null || orderCode.trim().isEmpty() || decision == null || decision.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã đơn hàng hoặc quyết định xử lý!\"}");
                return;
            }

            DataStore.OrderResult result = DataStore.processCustomerCancelDecision(orderCode, user.getUsername(), decision, adminNote);
            int statusCode = result.isSuccess() ? 200 : 400;
            Order ord = result.getOrder();
            String json = String.format(
                    "{\"success\":%b,\"message\":%s,\"orderStatus\":%s,\"cancelRequestStatus\":%s,\"refundStatus\":%s,\"refundAmount\":%.0f,\"formattedRefundAmount\":%s}",
                    result.isSuccess(),
                    escapeJson(result.getMessage()),
                    escapeJson(ord != null ? ord.getOrderStatus() : ""),
                    escapeJson(ord != null ? ord.getCancelRequestStatus() : "NONE"),
                    escapeJson(ord != null ? ord.getRefundStatus() : "NONE"),
                    ord != null ? ord.getRefundAmount() : 0,
                    escapeJson(ord != null ? ord.getFormattedRefundAmount() : "0 đ")
            );
            sendResponse(exchange, statusCode, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API Khách hàng gửi yêu cầu hoàn hàng / hoàn tiền sau khi đã nhận đơn hàng (/api/orders/return)
     */
    static class ApiCustomerOrderReturnHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"needLogin\":true,\"message\":\"Vui lòng đăng nhập!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String orderCode = extractJsonString(body, "orderCode");
            String returnType = extractJsonString(body, "returnType");
            String reason = extractJsonString(body, "reason");
            String refundInfo = extractJsonString(body, "refundInfo");
            String evidenceImages = extractJsonString(body, "evidenceImages");

            if (orderCode == null || orderCode.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã đơn hàng!\"}");
                return;
            }

            DataStore.OrderResult result = DataStore.submitCustomerReturnRequest(
                    orderCode, user.getUsername(), returnType, reason, refundInfo, evidenceImages);
            int statusCode = result.isSuccess() ? 200 : 400;
            Order ord = result.getOrder();
            String json = String.format(
                    "{\"success\":%b,\"code\":%s,\"message\":%s,\"orderStatus\":%s,\"returnRequestStatus\":%s}",
                    result.isSuccess(),
                    escapeJson(result.getCode()),
                    escapeJson(result.getMessage()),
                    escapeJson(ord != null ? ord.getOrderStatus() : ""),
                    escapeJson(ord != null ? ord.getReturnRequestStatus() : "NONE")
            );
            sendResponse(exchange, statusCode, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API Admin Chấp nhận / Từ chối yêu cầu hoàn hàng của khách (/api/admin/orders/return-decision)
     */
    static class ApiAdminOrderReturnDecisionHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền thực hiện thao tác này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String orderCode = extractJsonString(body, "orderCode");
            String decision = extractJsonString(body, "decision");
            String adminNote = extractJsonString(body, "adminNote");
            boolean restoreStock = extractJsonBoolean(body, "restoreStock", true);

            if (orderCode == null || orderCode.trim().isEmpty() || decision == null || decision.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã đơn hàng hoặc quyết định xử lý!\"}");
                return;
            }

            DataStore.OrderResult result = DataStore.processCustomerReturnDecision(
                    orderCode, user.getUsername(), decision, adminNote, restoreStock);
            int statusCode = result.isSuccess() ? 200 : 400;
            Order ord = result.getOrder();
            String json = String.format(
                    "{\"success\":%b,\"message\":%s,\"orderStatus\":%s,\"returnRequestStatus\":%s,\"refundStatus\":%s,\"refundAmount\":%.0f,\"formattedRefundAmount\":%s}",
                    result.isSuccess(),
                    escapeJson(result.getMessage()),
                    escapeJson(ord != null ? ord.getOrderStatus() : ""),
                    escapeJson(ord != null ? ord.getReturnRequestStatus() : "NONE"),
                    escapeJson(ord != null ? ord.getRefundStatus() : "NONE"),
                    ord != null ? ord.getRefundAmount() : 0,
                    escapeJson(ord != null ? ord.getFormattedRefundAmount() : "0 đ")
            );
            sendResponse(exchange, statusCode, "application/json; charset=UTF-8", json);
        }
    }

    // =========================================================================
    // API CHỨC NĂNG ĐÁNH GIÁ SÁCH (BOOK REVIEWS & RATINGS)
    // =========================================================================

    /**
     * API Đánh giá Sách (/api/reviews)
     * GET: Lấy danh sách đánh giá hợp lệ (HIEN_THI) cho sách theo bookId
     * POST: Gửi đánh giá mới hoặc cập nhật đánh giá cũ
     */
    static class ApiReviewsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String method = exchange.getRequestMethod();

            if ("GET".equalsIgnoreCase(method)) {
                String query = exchange.getRequestURI().getQuery();
                Map<String, String> qp = parseQueryString(query);
                int bookId = 0;
                try {
                    bookId = Integer.parseInt(qp.getOrDefault("bookId", "0"));
                } catch (NumberFormatException ignored) {}

                if (bookId <= 0) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu bookId hợp lệ!\"}");
                    return;
                }

                Book book = DataStore.getBookById(bookId);
                List<Review> reviews = DataStore.getReviewsForBook(bookId);

                int count5 = 0, count4 = 0, count3 = 0, count2 = 0, count1 = 0;
                for (Review r : reviews) {
                    int star = r.getRating();
                    if (star == 5) count5++;
                    else if (star == 4) count4++;
                    else if (star == 3) count3++;
                    else if (star == 2) count2++;
                    else if (star == 1) count1++;
                }

                double avgRating = (book != null) ? book.getRating() : 5.0;
                int totalCount = (book != null) ? book.getReviewCount() : reviews.size();

                StringBuilder json = new StringBuilder();
                json.append("{");
                json.append("\"success\":true,");
                json.append("\"bookId\":").append(bookId).append(",");
                json.append("\"averageRating\":").append(String.format(Locale.US, "%.1f", avgRating)).append(",");
                json.append("\"reviewCount\":").append(totalCount).append(",");
                json.append("\"ratingCounts\":{");
                json.append("\"5\":").append(count5).append(",");
                json.append("\"4\":").append(count4).append(",");
                json.append("\"3\":").append(count3).append(",");
                json.append("\"2\":").append(count2).append(",");
                json.append("\"1\":").append(count1);
                json.append("},");
                json.append("\"reviews\":[");

                for (int i = 0; i < reviews.size(); i++) {
                    Review r = reviews.get(i);
                    if (i > 0) json.append(",");
                    json.append("{");
                    json.append("\"id\":").append(r.getId()).append(",");
                    json.append("\"username\":").append(escapeJson(r.getUsername())).append(",");
                    json.append("\"fullName\":").append(escapeJson(r.getFullName())).append(",");
                    json.append("\"avatar\":").append(escapeJson(r.getAvatar())).append(",");
                    json.append("\"rating\":").append(r.getRating()).append(",");
                    json.append("\"content\":").append(escapeJson(r.getContent())).append(",");
                    json.append("\"images\":[");
                    List<String> imgs = r.getImages();
                    for (int k = 0; k < imgs.size(); k++) {
                        if (k > 0) json.append(",");
                        json.append(escapeJson(imgs.get(k)));
                    }
                    json.append("],");
                    json.append("\"createdAt\":").append(escapeJson(r.getCreatedAt() != null ? r.getCreatedAt().toString() : "Vừa xong"));
                    json.append("}");
                }
                json.append("]");
                json.append("}");

                sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());

            } else if ("POST".equalsIgnoreCase(method)) {
                // 1. Authenticate user
                User user = getAuthenticatedUser(exchange);
                if (user == null) {
                    sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng đăng nhập để gửi đánh giá sản phẩm!\"}");
                    return;
                }

                String reqBody = readRequestBody(exchange);
                String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
                int bookId = 0;
                int rating = 0;
                Integer orderId = null;
                String content = "";
                String imagesRaw = "";

                if (contentType != null && contentType.toLowerCase().contains("application/json")) {
                    bookId = extractJsonInt(reqBody, "bookId", 0);
                    rating = extractJsonInt(reqBody, "rating", 0);
                    int oid = extractJsonInt(reqBody, "orderId", 0);
                    if (oid > 0) orderId = oid;
                    content = extractJsonString(reqBody, "content");
                    if (content == null) content = "";
                    content = content.trim();
                    imagesRaw = extractJsonString(reqBody, "images");
                    if (imagesRaw == null) imagesRaw = "";
                } else {
                    Map<String, String> params = parseQueryString(reqBody);
                    try {
                        bookId = Integer.parseInt(params.getOrDefault("bookId", "0"));
                    } catch (NumberFormatException ignored) {}
                    try {
                        rating = Integer.parseInt(params.getOrDefault("rating", "0"));
                    } catch (NumberFormatException ignored) {}
                    try {
                        if (params.containsKey("orderId") && !params.get("orderId").isEmpty()) {
                            orderId = Integer.parseInt(params.get("orderId"));
                        }
                    } catch (NumberFormatException ignored) {}
                    content = params.getOrDefault("content", "").trim();
                    imagesRaw = params.getOrDefault("images", "").trim();
                }

                // 2. Kiểm tra sách tồn tại
                Book book = DataStore.getBookById(bookId);
                if (book == null) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Sách không tồn tại trong hệ thống!\"}");
                    return;
                }

                // 3. Backend Kiểm tra điều kiện mua hàng & đơn hàng đã giao
                DataStore.ReviewEligibilityResult eligibility = DataStore.checkReviewEligibility(user.getUsername(), bookId);
                if (eligibility == DataStore.ReviewEligibilityResult.NOT_PURCHASED) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn chỉ có thể đánh giá sách đã mua.\"}");
                    return;
                } else if (eligibility == DataStore.ReviewEligibilityResult.ORDER_NOT_DELIVERED) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn chưa thể đánh giá vì đơn hàng chưa được giao.\"}");
                    return;
                }

                // 3b. Kiểm tra đã đánh giá sản phẩm này chưa (mỗi khách hàng chỉ đánh giá 1 lần cho mỗi sách)
                Review existingReview = DataStore.getExistingUserReview(user.getUsername(), bookId);
                if (existingReview != null && !"DA_CHAN".equalsIgnoreCase(existingReview.getStatus())) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8",
                        "{\"success\":false,\"alreadyReviewed\":true,\"message\":\"Bạn đã đánh giá sản phẩm này rồi! Mỗi khách hàng chỉ được đánh giá 1 lần.\"}");
                    return;
                }

                // 4. Validate dữ liệu nhập
                if (rating < 1 || rating > 5) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Số sao bắt buộc và chỉ nhận từ 1 đến 5 sao.\"}");
                    return;
                }

                if (content.isEmpty()) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Nội dung đánh giá không được để trống!\"}");
                    return;
                }

                // Xử lý danh sách ảnh đính kèm (tối đa 4 ảnh hợp lệ trong /uploads/reviews/)
                List<String> validImages = new ArrayList<>();
                if (imagesRaw != null && !imagesRaw.isEmpty()) {
                    String delimiter = imagesRaw.contains("|") ? "\\|" : ",";
                    for (String part : imagesRaw.split(delimiter)) {
                        String p = part.trim();
                        if (p.startsWith("/uploads/reviews/") && !p.contains("..") && validImages.size() < 4) {
                            validImages.add(p);
                        }
                    }
                }

                // 5. TỰ ĐỘNG KIỂM TRA NỘI DUNG ĐÁNH GIÁ (PROFANITY / ABUSE FILTER)
                ContentFilterService.FilterResult filterRes = ContentFilterService.checkContent(content);

                Review review = new Review();
                review.setUsername(user.getUsername());
                review.setFullName(user.getFullName());
                review.setAvatar(user.getAvatar());
                review.setBookId(bookId);
                review.setBookTitle(book.getTitle());
                review.setOrderId(orderId);
                review.setRating(rating);
                review.setContent(content);
                review.setImages(validImages);

                if (filterRes.isBlocked()) {
                    // Chặn / Ẩn ngay lập tức nếu chứa từ ngữ không phù hợp
                    review.setStatus("DA_CHAN");
                    review.setBlockReason(filterRes.getReason());
                    DataStore.saveReview(review); // Đánh giá DA_CHAN không được hiển thị & không tính điểm trung bình

                    sendResponse(exchange, 200, "application/json; charset=UTF-8", 
                        "{\"success\":false,\"blocked\":true,\"message\":\"Nội dung đánh giá chứa từ ngữ không phù hợp. Vui lòng chỉnh sửa và gửi lại.\"}");
                } else {
                    // Nội dung hợp lệ -> Lưu và HIỂN THỊ NGAY, tính vào điểm trung bình
                    review.setStatus("HIEN_THI");
                    review.setBlockReason(null);
                    boolean saved = DataStore.saveReview(review);
                    if (!saved) {
                        sendResponse(exchange, 400, "application/json; charset=UTF-8",
                            "{\"success\":false,\"alreadyReviewed\":true,\"message\":\"Bạn đã đánh giá sản phẩm này rồi! Mỗi khách hàng chỉ được đánh giá 1 lần.\"}");
                        return;
                    }

                    sendResponse(exchange, 200, "application/json; charset=UTF-8", 
                        "{\"success\":true,\"message\":\"Đánh giá của bạn đã được gửi thành công.\"}");
                }

            } else {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
            }
        }
    }

    private static void handleCustomerImageUpload(HttpExchange exchange, User user, String subFolder, String prefix, String successMsg) throws IOException {
        String body = readRequestBody(exchange);
        String imageData = extractJsonString(body, "imageData");
        if (imageData == null || imageData.trim().isEmpty()) {
            Map<String, String> formData = parseQueryString(body);
            imageData = formData.getOrDefault("imageData", "");
        }
        if (imageData == null || imageData.trim().isEmpty()) {
            sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng chọn tệp hình ảnh từ máy tính!\"}");
            return;
        }
        try {
            String base64Content = imageData.trim();
            String ext = ".jpg";
            if (base64Content.contains("data:image/png;base64,")) {
                ext = ".png";
                base64Content = base64Content.replace("data:image/png;base64,", "");
            } else if (base64Content.contains("data:image/jpeg;base64,") || base64Content.contains("data:image/jpg;base64,")) {
                ext = ".jpg";
                base64Content = base64Content.replace("data:image/jpeg;base64,", "").replace("data:image/jpg;base64,", "");
            } else if (base64Content.contains("data:image/webp;base64,")) {
                ext = ".webp";
                base64Content = base64Content.replace("data:image/webp;base64,", "");
            } else if (base64Content.contains("data:image/gif;base64,")) {
                ext = ".gif";
                base64Content = base64Content.replace("data:image/gif;base64,", "");
            } else if (base64Content.contains(";base64,")) {
                base64Content = base64Content.substring(base64Content.indexOf(";base64,") + 8);
            }

            byte[] imageBytes = Base64.getDecoder().decode(base64Content.replaceAll("\\s+", ""));
            if (imageBytes.length > 5 * 1024 * 1024) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Kích thước mỗi hình ảnh tối đa 5MB!\"}");
                return;
            }

            String safeUser = user.getUsername().replaceAll("[^a-zA-Z0-9_-]", "").toLowerCase();
            String filename = prefix + "_" + safeUser + "_" + System.currentTimeMillis() + "_" + (int)(Math.random() * 1000) + ext;
            Path uploadDir = WEBAPP_DIR.resolve("uploads").resolve(subFolder);
            if (!Files.exists(uploadDir)) {
                Files.createDirectories(uploadDir);
            }

            Path filePath = uploadDir.resolve(filename);
            Files.write(filePath, imageBytes);

            String imageUrl = "/uploads/" + subFolder + "/" + filename;
            sendResponse(exchange, 200, "application/json; charset=UTF-8",
                    String.format("{\"success\":true,\"message\":%s,\"imageUrl\":%s}", escapeJson(successMsg), escapeJson(imageUrl)));
        } catch (Exception e) {
            System.err.println("⚠️ Lỗi xử lý tải ảnh (" + subFolder + "): " + e.getMessage());
            sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Định dạng hình ảnh không hợp lệ!\"}");
        }
    }

    /**
     * API Tải ảnh minh chứng hoàn hàng (POST /api/orders/return-upload-image)
     */
    static class ApiUploadReturnImageHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }
            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng đăng nhập để tải ảnh minh chứng!\"}");
                return;
            }
            handleCustomerImageUpload(exchange, user, "returns", "return", "Tải ảnh minh chứng thành công!");
        }
    }

    /**
     * API Tải ảnh đính kèm đánh giá sản phẩm (POST /api/reviews/upload-image)
     */
    static class ApiUploadReviewImageHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng đăng nhập để tải ảnh đánh giá!\"}");
                return;
            }

            handleCustomerImageUpload(exchange, user, "reviews", "review", "Tải ảnh đánh giá thành công!");
        }
    }

    /**
     * API Kiểm tra điều kiện đánh giá sách (/api/reviews/eligible?bookId=...)
     */
    static class ApiReviewEligibilityHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String query = exchange.getRequestURI().getQuery();
            Map<String, String> qp = parseQueryString(query);
            int bookId = 0;
            try {
                bookId = Integer.parseInt(qp.getOrDefault("bookId", "0"));
            } catch (NumberFormatException ignored) {}

            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", 
                    "{\"loggedIn\":false,\"eligible\":false,\"hasReviewed\":false,\"message\":\"Vui lòng đăng nhập để đánh giá sản phẩm.\"}");
                return;
            }

            DataStore.ReviewEligibilityResult eligibility = DataStore.checkReviewEligibility(user.getUsername(), bookId);
            Review existingReview = DataStore.getExistingUserReview(user.getUsername(), bookId);
            boolean hasReviewed = (existingReview != null && !"DA_CHAN".equalsIgnoreCase(existingReview.getStatus()));

            boolean eligible = (eligibility == DataStore.ReviewEligibilityResult.ELIGIBLE) && !hasReviewed;
            String message = "";
            if (hasReviewed) {
                message = "Bạn đã đánh giá sản phẩm này rồi (mỗi khách hàng chỉ được đánh giá 1 lần).";
            } else if (eligibility == DataStore.ReviewEligibilityResult.NOT_PURCHASED) {
                message = "Bạn chỉ có thể đánh giá sách đã mua.";
            } else if (eligibility == DataStore.ReviewEligibilityResult.ORDER_NOT_DELIVERED) {
                message = "Bạn chưa thể đánh giá vì đơn hàng chưa được giao.";
            } else {
                message = "Bạn đủ điều kiện đánh giá sản phẩm này.";
            }

            StringBuilder json = new StringBuilder();
            json.append("{");
            json.append("\"loggedIn\":true,");
            json.append("\"eligible\":").append(eligible).append(",");
            json.append("\"status\":\"").append(hasReviewed ? "ALREADY_REVIEWED" : eligibility.name()).append("\",");
            json.append("\"message\":").append(escapeJson(message)).append(",");
            json.append("\"hasReviewed\":").append(hasReviewed).append(",");
            if (existingReview != null) {
                json.append("\"existingReview\":{");
                json.append("\"rating\":").append(existingReview.getRating()).append(",");
                json.append("\"content\":").append(escapeJson(existingReview.getContent())).append(",");
                json.append("\"images\":[");
                List<String> imgs = existingReview.getImages();
                for (int k = 0; k < imgs.size(); k++) {
                    if (k > 0) json.append(",");
                    json.append(escapeJson(imgs.get(k)));
                }
                json.append("],");
                json.append("\"status\":").append(escapeJson(existingReview.getStatus()));
                json.append("}");
            } else {
                json.append("\"existingReview\":null");
            }
            json.append("}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    /**
     * API Admin Xem danh sách đánh giá (/api/admin/reviews)
     */
    static class ApiAdminReviewsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Access Denied\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            Map<String, String> qp = parseQueryString(query);
            String statusFilter = qp.getOrDefault("status", "ALL");

            List<Review> reviews = DataStore.getAllReviewsForAdmin(statusFilter);

            StringBuilder json = new StringBuilder();
            json.append("{\"success\":true,\"reviews\":[");
            for (int i = 0; i < reviews.size(); i++) {
                Review r = reviews.get(i);
                if (i > 0) json.append(",");
                json.append("{");
                json.append("\"id\":").append(r.getId()).append(",");
                json.append("\"username\":").append(escapeJson(r.getUsername())).append(",");
                json.append("\"fullName\":").append(escapeJson(r.getFullName())).append(",");
                json.append("\"bookId\":").append(r.getBookId()).append(",");
                json.append("\"bookTitle\":").append(escapeJson(r.getBookTitle() != null ? r.getBookTitle() : ("Sách #" + r.getBookId()))).append(",");
                json.append("\"rating\":").append(r.getRating()).append(",");
                json.append("\"content\":").append(escapeJson(r.getContent())).append(",");
                json.append("\"images\":[");
                List<String> imgs = r.getImages();
                for (int k = 0; k < imgs.size(); k++) {
                    if (k > 0) json.append(",");
                    json.append(escapeJson(imgs.get(k)));
                }
                json.append("],");
                json.append("\"status\":").append(escapeJson(r.getStatus())).append(",");
                json.append("\"blockReason\":").append(escapeJson(r.getBlockReason() != null ? r.getBlockReason() : "")).append(",");
                json.append("\"createdAt\":").append(escapeJson(r.getCreatedAt() != null ? r.getCreatedAt().toString() : ""));
                json.append("}");
            }
            json.append("]}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    /**
     * API Admin Cập nhật trạng thái đánh giá (/api/admin/reviews/status)
     */
    static class ApiAdminReviewStatusHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Access Denied\"}");
                return;
            }

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            Map<String, String> params = parseFormData(exchange);
            int reviewId = 0;
            try {
                reviewId = Integer.parseInt(params.getOrDefault("reviewId", "0"));
            } catch (NumberFormatException ignored) {}

            String status = params.getOrDefault("status", "HIEN_THI").trim().toUpperCase();

            if (reviewId <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Invalid reviewId\"}");
                return;
            }

            DataStore.updateReviewStatus(reviewId, status);
            sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Cập nhật trạng thái thành công!\"}");
        }
    }

    /**
     * API Admin: GET /api/admin/books
     * Lấy danh sách sách, hỗ trợ tìm kiếm (q) và bộ lọc (category, author, publisher, stockStatus)
     */
    static class ApiAdminBooksHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Từ chối truy cập! Quyền ADMIN là bắt buộc.\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String keyword = "";
            String category = "Tất cả";
            String author = "Tất cả";
            String publisher = "Tất cả";
            String stockStatus = "all";

            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                if (qp.containsKey("q")) keyword = qp.get("q");
                if (qp.containsKey("category")) category = qp.get("category");
                if (qp.containsKey("author")) author = qp.get("author");
                if (qp.containsKey("publisher")) publisher = qp.get("publisher");
                if (qp.containsKey("stockStatus")) stockStatus = qp.get("stockStatus");
            }

            List<Book> books = DataStore.searchBooks(keyword, category, author, publisher, null, null, stockStatus);
            List<String> categories = DataStore.getCategories();
            List<String> authors = DataStore.getAuthors();
            List<String> publishers = DataStore.getPublishers();

            StringBuilder sb = new StringBuilder("{");
            sb.append("\"success\":true,");
            sb.append("\"total\":").append(books.size()).append(",");

            // Books JSON array
            sb.append("\"books\":[");
            for (int i = 0; i < books.size(); i++) {
                Book b = books.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format(
                        "{\"id\":%d,\"code\":%s,\"title\":%s,\"author\":%s,\"publisher\":%s,\"price\":%.0f,\"originalPrice\":%.0f,\"formattedPrice\":%s,\"category\":%s,\"stock\":%d,\"rating\":%.1f,\"reviewCount\":%d,\"image\":%s,\"description\":%s,\"promotion\":%s,\"isBestSeller\":%b,\"stockStatusText\":%s,\"status\":%s}",
                        b.getId(),
                        escapeJson(b.getCode()),
                        escapeJson(b.getTitle()),
                        escapeJson(b.getAuthor()),
                        escapeJson(b.getPublisher()),
                        b.getPrice(),
                        b.getOriginalPrice(),
                        escapeJson(b.getFormattedPrice()),
                        escapeJson(b.getCategory()),
                        b.getStock(),
                        b.getRating(),
                        b.getReviewCount(),
                        escapeJson(b.getImage()),
                        escapeJson(b.getDescription()),
                        escapeJson(b.getPromotion()),
                        b.isBestSeller(),
                        escapeJson(b.getStockStatusText()),
                        escapeJson(b.getStatus())
                ));
            }
            sb.append("],");

            // Categories
            sb.append("\"categories\":[");
            for (int i = 0; i < categories.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(escapeJson(categories.get(i)));
            }
            sb.append("],");

            // Authors
            sb.append("\"authors\":[");
            for (int i = 0; i < authors.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(escapeJson(authors.get(i)));
            }
            sb.append("],");

            // Publishers
            sb.append("\"publishers\":[");
            for (int i = 0; i < publishers.size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(escapeJson(publishers.get(i)));
            }
            sb.append("]}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }
    }

    /**
     * API Admin: GET /api/admin/books/detail?id=...
     */
    static class ApiAdminBookDetailHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Từ chối truy cập! Quyền ADMIN là bắt buộc.\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            int id = 0;
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                if (qp.containsKey("id")) {
                    try { id = Integer.parseInt(qp.get("id")); } catch (Exception ignored) {}
                }
            }

            Book b = DataStore.getBookById(id);
            if (b == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không tìm thấy sách phù hợp!\"}");
                return;
            }

            String json = String.format(
                    "{\"success\":true,\"book\":{\"id\":%d,\"code\":%s,\"title\":%s,\"author\":%s,\"publisher\":%s,\"price\":%.0f,\"originalPrice\":%.0f,\"formattedPrice\":%s,\"category\":%s,\"stock\":%d,\"rating\":%.1f,\"reviewCount\":%d,\"image\":%s,\"description\":%s,\"promotion\":%s,\"isBestSeller\":%b,\"stockStatusText\":%s,\"publishYear\":%d,\"pageCount\":%d,\"weight\":%d,\"dimensions\":%s,\"coverFormat\":%s}}",
                    b.getId(),
                    escapeJson(b.getCode()),
                    escapeJson(b.getTitle()),
                    escapeJson(b.getAuthor()),
                    escapeJson(b.getPublisher()),
                    b.getPrice(),
                    b.getOriginalPrice(),
                    escapeJson(b.getFormattedPrice()),
                    escapeJson(b.getCategory()),
                    b.getStock(),
                    b.getRating(),
                    b.getReviewCount(),
                    escapeJson(b.getImage()),
                    escapeJson(b.getDescription()),
                    escapeJson(b.getPromotion()),
                    b.isBestSeller(),
                    escapeJson(b.getStockStatusText()),
                    b.getPublishYear(),
                    b.getPageCount(),
                    b.getWeight(),
                    escapeJson(b.getDimensions()),
                    escapeJson(b.getCoverFormat())
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API Admin: GET /api/admin/books/check-code?code=...&excludeId=...
     */
    static class ApiAdminBookCheckCodeHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Từ chối truy cập! Quyền ADMIN là bắt buộc.\"}");
                return;
            }

            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            Map<String, String> params = parseQueryString(exchange.getRequestURI().getQuery());
            String code = params.getOrDefault("code", "").trim();
            int excludeId = 0;
            try {
                excludeId = Integer.parseInt(params.getOrDefault("excludeId", "0"));
            } catch (Exception ignored) {}

            boolean exists = DataStore.isBookCodeExists(code, excludeId);
            String msg = exists ? "Mã sách đã tồn tại trên hệ thống. Vui lòng đổi mã sách khác!" : "Mã sách hợp lệ và có thể sử dụng.";
            String json = String.format("{\"success\":true,\"code\":%s,\"exists\":%b,\"message\":%s}",
                    escapeJson(code),
                    exists,
                    escapeJson(msg)
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API Admin: POST /api/admin/books/add
     */
    static class ApiAdminBookAddHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Từ chối truy cập! Quyền ADMIN là bắt buộc.\"}");
                return;
            }

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            String title = extractJsonString(body, "title");
            if (title == null) title = params.getOrDefault("title", "").trim();

            String code = extractJsonString(body, "code");
            if (code == null) code = params.getOrDefault("code", "").trim();

            String author = extractJsonString(body, "author");
            if (author == null) author = params.getOrDefault("author", "").trim();

            String publisher = extractJsonString(body, "publisher");
            if (publisher == null) publisher = params.getOrDefault("publisher", "").trim();

            String category = extractJsonString(body, "category");
            if (category == null) category = params.getOrDefault("category", "").trim();

            String desc = extractJsonString(body, "description");
            if (desc == null) desc = params.getOrDefault("description", "").trim();

            String image = extractJsonString(body, "image");
            if (image == null) image = params.getOrDefault("image", "").trim();

            String promotion = extractJsonString(body, "promotion");
            if (promotion == null) promotion = params.getOrDefault("promotion", "").trim();

            int stock = extractJsonInt(body, "stock", -999);
            if (stock == -999 && params.containsKey("stock")) {
                try { stock = Integer.parseInt(params.get("stock")); } catch (Exception ignored) {}
            }

            double price = -1;
            String priceStr = extractJsonString(body, "price");
            if (priceStr == null) priceStr = params.get("price");
            if (priceStr != null) {
                try { price = Double.parseDouble(priceStr); } catch (Exception ignored) {}
            }

            double origPrice = 0;
            String origPriceStr = extractJsonString(body, "originalPrice");
            if (origPriceStr == null) origPriceStr = params.get("originalPrice");
            if (origPriceStr != null) {
                try { origPrice = Double.parseDouble(origPriceStr); } catch (Exception ignored) {}
            }

            boolean isBestSeller = extractJsonBoolean(body, "isBestSeller", false);

            int publishYear = extractJsonInt(body, "publishYear", 2024);
            if (publishYear <= 0 && params.containsKey("publishYear")) {
                try { publishYear = Integer.parseInt(params.get("publishYear")); } catch (Exception ignored) {}
            }
            int pageCount = extractJsonInt(body, "pageCount", 250);
            if (pageCount <= 0 && params.containsKey("pageCount")) {
                try { pageCount = Integer.parseInt(params.get("pageCount")); } catch (Exception ignored) {}
            }
            int weight = extractJsonInt(body, "weight", 350);
            if (weight <= 0 && params.containsKey("weight")) {
                try { weight = Integer.parseInt(params.get("weight")); } catch (Exception ignored) {}
            }
            String dimensions = extractJsonString(body, "dimensions");
            if (dimensions == null) dimensions = params.getOrDefault("dimensions", "21 x 13.5 x 1.2 cm");

            String coverFormat = extractJsonString(body, "coverFormat");
            if (coverFormat == null) coverFormat = params.getOrDefault("coverFormat", "Bìa Mềm");

            // Validation
            if (title == null || title.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tên sách không được để trống.\"}");
                return;
            }
            if (author == null || author.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tác giả không hợp lệ.\"}");
                return;
            }
            if (publisher == null || publisher.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Nhà xuất bản không hợp lệ.\"}");
                return;
            }
            if (category == null || category.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Danh mục không hợp lệ.\"}");
                return;
            }
            if (price < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Giá sách không hợp lệ.\"}");
                return;
            }
            if (stock < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Số lượng tồn kho không được nhỏ hơn 0.\"}");
                return;
            }

            if (code == null || code.trim().isEmpty()) {
                code = "MS" + (System.currentTimeMillis() % 100000);
                while (DataStore.isBookCodeExists(code, 0)) {
                    code = "MS" + (System.currentTimeMillis() % 100000) + "_" + (int)(Math.random() * 1000);
                }
            } else {
                code = code.trim();
                if (DataStore.isBookCodeExists(code, 0)) {
                    String msg = "Mã sách '" + escapeJson(code).replace("\"", "") + "' đã tồn tại trên hệ thống. Vui lòng đổi mã sách khác!";
                    sendResponse(exchange, 400, "application/json; charset=UTF-8",
                            "{\"success\":false,\"message\":" + escapeJson(msg) + "}");
                    return;
                }
            }
            if (image == null || image.trim().isEmpty()) {
                image = "/images/default-book.jpg";
            }
            if (promotion == null || promotion.trim().isEmpty()) {
                promotion = "Sản phẩm chính hãng Bookora";
            }

            Book newBook = new Book(
                    0, code.trim(), title.trim(), author.trim(), publisher.trim(),
                    price, origPrice > 0 ? origPrice : price, category.trim(), stock,
                    5.0, 0, image.trim(), desc != null ? desc.trim() : "", promotion.trim(), isBestSeller,
                    publishYear, pageCount, weight, dimensions, coverFormat
            );

            boolean added = DataStore.addBook(newBook);
            if (added) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Thêm sách thành công.\"}");
            } else {
                sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Có lỗi khi lưu sách vào cơ sở dữ liệu!\"}");
            }
        }
    }

    /**
     * API Admin: POST /api/admin/books/edit
     */
    static class ApiAdminBookEditHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Từ chối truy cập! Quyền ADMIN là bắt buộc.\"}");
                return;
            }

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            int id = extractJsonInt(body, "id", 0);
            if (id <= 0 && params.containsKey("id")) {
                try { id = Integer.parseInt(params.get("id")); } catch (Exception ignored) {}
            }

            Book existing = DataStore.getBookById(id);
            if (existing == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Sách không tồn tại để chỉnh sửa!\"}");
                return;
            }

            String title = extractJsonString(body, "title");
            if (title == null) title = params.getOrDefault("title", "").trim();

            String code = extractJsonString(body, "code");
            if (code == null) code = params.getOrDefault("code", "").trim();

            String author = extractJsonString(body, "author");
            if (author == null) author = params.getOrDefault("author", "").trim();

            String publisher = extractJsonString(body, "publisher");
            if (publisher == null) publisher = params.getOrDefault("publisher", "").trim();

            String category = extractJsonString(body, "category");
            if (category == null) category = params.getOrDefault("category", "").trim();

            String desc = extractJsonString(body, "description");
            if (desc == null) desc = params.getOrDefault("description", "").trim();

            String image = extractJsonString(body, "image");
            if (image == null) image = params.getOrDefault("image", "").trim();

            String promotion = extractJsonString(body, "promotion");
            if (promotion == null) promotion = params.getOrDefault("promotion", "").trim();

            int stock = extractJsonInt(body, "stock", -999);
            if (stock == -999 && params.containsKey("stock")) {
                try { stock = Integer.parseInt(params.get("stock")); } catch (Exception ignored) {}
            }

            double price = -1;
            String priceStr = extractJsonString(body, "price");
            if (priceStr == null) priceStr = params.get("price");
            if (priceStr != null) {
                try { price = Double.parseDouble(priceStr); } catch (Exception ignored) {}
            }

            double origPrice = 0;
            String origPriceStr = extractJsonString(body, "originalPrice");
            if (origPriceStr == null) origPriceStr = params.get("originalPrice");
            if (origPriceStr != null) {
                try { origPrice = Double.parseDouble(origPriceStr); } catch (Exception ignored) {}
            }

            boolean isBestSeller = extractJsonBoolean(body, "isBestSeller", existing.isBestSeller());

            int publishYear = extractJsonInt(body, "publishYear", existing.getPublishYear());
            if (params.containsKey("publishYear")) {
                try { publishYear = Integer.parseInt(params.get("publishYear")); } catch (Exception ignored) {}
            }
            int pageCount = extractJsonInt(body, "pageCount", existing.getPageCount());
            if (params.containsKey("pageCount")) {
                try { pageCount = Integer.parseInt(params.get("pageCount")); } catch (Exception ignored) {}
            }
            int weight = extractJsonInt(body, "weight", existing.getWeight());
            if (params.containsKey("weight")) {
                try { weight = Integer.parseInt(params.get("weight")); } catch (Exception ignored) {}
            }
            String dimensions = extractJsonString(body, "dimensions");
            if (dimensions == null && params.containsKey("dimensions")) dimensions = params.get("dimensions");
            if (dimensions == null) dimensions = existing.getDimensions();

            String coverFormat = extractJsonString(body, "coverFormat");
            if (coverFormat == null && params.containsKey("coverFormat")) coverFormat = params.get("coverFormat");
            if (coverFormat == null) coverFormat = existing.getCoverFormat();

            // Validation
            if (title == null || title.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tên sách không được để trống.\"}");
                return;
            }
            if (author == null || author.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tác giả không hợp lệ.\"}");
                return;
            }
            if (publisher == null || publisher.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Nhà xuất bản không hợp lệ.\"}");
                return;
            }
            if (category == null || category.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Danh mục không hợp lệ.\"}");
                return;
            }
            if (price < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Giá sách không hợp lệ.\"}");
                return;
            }
            if (stock < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Số lượng tồn kho không được nhỏ hơn 0.\"}");
                return;
            }

            if (code != null && !code.trim().isEmpty()) {
                code = code.trim();
                if (DataStore.isBookCodeExists(code, existing.getId())) {
                    String msg = "Mã sách '" + escapeJson(code).replace("\"", "") + "' đã tồn tại trên hệ thống. Vui lòng đổi mã sách khác!";
                    sendResponse(exchange, 400, "application/json; charset=UTF-8",
                            "{\"success\":false,\"message\":" + escapeJson(msg) + "}");
                    return;
                }
            }

            existing.setCode(code != null && !code.trim().isEmpty() ? code.trim() : existing.getCode());
            existing.setTitle(title.trim());
            existing.setAuthor(author.trim());
            existing.setPublisher(publisher.trim());
            existing.setCategory(category.trim());
            existing.setPrice(price);
            existing.setOriginalPrice(origPrice > 0 ? origPrice : price);
            existing.setStock(stock);
            if (image != null && !image.trim().isEmpty()) existing.setImage(image.trim());
            existing.setDescription(desc != null ? desc.trim() : "");
            existing.setPromotion(promotion != null ? promotion.trim() : "");
            existing.setBestSeller(isBestSeller);
            existing.setPublishYear(publishYear > 0 ? publishYear : 2024);
            existing.setPageCount(pageCount > 0 ? pageCount : 250);
            existing.setWeight(weight > 0 ? weight : 350);
            existing.setDimensions(dimensions != null && !dimensions.trim().isEmpty() ? dimensions.trim() : "21 x 13.5 x 1.2 cm");
            existing.setCoverFormat(coverFormat != null && !coverFormat.trim().isEmpty() ? coverFormat.trim() : "Bìa Mềm");

            boolean updated = DataStore.updateBook(existing);
            if (updated) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Cập nhật sách thành công.\"}");
            } else {
                sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Có lỗi khi cập nhật cơ sở dữ liệu!\"}");
            }
        }
    }

    /**
     * API Admin: POST /api/admin/books/update-stock
     */
    static class ApiAdminStockUpdateHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Từ chối truy cập! Quyền ADMIN là bắt buộc.\"}");
                return;
            }

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            int id = extractJsonInt(body, "id", 0);
            if (id <= 0 && params.containsKey("id")) {
                try { id = Integer.parseInt(params.get("id")); } catch (Exception ignored) {}
            }

            Book existing = DataStore.getBookById(id);
            if (existing == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Sách không tồn tại!\"}");
                return;
            }

            int newStock = extractJsonInt(body, "stock", -999);
            if (newStock == -999 && params.containsKey("stock")) {
                try { newStock = Integer.parseInt(params.get("stock")); } catch (Exception ignored) {}
            }
            if (newStock == -999 && params.containsKey("newStock")) {
                try { newStock = Integer.parseInt(params.get("newStock")); } catch (Exception ignored) {}
            }

            if (newStock < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Số lượng tồn kho không được nhỏ hơn 0.\"}");
                return;
            }

            boolean updated = DataStore.updateStock(id, newStock);
            if (updated) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", String.format("{\"success\":true,\"message\":\"Cập nhật tồn kho thành công.\",\"newStock\":%d}", newStock));
            } else {
                sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Có lỗi khi cập nhật kho!\"}");
            }
        }
    }

    /**
     * API Admin: GET/POST /api/admin/books/check-delete
     * Kiểm tra dữ liệu liên quan trong bảng CT_DON_HANG trước khi thực hiện thao tác xóa
     */
    static class ApiAdminBookCheckDeleteHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Từ chối truy cập! Quyền ADMIN là bắt buộc.\"}");
                return;
            }

            int id = 0;
            String query = exchange.getRequestURI().getQuery();
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                if (qp.containsKey("id")) {
                    try { id = Integer.parseInt(qp.get("id")); } catch (Exception ignored) {}
                }
            }
            if (id <= 0 && "POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                String body = readRequestBody(exchange);
                Map<String, String> params = parseQueryString(body);
                id = extractJsonInt(body, "id", 0);
                if (id <= 0 && params.containsKey("id")) {
                    try { id = Integer.parseInt(params.get("id")); } catch (Exception ignored) {}
                }
            }

            if (id <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"ID sách không hợp lệ!\"}");
                return;
            }

            DataStore.BookDeleteCheck check = DataStore.checkBookDeleteConditions(id);
            if (!check.isExists()) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không tìm thấy sách yêu cầu!\"}");
                return;
            }

            String resp = String.format(
                    "{\"success\":true,\"bookId\":%d,\"title\":%s,\"code\":%s,\"currentStatus\":%s,\"hasOrders\":%b,\"orderCount\":%d,\"action\":%s,\"message\":%s}",
                    check.getBookId(),
                    escapeJson(check.getBookTitle()),
                    escapeJson(check.getBookCode()),
                    escapeJson(check.getCurrentStatus()),
                    check.isHasOrders(),
                    check.getOrderCount(),
                    escapeJson(check.getAction()),
                    escapeJson(check.getMessage())
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", resp);
        }
    }

    /**
     * API Admin: POST /api/admin/books/delete
     * Xử lý xóa sách hoặc chuyển sang Ngừng kinh doanh nếu sách đã phát sinh đơn hàng trong CT_DON_HANG
     */
    static class ApiAdminBookDeleteHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Từ chối truy cập! Quyền ADMIN là bắt buộc.\"}");
                return;
            }

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            int id = extractJsonInt(body, "id", 0);
            if (id <= 0 && params.containsKey("id")) {
                try { id = Integer.parseInt(params.get("id")); } catch (Exception ignored) {}
            }

            if (id <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"ID sách không hợp lệ!\"}");
                return;
            }

            DataStore.DeleteBookResult res = DataStore.deleteOrDiscontinueBook(id);
            if (!res.isSuccess()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", 
                        String.format("{\"success\":false,\"message\":%s}", escapeJson(res.getMessage())));
            } else {
                String resp = String.format(
                        "{\"success\":true,\"action\":%s,\"orderCount\":%d,\"message\":%s}",
                        escapeJson(res.getAction()),
                        res.getOrderCount(),
                        escapeJson(res.getMessage())
                );
                sendResponse(exchange, 200, "application/json; charset=UTF-8", resp);
            }
        }
    }

    /**
     * API Admin: POST /api/admin/books/reactivate
     * Khôi phục trạng thái Đang kinh doanh cho sách đã Ngừng kinh doanh
     */
    static class ApiAdminBookReactivateHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Từ chối truy cập! Quyền ADMIN là bắt buộc.\"}");
                return;
            }

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            int id = extractJsonInt(body, "id", 0);
            if (id <= 0 && params.containsKey("id")) {
                try { id = Integer.parseInt(params.get("id")); } catch (Exception ignored) {}
            }

            if (id <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"ID sách không hợp lệ!\"}");
                return;
            }

            boolean ok = DataStore.reactivateBook(id);
            if (ok) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Đã mở lại kinh doanh cho cuốn sách thành công!\"}");
            } else {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không thể khôi phục trạng thái sách!\"}");
            }
        }
    }

    /**
     * API: POST /api/upload-avatar
     * Nhận file ảnh tải lên từ máy tính (Base64 data URL), lưu vào thư mục /uploads/avatars/
     * và cập nhật trực tiếp vào cơ sở dữ liệu MySQL.
     */
    static class ApiUploadAvatarHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng đăng nhập để tải ảnh đại diện!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String avatarData = extractJsonString(body, "avatarData");
            if (avatarData == null || avatarData.trim().isEmpty()) {
                Map<String, String> formData = parseFormData(exchange);
                avatarData = formData.getOrDefault("avatarData", "");
            }

            if (avatarData == null || avatarData.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng chọn tệp hình ảnh từ máy tính!\"}");
                return;
            }

            try {
                String base64Content = avatarData.trim();
                String ext = ".jpg";
                if (base64Content.contains("data:image/png;base64,")) {
                    ext = ".png";
                    base64Content = base64Content.replace("data:image/png;base64,", "");
                } else if (base64Content.contains("data:image/jpeg;base64,")) {
                    ext = ".jpg";
                    base64Content = base64Content.replace("data:image/jpeg;base64,", "");
                } else if (base64Content.contains("data:image/webp;base64,")) {
                    ext = ".webp";
                    base64Content = base64Content.replace("data:image/webp;base64,", "");
                } else if (base64Content.contains("data:image/gif;base64,")) {
                    ext = ".gif";
                    base64Content = base64Content.replace("data:image/gif;base64,", "");
                } else if (base64Content.contains(";base64,")) {
                    base64Content = base64Content.substring(base64Content.indexOf(";base64,") + 8);
                }

                byte[] imageBytes = Base64.getDecoder().decode(base64Content.replaceAll("\\s+", ""));
                if (imageBytes.length > 5 * 1024 * 1024) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Kích thước hình ảnh quá lớn! Vui lòng chọn ảnh nhỏ hơn 5MB.\"}");
                    return;
                }

                String filename = "avatar_" + user.getUsername().toLowerCase() + "_" + System.currentTimeMillis() + ext;
                Path uploadDir = WEBAPP_DIR.resolve("uploads").resolve("avatars");
                if (!Files.exists(uploadDir)) {
                    Files.createDirectories(uploadDir);
                }

                Path filePath = uploadDir.resolve(filename);
                Files.write(filePath, imageBytes);

                String avatarUrl = "/uploads/avatars/" + filename;

                // Cập nhật thông tin avatar vào MySQL và memory
                boolean updated = DataStore.updateUserProfile(user.getUsername(), user.getFullName(), user.getEmail(), user.getPhone(), avatarUrl);

                if (updated) {
                    sendResponse(exchange, 200, "application/json; charset=UTF-8",
                            String.format("{\"success\":true,\"message\":\"Tải lên và cập nhật ảnh đại diện thành công!\",\"avatarUrl\":%s}", escapeJson(avatarUrl)));
                } else {
                    sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không thể cập nhật ảnh đại diện vào cơ sở dữ liệu!\"}");
                }

            } catch (Exception e) {
                System.err.println("⚠️ Lỗi xử lý tải ảnh đại diện: " + e.getMessage());
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Định dạng hình ảnh không hợp lệ hoặc bị lỗi mã hóa!\"}");
            }
        }
    }

    /**
     * API Admin: POST /api/admin/books/upload-cover
     * Nhận file ảnh tải lên từ máy tính (Base64 data URL), lưu vào thư mục /uploads/books/
     */
    static class ApiAdminBookUploadCoverHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Từ chối truy cập! Quyền ADMIN là bắt buộc.\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String coverData = extractJsonString(body, "coverData");
            if (coverData == null || coverData.trim().isEmpty()) {
                Map<String, String> formData = parseFormData(exchange);
                coverData = formData.getOrDefault("coverData", "");
            }

            if (coverData == null || coverData.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng chọn tệp hình ảnh từ máy tính!\"}");
                return;
            }

            try {
                String base64Content = coverData.trim();
                String ext = ".jpg";
                if (base64Content.contains("data:image/png;base64,")) {
                    ext = ".png";
                    base64Content = base64Content.replace("data:image/png;base64,", "");
                } else if (base64Content.contains("data:image/jpeg;base64,")) {
                    ext = ".jpg";
                    base64Content = base64Content.replace("data:image/jpeg;base64,", "");
                } else if (base64Content.contains("data:image/webp;base64,")) {
                    ext = ".webp";
                    base64Content = base64Content.replace("data:image/webp;base64,", "");
                } else if (base64Content.contains("data:image/gif;base64,")) {
                    ext = ".gif";
                    base64Content = base64Content.replace("data:image/gif;base64,", "");
                } else if (base64Content.contains(";base64,")) {
                    base64Content = base64Content.substring(base64Content.indexOf(";base64,") + 8);
                }

                byte[] imageBytes = Base64.getDecoder().decode(base64Content.replaceAll("\\s+", ""));
                if (imageBytes.length > 5 * 1024 * 1024) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Kích thước hình ảnh quá lớn! Vui lòng chọn ảnh nhỏ hơn 5MB.\"}");
                    return;
                }

                String filename = "book_cover_" + System.currentTimeMillis() + ext;
                Path uploadDir = WEBAPP_DIR.resolve("uploads").resolve("books");
                if (!Files.exists(uploadDir)) {
                    Files.createDirectories(uploadDir);
                }

                Path filePath = uploadDir.resolve(filename);
                Files.write(filePath, imageBytes);

                String imageUrl = "/uploads/books/" + filename;

                sendResponse(exchange, 200, "application/json; charset=UTF-8",
                        String.format("{\"success\":true,\"message\":\"Tải ảnh bìa sách thành công!\",\"imageUrl\":%s}", escapeJson(imageUrl)));

            } catch (Exception e) {
                System.err.println("⚠️ Lỗi xử lý tải ảnh bìa sách: " + e.getMessage());
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Định dạng hình ảnh không hợp lệ hoặc bị lỗi mã hóa!\"}");
            }
        }
    }

    // =========================================================================
    // API QUẢN LÝ KHÁCH HÀNG DÀNH CHO ADMIN (/api/admin/customers/*)
    // =========================================================================

    /**
     * GET /api/admin/customers?search=...
     * Tra cứu & lấy danh sách khách hàng
     */
    static class ApiAdminCustomersHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String search = "";
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                search = qp.getOrDefault("search", "").trim().toLowerCase();
            }

            List<User> allUsers = DataStore.getAllUsers();
            List<Order> allOrders = DataStore.getAllOrders();

            StringBuilder json = new StringBuilder();
            json.append("{\"success\":true,\"customers\":[");
            boolean first = true;

            for (User u : allUsers) {
                // Chỉ xử lý các tài khoản khách hàng (không bao gồm ADMIN)
                if ("ADMIN".equalsIgnoreCase(u.getRole())) {
                    continue;
                }

                // Lọc theo từ khóa tìm kiếm nếu có
                if (!search.isEmpty()) {
                    boolean match = (u.getUsername() != null && u.getUsername().toLowerCase().contains(search))
                            || (u.getFullName() != null && u.getFullName().toLowerCase().contains(search))
                            || (u.getEmail() != null && u.getEmail().toLowerCase().contains(search))
                            || (u.getPhone() != null && u.getPhone().toLowerCase().contains(search));
                    if (!match) {
                        continue;
                    }
                }

                // Tính số đơn hàng của khách hàng này
                long orderCount = allOrders.stream()
                        .filter(o -> o.getUsername() != null && o.getUsername().equalsIgnoreCase(u.getUsername()))
                        .count();

                if (!first) json.append(",");
                first = false;

                json.append(String.format(
                    "{\"username\":%s,\"fullName\":%s,\"email\":%s,\"phone\":%s,\"role\":%s,\"avatar\":%s,\"status\":%s,\"orderCount\":%d}",
                    escapeJson(u.getUsername()),
                    escapeJson(u.getFullName() != null ? u.getFullName() : ""),
                    escapeJson(u.getEmail() != null ? u.getEmail() : ""),
                    escapeJson(u.getPhone() != null ? u.getPhone() : ""),
                    escapeJson(u.getRole()),
                    escapeJson(u.getAvatar() != null ? u.getAvatar() : ""),
                    escapeJson(u.getStatus()),
                    orderCount
                ));
            }

            json.append("]}");
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    /**
     * GET /api/admin/customers/detail?username=...
     * Lấy thông tin chi tiết khách hàng và lịch sử mua hàng
     */
    static class ApiAdminCustomerDetailHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String targetUsername = "";
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                targetUsername = qp.getOrDefault("username", "").trim();
            }

            if (targetUsername.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã khách hàng (username)\"}");
                return;
            }

            User customer = DataStore.findUser(targetUsername);
            if (customer == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không tìm thấy thông tin khách hàng.\"}");
                return;
            }

            List<Order> customerOrders = DataStore.getOrdersByUsername(targetUsername);

            StringBuilder json = new StringBuilder();
            json.append("{\"success\":true,");
            json.append("\"customer\":{");
            json.append(String.format(
                "\"username\":%s,\"fullName\":%s,\"email\":%s,\"phone\":%s,\"role\":%s,\"avatar\":%s,\"status\":%s",
                escapeJson(customer.getUsername()),
                escapeJson(customer.getFullName() != null ? customer.getFullName() : ""),
                escapeJson(customer.getEmail() != null ? customer.getEmail() : ""),
                escapeJson(customer.getPhone() != null ? customer.getPhone() : ""),
                escapeJson(customer.getRole()),
                escapeJson(customer.getAvatar() != null ? customer.getAvatar() : ""),
                escapeJson(customer.getStatus())
            ));
            json.append("},\"orders\":[");

            boolean first = true;
            for (Order o : customerOrders) {
                if (!first) json.append(",");
                first = false;

                json.append(String.format(
                    "{\"id\":%d,\"orderCode\":%s,\"createdAt\":%s,\"totalAmount\":%.0f,\"formattedTotalAmount\":%s,\"orderStatus\":%s,\"orderStatusText\":%s,\"paymentMethodName\":%s}",
                    o.getId(),
                    escapeJson(o.getOrderCode()),
                    escapeJson(o.getCreatedAt() != null ? o.getCreatedAt() : ""),
                    o.getTotalAmount(),
                    escapeJson(o.getFormattedTotalAmount()),
                    escapeJson(o.getOrderStatus()),
                    escapeJson(o.getOrderStatusText()),
                    escapeJson(o.getPaymentMethodName() != null ? o.getPaymentMethodName() : "COD")
                ));
            }

            json.append("]}");
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    /**
     * POST /api/admin/customers/status
     * Khóa hoặc mở khóa tài khoản khách hàng
     */
    static class ApiAdminCustomerStatusHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            String targetUsername = extractJsonString(body, "username");
            if (targetUsername == null || targetUsername.trim().isEmpty()) {
                Map<String, String> params = parseQueryString(body);
                targetUsername = params.getOrDefault("username", "").trim();
            }
            targetUsername = targetUsername.trim();

            String newStatus = extractJsonString(body, "status");
            if (newStatus == null || newStatus.trim().isEmpty()) {
                Map<String, String> params = parseQueryString(body);
                newStatus = params.getOrDefault("status", "").trim();
            }
            newStatus = newStatus.trim().toUpperCase();

            if (targetUsername.isEmpty() || (!"ACTIVE".equals(newStatus) && !"LOCKED".equals(newStatus))) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Dữ liệu không hợp lệ.\"}");
                return;
            }

            User targetUser = DataStore.findUser(targetUsername);
            if (targetUser == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không tìm thấy tài khoản khách hàng.\"}");
                return;
            }

            if ("ADMIN".equalsIgnoreCase(targetUser.getRole())) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không thể khóa tài khoản Quản trị viên!\"}");
                return;
            }

            boolean ok = DataStore.updateUserStatus(targetUsername, newStatus);
            if (ok) {
                String msg = "LOCKED".equals(newStatus) ? "Khóa tài khoản thành công." : "Mở khóa tài khoản thành công.";
                sendResponse(exchange, 200, "application/json; charset=UTF-8", String.format("{\"success\":true,\"message\":%s,\"newStatus\":%s}", escapeJson(msg), escapeJson(newStatus)));
            } else {
                String msg = "LOCKED".equals(newStatus) ? "Khóa tài khoản thất bại." : "Mở khóa tài khoản thất bại.";
                sendResponse(exchange, 500, "application/json; charset=UTF-8", String.format("{\"success\":false,\"message\":%s}", escapeJson(msg)));
            }
        }
    }

    /**
     * GET /api/admin/customers/order-detail?orderCode=...
     * Chi tiết đơn hàng trong lịch sử mua hàng của khách hàng
     */
    static class ApiAdminCustomerOrderDetailHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String orderCode = "";
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                orderCode = qp.getOrDefault("orderCode", "").trim();
            }

            if (orderCode.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu mã đơn hàng.\"}");
                return;
            }

            Order order = DataStore.getOrderByCode(orderCode);
            if (order == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không tìm thấy đơn hàng.\"}");
                return;
            }

            StringBuilder json = new StringBuilder();
            json.append("{\"success\":true,");
            json.append("\"order\":{");
            json.append(String.format(
                "\"id\":%d,\"orderCode\":%s,\"username\":%s,\"recipientName\":%s,\"recipientPhone\":%s,\"deliveryAddress\":%s,\"voucherCode\":%s,\"subtotal\":%.0f,\"discountAmount\":%.0f,\"shippingFee\":%.0f,\"totalAmount\":%.0f,\"formattedTotalAmount\":%s,\"paymentMethodCode\":%s,\"paymentMethodName\":%s,\"paymentStatus\":%s,\"orderStatus\":%s,\"orderStatusText\":%s,\"note\":%s,\"createdAt\":%s",
                order.getId(),
                escapeJson(order.getOrderCode()),
                escapeJson(order.getUsername()),
                escapeJson(order.getRecipientName() != null ? order.getRecipientName() : ""),
                escapeJson(order.getRecipientPhone() != null ? order.getRecipientPhone() : ""),
                escapeJson(order.getDeliveryAddress() != null ? order.getDeliveryAddress() : ""),
                escapeJson(order.getVoucherCode() != null ? order.getVoucherCode() : ""),
                order.getSubtotal(),
                order.getDiscountAmount(),
                order.getShippingFee(),
                order.getTotalAmount(),
                escapeJson(order.getFormattedTotalAmount()),
                escapeJson(order.getPaymentMethodCode() != null ? order.getPaymentMethodCode() : "COD"),
                escapeJson(order.getPaymentMethodName() != null ? order.getPaymentMethodName() : ""),
                escapeJson(order.getPaymentStatus() != null ? order.getPaymentStatus() : "PENDING"),
                escapeJson(order.getOrderStatus() != null ? order.getOrderStatus() : "CHO_XAC_NHAN"),
                escapeJson(order.getOrderStatusText()),
                escapeJson(order.getNote() != null ? order.getNote() : ""),
                escapeJson(order.getCreatedAt() != null ? order.getCreatedAt() : "")
            ));

            json.append("},\"items\":[");
            List<OrderItem> items = order.getItems() != null ? order.getItems() : new ArrayList<>();
            boolean first = true;
            for (OrderItem item : items) {
                if (!first) json.append(",");
                first = false;

                json.append(String.format(
                    "{\"id\":%d,\"bookId\":%d,\"bookCode\":%s,\"bookTitle\":%s,\"bookImage\":%s,\"price\":%.0f,\"quantity\":%d,\"subtotal\":%.0f}",
                    item.getId(),
                    item.getBookId(),
                    escapeJson(item.getBookCode() != null ? item.getBookCode() : ""),
                    escapeJson(item.getBookTitle() != null ? item.getBookTitle() : ""),
                    escapeJson(item.getBookImage() != null ? item.getBookImage() : ""),
                    item.getPrice(),
                    item.getQuantity(),
                    item.getSubtotal()
                ));
            }

            json.append("]}");
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    // =========================================================================
    // API QUẢN LÝ DANH MỤC SÁCH DÀNH CHO ADMIN (/api/admin/categories/*)
    // =========================================================================

    /**
     * GET /api/admin/categories?search=...
     * Tra cứu & lấy danh sách danh mục sách
     */
    static class ApiAdminCategoriesHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String search = "";
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                search = qp.getOrDefault("search", "").trim().toLowerCase();
            }

            List<Category> allCategories = DataStore.getAllCategoriesList();

            StringBuilder json = new StringBuilder();
            json.append("{\"success\":true,\"categories\":[");
            boolean first = true;

            for (Category c : allCategories) {
                if (!search.isEmpty()) {
                    boolean match = (c.getCode() != null && c.getCode().toLowerCase().contains(search))
                            || (c.getName() != null && c.getName().toLowerCase().contains(search))
                            || (c.getDescription() != null && c.getDescription().toLowerCase().contains(search));
                    if (!match) {
                        continue;
                    }
                }

                if (!first) json.append(",");
                first = false;

                json.append(String.format(
                    "{\"id\":%d,\"code\":%s,\"name\":%s,\"description\":%s,\"status\":%s,\"bookCount\":%d}",
                    c.getId(),
                    escapeJson(c.getCode() != null ? c.getCode() : ""),
                    escapeJson(c.getName() != null ? c.getName() : ""),
                    escapeJson(c.getDescription() != null ? c.getDescription() : ""),
                    escapeJson(c.getStatus()),
                    c.getBookCount()
                ));
            }

            json.append("]}");
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    /**
     * GET /api/admin/categories/detail?id=...
     * Lấy chi tiết thông tin danh mục và danh sách sách thuộc danh mục đó
     */
    static class ApiAdminCategoryDetailHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            int id = 0;
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                try { id = Integer.parseInt(qp.getOrDefault("id", "0")); } catch (Exception ignored) {}
            }

            Category category = DataStore.getCategoryById(id);
            if (category == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không tìm thấy danh mục sách.\"}");
                return;
            }

            List<Book> booksInCat = DataStore.getBooksByCategory(category.getName());

            StringBuilder json = new StringBuilder();
            json.append("{\"success\":true,");
            json.append("\"category\":{");
            json.append(String.format(
                "\"id\":%d,\"code\":%s,\"name\":%s,\"description\":%s,\"status\":%s,\"bookCount\":%d",
                category.getId(),
                escapeJson(category.getCode()),
                escapeJson(category.getName()),
                escapeJson(category.getDescription() != null ? category.getDescription() : ""),
                escapeJson(category.getStatus()),
                booksInCat.size()
            ));
            json.append("},\"books\":[");

            boolean first = true;
            for (Book b : booksInCat) {
                if (!first) json.append(",");
                first = false;

                json.append(String.format(
                    "{\"id\":%d,\"code\":%s,\"title\":%s,\"author\":%s,\"price\":%.0f,\"formattedPrice\":%s,\"stock\":%d,\"image\":%s}",
                    b.getId(),
                    escapeJson(b.getCode()),
                    escapeJson(b.getTitle()),
                    escapeJson(b.getAuthor()),
                    b.getPrice(),
                    escapeJson(b.getFormattedPrice()),
                    b.getStock(),
                    escapeJson(b.getImage() != null ? b.getImage() : "")
                ));
            }

            json.append("]}");
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    /**
     * POST /api/admin/categories/add
     * Thêm danh mục sách mới
     */
    static class ApiAdminCategoryAddHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            String name = extractJsonString(body, "name");
            if (name == null || name.trim().isEmpty()) {
                name = params.getOrDefault("name", "").trim();
            }

            String code = extractJsonString(body, "code");
            if (code == null || code.trim().isEmpty()) {
                code = params.getOrDefault("code", "").trim();
            }

            String description = extractJsonString(body, "description");
            if (description == null) {
                description = params.getOrDefault("description", "").trim();
            }

            String status = extractJsonString(body, "status");
            if (status == null || status.trim().isEmpty()) {
                status = params.getOrDefault("status", "ACTIVE").trim();
            }

            // Validation 1: Tên danh mục không được để trống (Requirement 6)
            if (name.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tên danh mục không được để trống.\"}");
                return;
            }

            // Validation 2: Tên danh mục không được trùng (Requirement 6)
            if (DataStore.getCategoryByName(name.trim()) != null) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tên danh mục đã tồn tại.\"}");
                return;
            }

            Category cat = new Category(0, code, name.trim(), description, status);
            boolean ok = DataStore.addCategory(cat);
            if (ok) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Thêm danh mục thành công.\"}");
            } else {
                sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thêm danh mục thất bại. Vui lòng thử lại.\"}");
            }
        }
    }

    /**
     * POST /api/admin/categories/edit
     * Sửa danh mục sách
     */
    static class ApiAdminCategoryEditHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            int id = extractJsonInt(body, "id", 0);
            if (id == 0 && params.containsKey("id")) {
                try { id = Integer.parseInt(params.get("id")); } catch (Exception ignored) {}
            }

            String name = extractJsonString(body, "name");
            if (name == null || name.trim().isEmpty()) {
                name = params.getOrDefault("name", "").trim();
            }

            String description = extractJsonString(body, "description");
            if (description == null) {
                description = params.getOrDefault("description", "").trim();
            }

            String status = extractJsonString(body, "status");
            if (status == null || status.trim().isEmpty()) {
                status = params.getOrDefault("status", "ACTIVE").trim();
            }

            if (id <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Danh mục không hợp lệ.\"}");
                return;
            }

            Category existing = DataStore.getCategoryById(id);
            if (existing == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Danh mục không tồn tại.\"}");
                return;
            }

            // Validation 1: Tên không được rỗng (Requirement 7)
            if (name.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tên danh mục không được để trống.\"}");
                return;
            }

            // Validation 2: Tên không được trùng với danh mục khác (Requirement 7)
            Category existingByName = DataStore.getCategoryByName(name.trim());
            if (existingByName != null && existingByName.getId() != id) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tên danh mục đã tồn tại.\"}");
                return;
            }

            existing.setName(name.trim());
            existing.setDescription(description);
            existing.setStatus(status);

            boolean ok = DataStore.updateCategory(existing);
            if (ok) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Cập nhật danh mục thành công.\"}");
            } else {
                sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Cập nhật danh mục thất bại.\"}");
            }
        }
    }

    /**
     * POST /api/admin/categories/delete
     * Xóa danh mục sách (Kiểm tra xem có sách sử dụng hay không)
     */
    static class ApiAdminCategoryDeleteHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            int id = extractJsonInt(body, "id", 0);
            if (id == 0 && params.containsKey("id")) {
                try { id = Integer.parseInt(params.get("id")); } catch (Exception ignored) {}
            }

            if (id <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Mã danh mục không hợp lệ.\"}");
                return;
            }

            Category cat = DataStore.getCategoryById(id);
            if (cat == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Danh mục không tồn tại.\"}");
                return;
            }

            // Kiểm tra danh mục đang có sách (Requirement 10)
            List<Book> booksInCat = DataStore.getBooksByCategory(cat.getName());
            if (booksInCat != null && !booksInCat.isEmpty()) {
                String errMsg = String.format("Không thể xóa danh mục vì danh mục đang được sử dụng bởi %d cuốn sách. Vui lòng chuyển các sách sang danh mục khác trước khi xóa.", booksInCat.size());
                sendResponse(exchange, 400, "application/json; charset=UTF-8", String.format("{\"success\":false,\"message\":%s,\"bookCount\":%d}", escapeJson(errMsg), booksInCat.size()));
                return;
            }

            boolean ok = DataStore.deleteCategory(id);
            if (ok) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Xóa danh mục thành công.\"}");
            } else {
                sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Xóa danh mục thất bại.\"}");
            }
        }
    }

    // =========================================================================
    // API QUẢN LÝ KHUYẾN MÃI VÀ MÃ GIẢM GIÁ DÀNH CHO ADMIN (/api/admin/promotions/*)
    // =========================================================================

    /**
     * GET /api/admin/promotions?search=...&status=...&type=...
     * Tra cứu & lọc danh sách mã giảm giá
     */
    static class ApiAdminPromotionsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String search = "";
            String statusFilter = "ALL";
            String typeFilter = "ALL";

            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                search = qp.getOrDefault("search", "").trim().toLowerCase();
                statusFilter = qp.getOrDefault("status", "ALL").trim().toUpperCase();
                typeFilter = qp.getOrDefault("type", "ALL").trim().toUpperCase();
            }

            List<Voucher> allVouchers = DataStore.getAllVouchersList();
            StringBuilder json = new StringBuilder();
            json.append("{\"success\":true,\"vouchers\":[");
            boolean first = true;

            for (Voucher v : allVouchers) {
                // Search filter (code or title)
                if (!search.isEmpty()) {
                    boolean match = (v.getCode() != null && v.getCode().toLowerCase().contains(search))
                            || (v.getTitle() != null && v.getTitle().toLowerCase().contains(search))
                            || (v.getDescription() != null && v.getDescription().toLowerCase().contains(search));
                    if (!match) continue;
                }

                // Status filter (ALL, ACTIVE, SCHEDULED, EXPIRED, DISABLED, DEPLETED)
                if (!"ALL".equalsIgnoreCase(statusFilter)) {
                    if (!v.getStatusCode().equalsIgnoreCase(statusFilter)) {
                        continue;
                    }
                }

                // Type filter (ALL, PERCENT, FIXED)
                if (!"ALL".equalsIgnoreCase(typeFilter)) {
                    if (!v.getDiscountType().equalsIgnoreCase(typeFilter)) {
                        continue;
                    }
                }

                if (!first) json.append(",");
                first = false;

                json.append(String.format(
                    "{\"id\":%d,\"code\":%s,\"title\":%s,\"description\":%s,\"discountType\":%s,\"discountValue\":%.0f,\"minOrderAmount\":%.0f,\"maxOrderAmount\":%.0f,\"maxDiscountAmount\":%.0f,\"startDate\":%s,\"endDate\":%s,\"isActive\":%b,\"usageLimit\":%d,\"usedCount\":%d,\"statusCode\":%s,\"statusText\":%s}",
                    v.getId(),
                    escapeJson(v.getCode()),
                    escapeJson(v.getTitle()),
                    escapeJson(v.getDescription() != null ? v.getDescription() : ""),
                    escapeJson(v.getDiscountType()),
                    v.getDiscountValue(),
                    v.getMinOrderAmount(),
                    v.getMaxOrderAmount(),
                    v.getMaxDiscountAmount(),
                    escapeJson(v.getStartDate() != null ? v.getStartDate() : ""),
                    escapeJson(v.getEndDate() != null ? v.getEndDate() : ""),
                    v.isActive(),
                    v.getUsageLimit(),
                    v.getUsedCount(),
                    escapeJson(v.getStatusCode()),
                    escapeJson(v.getStatusText())
                ));
            }

            json.append("]}");
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    /**
     * GET /api/admin/promotions/detail?id=...
     * Xem chi tiết mã giảm giá và danh sách đơn hàng đã dùng mã
     */
    static class ApiAdminPromotionDetailHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            int id = 0;
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                try { id = Integer.parseInt(qp.getOrDefault("id", "0")); } catch (Exception ignored) {}
            }

            Voucher v = DataStore.getVoucherById(id);
            if (v == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Mã giảm giá không tồn tại!\"}");
                return;
            }

            List<Order> usedOrders = DataStore.getOrdersByVoucherCode(v.getCode());

            StringBuilder json = new StringBuilder();
            json.append("{\"success\":true,\"voucher\":");
            json.append(String.format(
                "{\"id\":%d,\"code\":%s,\"title\":%s,\"description\":%s,\"discountType\":%s,\"discountValue\":%.0f,\"minOrderAmount\":%.0f,\"maxOrderAmount\":%.0f,\"maxDiscountAmount\":%.0f,\"startDate\":%s,\"endDate\":%s,\"isActive\":%b,\"usageLimit\":%d,\"usedCount\":%d,\"statusCode\":%s,\"statusText\":%s}",
                v.getId(),
                escapeJson(v.getCode()),
                escapeJson(v.getTitle()),
                escapeJson(v.getDescription() != null ? v.getDescription() : ""),
                escapeJson(v.getDiscountType()),
                v.getDiscountValue(),
                v.getMinOrderAmount(),
                v.getMaxOrderAmount(),
                v.getMaxDiscountAmount(),
                escapeJson(v.getStartDate() != null ? v.getStartDate() : ""),
                escapeJson(v.getEndDate() != null ? v.getEndDate() : ""),
                v.isActive(),
                v.getUsageLimit(),
                v.getUsedCount(),
                escapeJson(v.getStatusCode()),
                escapeJson(v.getStatusText())
            ));

            json.append(",\"usedOrders\":[");
            boolean first = true;
            for (Order o : usedOrders) {
                if (!first) json.append(",");
                first = false;
                json.append(String.format(
                    "{\"id\":%d,\"orderCode\":%s,\"username\":%s,\"recipientName\":%s,\"recipientPhone\":%s,\"discountAmount\":%.0f,\"totalAmount\":%.0f,\"orderStatus\":%s,\"createdAt\":%s}",
                    o.getId(),
                    escapeJson(o.getOrderCode()),
                    escapeJson(o.getUsername()),
                    escapeJson(o.getRecipientName() != null ? o.getRecipientName() : ""),
                    escapeJson(o.getRecipientPhone() != null ? o.getRecipientPhone() : ""),
                    o.getDiscountAmount(),
                    o.getTotalAmount(),
                    escapeJson(o.getOrderStatus()),
                    escapeJson(o.getCreatedAt() != null ? o.getCreatedAt() : "")
                ));
            }
            json.append("]}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    /**
     * POST /api/admin/promotions/add
     * Thêm mới mã giảm giá
     */
    static class ApiAdminPromotionAddHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            String code = extractJsonString(body, "code");
            if (code == null) code = params.getOrDefault("code", "");

            String title = extractJsonString(body, "title");
            if (title == null) title = params.getOrDefault("title", "");

            String description = extractJsonString(body, "description");
            if (description == null) description = params.getOrDefault("description", "");

            String discountType = extractJsonString(body, "discountType");
            if (discountType == null) discountType = params.getOrDefault("discountType", "PERCENT");

            double discountValue = extractJsonDouble(body, "discountValue", -1);
            if (discountValue < 0 && params.containsKey("discountValue")) {
                try { discountValue = Double.parseDouble(params.get("discountValue")); } catch (Exception ignored) {}
            }

            double minOrderAmount = extractJsonDouble(body, "minOrderAmount", 0);
            if (minOrderAmount == 0 && params.containsKey("minOrderAmount")) {
                try { minOrderAmount = Double.parseDouble(params.get("minOrderAmount")); } catch (Exception ignored) {}
            }

            double maxOrderAmount = extractJsonDouble(body, "maxOrderAmount", 0);
            if (maxOrderAmount == 0 && params.containsKey("maxOrderAmount")) {
                try { maxOrderAmount = Double.parseDouble(params.get("maxOrderAmount")); } catch (Exception ignored) {}
            }

            double maxDiscountAmount = extractJsonDouble(body, "maxDiscountAmount", 0);
            if (maxDiscountAmount == 0 && params.containsKey("maxDiscountAmount")) {
                try { maxDiscountAmount = Double.parseDouble(params.get("maxDiscountAmount")); } catch (Exception ignored) {}
            }

            int usageLimit = extractJsonInt(body, "usageLimit", 0);
            if (usageLimit == 0 && params.containsKey("usageLimit")) {
                try { usageLimit = Integer.parseInt(params.get("usageLimit")); } catch (Exception ignored) {}
            }

            String startDate = extractJsonString(body, "startDate");
            if (startDate == null) startDate = params.getOrDefault("startDate", "");

            String endDate = extractJsonString(body, "endDate");
            if (endDate == null) endDate = params.getOrDefault("endDate", "");

            boolean isActive = true;
            if (body.contains("\"isActive\":false")) isActive = false;

            // Validation rules
            if (code == null || code.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng nhập mã giảm giá!\"}");
                return;
            }

            String cleanCode = code.trim().toUpperCase().replaceAll("\\s+", "");
            if (cleanCode.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Mã giảm giá không chứa khoảng trắng hợp lệ!\"}");
                return;
            }

            if (title == null || title.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng nhập tên chương trình khuyến mãi!\"}");
                return;
            }

            if (!"PERCENT".equalsIgnoreCase(discountType) && !"FIXED".equalsIgnoreCase(discountType)) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Loại giảm giá không hợp lệ (Phần trăm hoặc Tiền cố định)!\"}");
                return;
            }

            if (discountValue <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Giá trị giảm phải lớn hơn 0!\"}");
                return;
            }

            if ("PERCENT".equalsIgnoreCase(discountType) && discountValue > 100) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Phần trăm giảm giá không được vượt quá 100%!\"}");
                return;
            }

            if (minOrderAmount < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Đơn hàng tối thiểu không được nhỏ hơn 0!\"}");
                return;
            }

            if (maxOrderAmount < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Đơn hàng tối đa không được nhỏ hơn 0!\"}");
                return;
            }

            if (maxOrderAmount > 0 && minOrderAmount > maxOrderAmount) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Giá trị đơn tối đa cho phép không được nhỏ hơn đơn tối thiểu!\"}");
                return;
            }

            if (maxDiscountAmount < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Mức giảm tối đa không được nhỏ hơn 0!\"}");
                return;
            }

            if (usageLimit < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Số lần sử dụng không được nhỏ hơn 0!\"}");
                return;
            }

            if (startDate == null || startDate.trim().isEmpty() || endDate == null || endDate.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng chọn thời gian bắt đầu và kết thúc!\"}");
                return;
            }

            try {
                java.time.LocalDate start = java.time.LocalDate.parse(startDate.trim());
                java.time.LocalDate end = java.time.LocalDate.parse(endDate.trim());
                if (start.isAfter(end)) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Ngày bắt đầu không được lớn hơn ngày kết thúc!\"}");
                    return;
                }
            } catch (Exception e) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Định dạng ngày bắt đầu hoặc ngày kết thúc không hợp lệ (YYYY-MM-DD)!\"}");
                return;
            }

            Voucher v = new Voucher(0, cleanCode, title.trim(), description.trim(), discountType.toUpperCase(),
                    discountValue, minOrderAmount, maxOrderAmount, maxDiscountAmount, startDate.trim(), endDate.trim(), isActive, usageLimit, 0);

            String err = DataStore.addVoucher(v);
            if (err != null) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", String.format("{\"success\":false,\"message\":%s}", escapeJson(err)));
            } else {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Thêm mới mã giảm giá thành công!\"}");
            }
        }
    }

    /**
     * POST /api/admin/promotions/edit
     * Chỉnh sửa thông tin mã giảm giá
     */
    static class ApiAdminPromotionEditHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            int id = extractJsonInt(body, "id", 0);
            if (id == 0 && params.containsKey("id")) {
                try { id = Integer.parseInt(params.get("id")); } catch (Exception ignored) {}
            }

            Voucher existing = DataStore.getVoucherById(id);
            if (existing == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Mã giảm giá không tồn tại!\"}");
                return;
            }

            String code = extractJsonString(body, "code");
            if (code == null) code = existing.getCode();

            String title = extractJsonString(body, "title");
            if (title == null) title = existing.getTitle();

            String description = extractJsonString(body, "description");
            if (description == null) description = existing.getDescription();

            String discountType = extractJsonString(body, "discountType");
            if (discountType == null) discountType = existing.getDiscountType();

            double discountValue = extractJsonDouble(body, "discountValue", existing.getDiscountValue());
            double minOrderAmount = extractJsonDouble(body, "minOrderAmount", existing.getMinOrderAmount());
            double maxOrderAmount = extractJsonDouble(body, "maxOrderAmount", existing.getMaxOrderAmount());
            double maxDiscountAmount = extractJsonDouble(body, "maxDiscountAmount", existing.getMaxDiscountAmount());
            int usageLimit = extractJsonInt(body, "usageLimit", existing.getUsageLimit());

            String startDate = extractJsonString(body, "startDate");
            if (startDate == null) startDate = existing.getStartDate();

            String endDate = extractJsonString(body, "endDate");
            if (endDate == null) endDate = existing.getEndDate();

            boolean isActive = existing.isActive();
            if (body.contains("\"isActive\":false")) isActive = false;
            else if (body.contains("\"isActive\":true")) isActive = true;

            // Validations
            if (code == null || code.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng nhập mã giảm giá!\"}");
                return;
            }

            String cleanCode = code.trim().toUpperCase().replaceAll("\\s+", "");

            if (title == null || title.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng nhập tên chương trình khuyến mãi!\"}");
                return;
            }

            if (discountValue <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Giá trị giảm phải lớn hơn 0!\"}");
                return;
            }

            if ("PERCENT".equalsIgnoreCase(discountType) && discountValue > 100) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Phần trăm giảm giá không được vượt quá 100%!\"}");
                return;
            }

            if (minOrderAmount < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Đơn hàng tối thiểu không được nhỏ hơn 0!\"}");
                return;
            }

            if (maxOrderAmount < 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Đơn hàng tối đa không được nhỏ hơn 0!\"}");
                return;
            }

            if (maxOrderAmount > 0 && minOrderAmount > maxOrderAmount) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Giá trị đơn tối đa cho phép không được nhỏ hơn đơn tối thiểu!\"}");
                return;
            }

            if (startDate == null || startDate.trim().isEmpty() || endDate == null || endDate.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng chọn thời gian bắt đầu và kết thúc!\"}");
                return;
            }

            try {
                java.time.LocalDate start = java.time.LocalDate.parse(startDate.trim());
                java.time.LocalDate end = java.time.LocalDate.parse(endDate.trim());
                if (start.isAfter(end)) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Ngày bắt đầu không được lớn hơn ngày kết thúc!\"}");
                    return;
                }
            } catch (Exception e) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Định dạng ngày bắt đầu hoặc ngày kết thúc không hợp lệ (YYYY-MM-DD)!\"}");
                return;
            }

            Voucher updated = new Voucher(id, cleanCode, title.trim(), description.trim(), discountType.toUpperCase(),
                    discountValue, minOrderAmount, maxOrderAmount, maxDiscountAmount, startDate.trim(), endDate.trim(), isActive, usageLimit, existing.getUsedCount());

            String err = DataStore.updateVoucher(updated);
            if (err != null) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", String.format("{\"success\":false,\"message\":%s}", escapeJson(err)));
            } else {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Cập nhật mã giảm giá thành công!\"}");
            }
        }
    }

    /**
     * POST /api/admin/promotions/delete
     * Xóa mã giảm giá (Chỉ cho phép khi chưa được sử dụng trong đơn hàng)
     */
    static class ApiAdminPromotionDeleteHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            int id = extractJsonInt(body, "id", 0);
            if (id == 0 && params.containsKey("id")) {
                try { id = Integer.parseInt(params.get("id")); } catch (Exception ignored) {}
            }

            if (id <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Mã giảm giá không hợp lệ!\"}");
                return;
            }

            String err = DataStore.deleteVoucher(id);
            if (err != null) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", String.format("{\"success\":false,\"message\":%s}", escapeJson(err)));
            } else {
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Xóa mã giảm giá thành công!\"}");
            }
        }
    }

    /**
     * POST /api/admin/promotions/status
     * Bật / Tắt trạng thái mã giảm giá
     */
    static class ApiAdminPromotionStatusHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            Map<String, String> params = parseQueryString(body);

            int id = extractJsonInt(body, "id", 0);
            if (id == 0 && params.containsKey("id")) {
                try { id = Integer.parseInt(params.get("id")); } catch (Exception ignored) {}
            }

            boolean active = true;
            if (body.contains("\"active\":false")) active = false;
            else if (params.containsKey("active")) active = Boolean.parseBoolean(params.get("active"));

            if (id <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Mã giảm giá không hợp lệ!\"}");
                return;
            }

            DataStore.toggleVoucherStatus(id, active);
            String statusMsg = active ? "Đã bật mã giảm giá!" : "Đã tắt mã giảm giá!";
            sendResponse(exchange, 200, "application/json; charset=UTF-8", String.format("{\"success\":true,\"message\":%s}", escapeJson(statusMsg)));
        }
    }

    // =========================================================================
    // API THỐNG KÊ VÀ BÁO CÁO DÀNH CHO ADMIN (UC15 - /api/admin/reports/*)
    // =========================================================================

    /**
     * GET /api/admin/reports?type=...&fromDate=...&toDate=...&search=...
     * Lấy dữ liệu thống kê theo loại báo cáo và khoảng thời gian
     */
    static class ApiAdminReportsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String type = "REVENUE";
            String fromDate = "";
            String toDate = "";
            String search = "";

            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                type = qp.getOrDefault("type", "REVENUE");
                fromDate = qp.getOrDefault("fromDate", "");
                toDate = qp.getOrDefault("toDate", "");
                search = qp.getOrDefault("search", "");
            }

            try {
                DataStore.ReportResult res = DataStore.getReportData(type, fromDate, toDate, search);

                if (res.isEmpty && "Khoảng thời gian không hợp lệ.".equals(res.message)) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Khoảng thời gian không hợp lệ.\"}");
                    return;
                }

                // Build JSON response
                StringBuilder json = new StringBuilder();
                json.append("{");
                json.append("\"success\":true,");
                json.append("\"reportType\":").append(escapeJson(res.reportType)).append(",");
                json.append("\"fromDate\":").append(escapeJson(res.fromDate)).append(",");
                json.append("\"toDate\":").append(escapeJson(res.toDate)).append(",");
                json.append("\"isEmpty\":").append(res.isEmpty).append(",");
                json.append("\"message\":").append(escapeJson(res.message)).append(",");

                // summary
                json.append("\"summary\":{");
                boolean firstS = true;
                for (Map.Entry<String, Object> entry : res.summary.entrySet()) {
                    if (!firstS) json.append(",");
                    firstS = false;
                    json.append("\"").append(entry.getKey()).append("\":");
                    if (entry.getValue() instanceof Number) {
                        json.append(entry.getValue());
                    } else if (entry.getValue() instanceof Boolean) {
                        json.append(entry.getValue());
                    } else {
                        json.append(escapeJson(String.valueOf(entry.getValue())));
                    }
                }
                json.append("},");

                // rows
                json.append("\"rows\":[");
                for (int i = 0; i < res.rows.size(); i++) {
                    if (i > 0) json.append(",");
                    Map<String, Object> row = res.rows.get(i);
                    json.append("{");
                    boolean firstR = true;
                    for (Map.Entry<String, Object> entry : row.entrySet()) {
                        if (!firstR) json.append(",");
                        firstR = false;
                        json.append("\"").append(entry.getKey()).append("\":");
                        if (entry.getValue() instanceof Number) {
                            json.append(entry.getValue());
                        } else if (entry.getValue() instanceof Boolean) {
                            json.append(entry.getValue());
                        } else {
                            json.append(escapeJson(String.valueOf(entry.getValue())));
                        }
                    }
                    json.append("}");
                }
                json.append("],");

                // chartData
                json.append("\"chartData\":{");
                json.append("\"labels\":[");
                @SuppressWarnings("unchecked")
                List<String> labels = (List<String>) res.chartData.get("labels");
                if (labels != null) {
                    for (int i = 0; i < labels.size(); i++) {
                        if (i > 0) json.append(",");
                        json.append(escapeJson(labels.get(i)));
                    }
                }
                json.append("],\"values\":[");
                List<?> values = (List<?>) res.chartData.get("values");
                if (values != null) {
                    for (int i = 0; i < values.size(); i++) {
                        if (i > 0) json.append(",");
                        json.append(values.get(i));
                    }
                }
                json.append("]}");

                json.append("}");

                sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
            } catch (Exception e) {
                sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không thể tải dữ liệu thống kê. Vui lòng thử lại.\"}");
            }
        }
    }

    /**
     * GET /api/admin/reports/export?type=...&fromDate=...&toDate=...
     * Xuất dữ liệu thống kê thành file CSV/Excel UTF-8
     */
    static class ApiAdminReportsExportHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String type = "REVENUE";
            String fromDate = "";
            String toDate = "";
            String search = "";

            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                type = qp.getOrDefault("type", "REVENUE");
                fromDate = qp.getOrDefault("fromDate", "");
                toDate = qp.getOrDefault("toDate", "");
                search = qp.getOrDefault("search", "");
            }

            try {
                DataStore.ReportResult res = DataStore.getReportData(type, fromDate, toDate, search);

                if (res.isEmpty && "Khoảng thời gian không hợp lệ.".equals(res.message)) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Khoảng thời gian không hợp lệ.\"}");
                    return;
                }

                if (res.rows.isEmpty()) {
                    sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không thể tạo file báo cáo.\"}");
                    return;
                }

                StringBuilder csv = new StringBuilder();
                csv.append("\uFEFF"); // UTF-8 BOM

                String filename = "Bao_Cao_" + type + "_" + res.fromDate + "_Den_" + res.toDate + ".csv";

                if ("REVENUE".equalsIgnoreCase(type)) {
                    csv.append("NGÀY,SỐ ĐƠN HÀNG,TIỀN HÀNG,GIẢM GIÁ VOUCHER,PHÍ SHIP,DOANH THU THỰC TẾ\n");
                    for (Map<String, Object> r : res.rows) {
                        csv.append(String.format("%s,%s,%.0f,%.0f,%.0f,%.0f\n",
                                r.get("date"), r.get("orderCount"),
                                (Double)r.get("subtotal"), (Double)r.get("discountAmount"),
                                (Double)r.get("shippingFee"), (Double)r.get("totalAmount")));
                    }
                } else if ("ORDERS".equalsIgnoreCase(type)) {
                    csv.append("MÃ ĐƠN HÀNG,TÀI KHOẢN,NGƯỜI NHẬN,SỐ ĐIỆN THOẠI,THANH TOÁN,TRẠNG THÁI,TIỀN HÀNG,GIẢM GIÁ,TỔNG TIỀN,NGÀY ĐẶT\n");
                    for (Map<String, Object> r : res.rows) {
                        csv.append(String.format("%s,%s,\"%s\",%s,\"%s\",\"%s\",%.0f,%.0f,%.0f,%s\n",
                                r.get("orderCode"), r.get("username"), r.get("recipientName"),
                                r.get("phone"), r.get("paymentMethod"), r.get("orderStatus"),
                                (Double)r.get("subtotal"), (Double)r.get("discountAmount"),
                                (Double)r.get("totalAmount"), r.get("createdAt")));
                    }
                } else if ("PRODUCTS".equalsIgnoreCase(type)) {
                    csv.append("MÃ SÁCH,TÊN SÁCH,DANH MỤC,ĐƠN GIÁ,SỐ LƯỢNG ĐÃ BÁN,DOANH THU,TỒN KHO HIỆN TẠI\n");
                    for (Map<String, Object> r : res.rows) {
                        csv.append(String.format("%s,\"%s\",\"%s\",%.0f,%s,%.0f,%s\n",
                                r.get("bookCode"), r.get("bookTitle"), r.get("category"),
                                (Double)r.get("price"), r.get("totalSold"),
                                (Double)r.get("totalRevenue"), r.get("currentStock")));
                    }
                } else if ("INVENTORY".equalsIgnoreCase(type)) {
                    csv.append("MÃ SÁCH,TÊN SÁCH,TÁC GIẢ,DANH MỤC,ĐƠN GIÁ,TỒN KHO,GIÁ TRỊ TỒN,VỊ TRÍ KHO,TRẠNG THÁI\n");
                    for (Map<String, Object> r : res.rows) {
                        csv.append(String.format("%s,\"%s\",\"%s\",\"%s\",%.0f,%s,%.0f,\"%s\",%s\n",
                                r.get("code"), r.get("title"), r.get("author"), r.get("category"),
                                (Double)r.get("price"), r.get("stock"), (Double)r.get("stockValue"),
                                r.get("warehouseLocation"), r.get("stockStatus")));
                    }
                } else if ("CUSTOMERS".equalsIgnoreCase(type)) {
                    csv.append("TÀI KHOẢN,HỌ VÀ TÊN,EMAIL,SỐ ĐIỆN THOẠI,TRẠNG THÁI,SỐ ĐƠN ĐẶT,TỔNG TIỀN ĐÃ CHI\n");
                    for (Map<String, Object> r : res.rows) {
                        csv.append(String.format("%s,\"%s\",%s,%s,%s,%s,%.0f\n",
                                r.get("username"), r.get("fullName"), r.get("email"),
                                r.get("phone"), r.get("status"), r.get("orderCount"),
                                (Double)r.get("totalSpent")));
                    }
                }

                byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/csv; charset=UTF-8");
                exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + filename + "\"");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            } catch (Exception e) {
                sendResponse(exchange, 500, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Không thể tạo file báo cáo.\"}");
            }
        }
    }

    // =========================================================
    // UC13 - QUẢN LÝ NỘI DUNG CHATBOT AI (HANDLERS)
    // =========================================================

    /**
     * GET /api/admin/chatbot/content
     */
    static class ApiAdminChatbotContentHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            String category = "";
            String search = "";

            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                category = qp.getOrDefault("category", "");
                search = qp.getOrDefault("search", "");
            }

            List<ChatbotContent> items = DataStore.getAllChatbotContents(category, search);

            // Calculate category summary counts
            int total = 0;
            int countBookInfo = 0;
            int countBuyPolicy = 0;
            int countPayPolicy = 0;
            int countShipPolicy = 0;
            int countFaq = 0;

            List<ChatbotContent> allItems = DataStore.getAllChatbotContents("ALL", "");
            total = allItems.size();
            for (ChatbotContent c : allItems) {
                String cat = c.getCategoryType() != null ? c.getCategoryType().toUpperCase() : "";
                switch (cat) {
                    case "THONG_TIN_SACH": countBookInfo++; break;
                    case "CHINH_SACH_MUA_HANG": countBuyPolicy++; break;
                    case "CHINH_SACH_THANH_TOAN": countPayPolicy++; break;
                    case "CHINH_SACH_GIAO_HANG": countShipPolicy++; break;
                    case "CAU_HOI_THUONG_GAP": countFaq++; break;
                }
            }

            StringBuilder json = new StringBuilder("{");
            json.append("\"success\":true,");
            json.append("\"total\":").append(items.size()).append(",");
            json.append("\"summary\":{");
            json.append("\"total\":").append(total).append(",");
            json.append("\"bookInfo\":").append(countBookInfo).append(",");
            json.append("\"buyPolicy\":").append(countBuyPolicy).append(",");
            json.append("\"payPolicy\":").append(countPayPolicy).append(",");
            json.append("\"shipPolicy\":").append(countShipPolicy).append(",");
            json.append("\"faq\":").append(countFaq);
            json.append("},\"items\":[");

            for (int i = 0; i < items.size(); i++) {
                ChatbotContent item = items.get(i);
                if (i > 0) json.append(",");
                json.append(String.format(
                    "{\"id\":%d,\"categoryType\":%s,\"categoryTypeName\":%s,\"title\":%s,\"content\":%s,\"keywords\":%s,\"status\":%s,\"createdAt\":%s,\"updatedAt\":%s}",
                    item.getId(),
                    escapeJson(item.getCategoryType()),
                    escapeJson(item.getCategoryTypeName()),
                    escapeJson(item.getTitle()),
                    escapeJson(item.getContent()),
                    escapeJson(item.getKeywords() != null ? item.getKeywords() : ""),
                    escapeJson(item.getStatus()),
                    escapeJson(item.getCreatedAt() != null ? item.getCreatedAt() : ""),
                    escapeJson(item.getUpdatedAt() != null ? item.getUpdatedAt() : "")
                ));
            }
            json.append("]}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    /**
     * GET /api/admin/chatbot/content/detail?id=X
     */
    static class ApiAdminChatbotDetailHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            int id = 0;
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                try { id = Integer.parseInt(qp.getOrDefault("id", "0")); } catch (Exception ignored) {}
            }

            ChatbotContent item = DataStore.getChatbotContentById(id);
            if (item == null) {
                sendResponse(exchange, 404, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Nội dung Chatbot không tồn tại!\"}");
                return;
            }

            String json = String.format(
                "{\"success\":true,\"item\":{\"id\":%d,\"categoryType\":%s,\"categoryTypeName\":%s,\"title\":%s,\"content\":%s,\"keywords\":%s,\"status\":%s,\"createdAt\":%s,\"updatedAt\":%s}}",
                item.getId(),
                escapeJson(item.getCategoryType()),
                escapeJson(item.getCategoryTypeName()),
                escapeJson(item.getTitle()),
                escapeJson(item.getContent()),
                escapeJson(item.getKeywords() != null ? item.getKeywords() : ""),
                escapeJson(item.getStatus()),
                escapeJson(item.getCreatedAt() != null ? item.getCreatedAt() : ""),
                escapeJson(item.getUpdatedAt() != null ? item.getUpdatedAt() : "")
            );

            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * POST /api/admin/chatbot/content/add
     */
    static class ApiAdminChatbotAddHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            Map<String, String> params = parseFormData(exchange);
            String categoryType = params.getOrDefault("categoryType", "").trim();
            String title = params.getOrDefault("title", "").trim();
            String content = params.getOrDefault("content", "").trim();
            String keywords = params.getOrDefault("keywords", "").trim();
            String status = params.getOrDefault("status", "ACTIVE").trim();

            if (title.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tiêu đề không được để trống.\"}");
                return;
            }

            if (content.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Nội dung không được để trống.\"}");
                return;
            }

            if (categoryType.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Dữ liệu nhập không hợp lệ.\"}");
                return;
            }

            ChatbotContent item = new ChatbotContent(0, categoryType, title, content, keywords, status, null, null);
            String err = DataStore.addChatbotContent(item);
            if (err != null) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", String.format("{\"success\":false,\"message\":%s}", escapeJson(err)));
                return;
            }

            DataStore.reloadChatbotContents();
            sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Cập nhật nội dung Chatbot thành công.\"}");
        }
    }

    /**
     * POST /api/admin/chatbot/content/edit
     */
    static class ApiAdminChatbotEditHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            Map<String, String> params = parseFormData(exchange);
            int id = 0;
            try { id = Integer.parseInt(params.getOrDefault("id", "0")); } catch (Exception ignored) {}

            String categoryType = params.getOrDefault("categoryType", "").trim();
            String title = params.getOrDefault("title", "").trim();
            String content = params.getOrDefault("content", "").trim();
            String keywords = params.getOrDefault("keywords", "").trim();
            String status = params.getOrDefault("status", "ACTIVE").trim();

            if (id <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Dữ liệu nhập không hợp lệ.\"}");
                return;
            }

            if (title.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Tiêu đề không được để trống.\"}");
                return;
            }

            if (content.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Nội dung không được để trống.\"}");
                return;
            }

            if (categoryType.isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Dữ liệu nhập không hợp lệ.\"}");
                return;
            }

            ChatbotContent item = new ChatbotContent(id, categoryType, title, content, keywords, status, null, null);
            String err = DataStore.updateChatbotContent(item);
            if (err != null) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", String.format("{\"success\":false,\"message\":%s}", escapeJson(err)));
                return;
            }

            DataStore.reloadChatbotContents();
            sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Cập nhật nội dung Chatbot thành công.\"}");
        }
    }

    /**
     * POST /api/admin/chatbot/content/delete
     */
    static class ApiAdminChatbotDeleteHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "text/plain", "Method Not Allowed");
                return;
            }

            Map<String, String> params = parseFormData(exchange);
            int id = 0;
            try { id = Integer.parseInt(params.getOrDefault("id", "0")); } catch (Exception ignored) {}

            if (id <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Dữ liệu nhập không hợp lệ.\"}");
                return;
            }

            boolean ok = DataStore.deleteChatbotContent(id);
            if (!ok) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Nội dung Chatbot không tồn tại hoặc đã bị xóa!\"}");
                return;
            }

            DataStore.reloadChatbotContents();
            sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Cập nhật nội dung Chatbot thành công.\"}");
        }
    }

    /**
     * POST /api/admin/chatbot/content/sync
     */
    static class ApiAdminChatbotSyncHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            DataStore.reloadChatbotContents();
            sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Cập nhật nội dung Chatbot thành công.\"}");
        }
    }



    // =========================================================================
    // API THÔNG BÁO ADMIN & TIẾP NHẬN LIÊN HỆ
    // =========================================================================

    /**
     * GET /api/admin/notifications?limit=20
     */
    static class ApiAdminNotificationsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            int limit = 20;
            String query = exchange.getRequestURI().getQuery();
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                try {
                    limit = Integer.parseInt(qp.getOrDefault("limit", "20"));
                } catch (Exception ignored) {}
            }

            List<com.bookstore.model.AdminNotification> list = DataStore.getAdminNotifications(user.getUsername(), limit);
            int unreadCount = DataStore.getUnreadAdminNotificationCount(user.getUsername());

            StringBuilder json = new StringBuilder();
            json.append("{\"success\":true,\"unreadCount\":").append(unreadCount).append(",\"notifications\":[");
            for (int i = 0; i < list.size(); i++) {
                com.bookstore.model.AdminNotification n = list.get(i);
                if (i > 0) json.append(",");
                json.append("{")
                    .append("\"id\":").append(n.getId()).append(",")
                    .append("\"title\":").append(escapeJson(n.getTitle())).append(",")
                    .append("\"message\":").append(escapeJson(n.getMessage())).append(",")
                    .append("\"type\":").append(escapeJson(n.getType())).append(",")
                    .append("\"referenceId\":").append(escapeJson(n.getReferenceId() != null ? n.getReferenceId() : "")).append(",")
                    .append("\"link\":").append(escapeJson(n.getLink() != null ? n.getLink() : "")).append(",")
                    .append("\"isRead\":").append(n.isRead()).append(",")
                    .append("\"createdAt\":").append(escapeJson(n.getCreatedAt()))
                    .append("}");
            }
            json.append("]}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", json.toString());
        }
    }

    /**
     * GET /api/admin/notifications/unread-count
     */
    static class ApiAdminNotificationsUnreadCountHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            int unreadCount = DataStore.getUnreadAdminNotificationCount(user.getUsername());
            sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"unreadCount\":" + unreadCount + "}");
        }
    }

    /**
     * POST /api/admin/notifications/mark-read
     */
    static class ApiAdminNotificationMarkReadHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            String body = readRequestBody(exchange);
            int id = extractJsonInt(body, "id", 0);
            if (id <= 0) {
                Map<String, String> form = parseFormData(exchange);
                try { id = Integer.parseInt(form.getOrDefault("id", "0")); } catch (Exception ignored) {}
            }

            boolean ok = DataStore.markAdminNotificationAsRead(id, user.getUsername());
            int unreadCount = DataStore.getUnreadAdminNotificationCount(user.getUsername());
            sendResponse(exchange, 200, "application/json; charset=UTF-8", 
                "{\"success\":" + ok + ",\"unreadCount\":" + unreadCount + "}");
        }
    }

    /**
     * POST /api/admin/notifications/mark-all-read
     */
    static class ApiAdminNotificationMarkAllReadHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
                sendResponse(exchange, 403, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Bạn không có quyền truy cập chức năng này!\"}");
                return;
            }

            boolean ok = DataStore.markAllAdminNotificationsAsRead(user.getUsername());
            sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":" + ok + ",\"unreadCount\":0}");
        }
    }

    /**
     * POST /api/contact/submit
     * Tiếp nhận liên hệ từ khách hàng và tự động tạo thông báo gửi Admin
     */
    static class ApiContactSubmitHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }

            String name = "";
            String email = "";
            String phone = "";
            String message = "";

            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            if (contentType != null && contentType.contains("application/json")) {
                String body = readRequestBody(exchange);
                name = extractJsonString(body, "name");
                email = extractJsonString(body, "email");
                phone = extractJsonString(body, "phone");
                message = extractJsonString(body, "message");
            } else {
                Map<String, String> form = parseFormData(exchange);
                name = form.getOrDefault("name", "");
                email = form.getOrDefault("email", "");
                phone = form.getOrDefault("phone", "");
                message = form.getOrDefault("message", "");
            }

            if (name == null || name.trim().isEmpty() || message == null || message.trim().isEmpty()) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Vui lòng điền đầy đủ họ tên và nội dung liên hệ!\"}");
                return;
            }

            // Ghi nhận thông báo Admin
            String title = "Liên hệ mới từ " + name.trim();
            String snippet = message.trim();
            if (snippet.length() > 60) snippet = snippet.substring(0, 57) + "...";
            String notifyMsg = name.trim() + " (" + (email != null ? email : "") + " " + (phone != null ? phone : "") + ") vừa gửi tin nhắn: \"" + snippet + "\".";
            DataStore.createAdminNotification(title, notifyMsg, "CONTACT_NEW", email != null ? email : name, "/admin/customers");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"message\":\"Cảm ơn bạn! Bookora đã nhận được tin nhắn và sẽ phản hồi sớm nhất.\"}");
        }
    }

    // =========================================================================
    // HELPER METHODS CHO PARSE JSON VÀ ORDER REQUEST
    // =========================================================================

    static class OrderItemReq {
        int bookId;
        int quantity;
        OrderItemReq(int bookId, int quantity) {
            this.bookId = bookId;
            this.quantity = quantity;
        }
    }

    private static String readRequestBody(HttpExchange exchange) throws IOException {
        InputStream is = exchange.getRequestBody();
        return new String(is.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static String decodeJsonUnicode(String str) {
        if (str == null || !str.contains("\\u")) return str;
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < str.length()) {
            char c = str.charAt(i);
            if (c == '\\' && i + 5 < str.length() && str.charAt(i + 1) == 'u') {
                try {
                    int code = Integer.parseInt(str.substring(i + 2, i + 6), 16);
                    sb.append((char) code);
                    i += 6;
                    continue;
                } catch (Exception ignored) {}
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static String extractJsonString(String json, String key) {
        if (json == null) return null;
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"");
        Matcher m = p.matcher(json);
        if (m.find()) return decodeJsonUnicode(m.group(1));
        // Fallback for form-data style
        if (json.contains(key + "=")) {
            Map<String, String> qp = parseQueryString(json);
            return decodeJsonUnicode(qp.get(key));
        }
        return null;
    }

    private static int extractJsonInt(String json, String key, int def) {
        if (json == null) return def;
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"?(\\d+)\"?");
        Matcher m = p.matcher(json);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (Exception ignored) {}
        }
        if (json.contains(key + "=")) {
            Map<String, String> qp = parseQueryString(json);
            if (qp.containsKey(key)) {
                try { return Integer.parseInt(qp.get(key)); } catch (Exception ignored) {}
            }
        }
        return def;
    }

    private static double extractJsonDouble(String json, String key, double def) {
        if (json == null) return def;
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"?([0-9]+(?:\\.[0-9]+)?)\"?");
        Matcher m = p.matcher(json);
        if (m.find()) {
            try { return Double.parseDouble(m.group(1)); } catch (Exception ignored) {}
        }
        if (json.contains(key + "=")) {
            Map<String, String> qp = parseQueryString(json);
            if (qp.containsKey(key)) {
                try { return Double.parseDouble(qp.get(key)); } catch (Exception ignored) {}
            }
        }
        return def;
    }

    private static boolean extractJsonBoolean(String json, String key, boolean def) {
        if (json == null) return def;
        Pattern p = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(true|false)");
        Matcher m = p.matcher(json);
        if (m.find()) return Boolean.parseBoolean(m.group(1));
        return def;
    }

    private static List<OrderItemReq> extractOrderItems(String json) {
        List<OrderItemReq> list = new ArrayList<>();
        if (json == null || json.isEmpty()) return list;

        Pattern p1 = Pattern.compile("\\{[^{}]*?\"(?:bookId|id)\"\\s*:\\s*(\\d+)[^{}]*?\"quantity\"\\s*:\\s*(\\d+)[^{}]*?\\}");
        Matcher m1 = p1.matcher(json);
        while (m1.find()) {
            try {
                int bookId = Integer.parseInt(m1.group(1));
                int qty = Integer.parseInt(m1.group(2));
                if (qty > 0) list.add(new OrderItemReq(bookId, qty));
            } catch (Exception ignored) {}
        }

        if (list.isEmpty()) {
            Pattern p2 = Pattern.compile("\\{[^{}]*?\"quantity\"\\s*:\\s*(\\d+)[^{}]*?\"(?:bookId|id)\"\\s*:\\s*(\\d+)[^{}]*?\\}");
            Matcher m2 = p2.matcher(json);
            while (m2.find()) {
                try {
                    int qty = Integer.parseInt(m2.group(1));
                    int bookId = Integer.parseInt(m2.group(2));
                    if (qty > 0) list.add(new OrderItemReq(bookId, qty));
                } catch (Exception ignored) {}
            }
        }
        return list;
    }

    /**
     * Xử lý hiển thị trang Giới thiệu (/about)
     */
    static class AboutHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            String html = renderContentPage("about.html", user);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    /**
     * Xử lý hiển thị trang Liên hệ (/contact)
     */
    static class ContactHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            String html = renderContentPage("contact.html", user);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    /**
     * Xử lý hiển thị trang Khuyến mãi (/promotions)
     */
    static class PromotionsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            String html = renderContentPage("promotions.html", user);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    /**
     * Xử lý hiển thị trang Danh Mục Sách riêng biệt (/category) theo layout ảnh mẫu 2
     */
    static class CategoryHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/category/css/") || path.startsWith("/category/js/") || path.startsWith("/category/images/")) {
                new StaticFileHandler().handle(exchange);
                return;
            }

            String query = exchange.getRequestURI().getQuery();
            List<String> categories = new ArrayList<>();
            List<String> authors = new ArrayList<>();
            List<String> publishers = new ArrayList<>();
            Double minPrice = null;
            Double maxPrice = null;
            String sort = "newest";

            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                Map<String, List<String>> qpMulti = parseQueryStringMulti(query);

                if (qpMulti.containsKey("categories")) {
                    for (String val : qpMulti.get("categories")) {
                        for (String c : val.split(",")) {
                            if (!c.trim().isEmpty() && !categories.contains(c.trim())) categories.add(c.trim());
                        }
                    }
                }
                if (qpMulti.containsKey("category")) {
                    for (String val : qpMulti.get("category")) {
                        for (String c : val.split(",")) {
                            if (!c.trim().isEmpty() && !categories.contains(c.trim())) categories.add(c.trim());
                        }
                    }
                }
                if (qp.containsKey("name") && !qp.get("name").trim().isEmpty()) {
                    String n = qp.get("name").trim();
                    if (!categories.contains(n)) categories.add(n);
                }

                if (qpMulti.containsKey("authors")) {
                    for (String val : qpMulti.get("authors")) {
                        for (String a : val.split(",")) {
                            if (!a.trim().isEmpty() && !authors.contains(a.trim())) authors.add(a.trim());
                        }
                    }
                }
                if (qpMulti.containsKey("author")) {
                    for (String val : qpMulti.get("author")) {
                        for (String a : val.split(",")) {
                            if (!a.trim().isEmpty() && !authors.contains(a.trim())) authors.add(a.trim());
                        }
                    }
                }

                if (qpMulti.containsKey("publishers")) {
                    for (String val : qpMulti.get("publishers")) {
                        for (String p : val.split(",")) {
                            if (!p.trim().isEmpty() && !publishers.contains(p.trim())) publishers.add(p.trim());
                        }
                    }
                }
                if (qpMulti.containsKey("publisher")) {
                    for (String val : qpMulti.get("publisher")) {
                        for (String p : val.split(",")) {
                            if (!p.trim().isEmpty() && !publishers.contains(p.trim())) publishers.add(p.trim());
                        }
                    }
                }

                if (qp.containsKey("minPrice")) {
                    try { minPrice = Double.parseDouble(qp.get("minPrice")); } catch (NumberFormatException ignored) {}
                }
                if (qp.containsKey("maxPrice")) {
                    try { maxPrice = Double.parseDouble(qp.get("maxPrice")); } catch (NumberFormatException ignored) {}
                }
                if (qp.containsKey("sort") && !qp.get("sort").trim().isEmpty()) {
                    sort = qp.get("sort").trim();
                }
            }

            User user = getAuthenticatedUser(exchange);
            String html = renderCategoryPage(user, categories, authors, publishers, minPrice, maxPrice, sort);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    /**
     * Xử lý hiển thị trang Chi tiết sách (/book)
     */
    static class BookDetailHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/book/css/") || path.startsWith("/book/js/") || path.startsWith("/book/images/")) {
                new StaticFileHandler().handle(exchange);
                return;
            }

            int bookId = 25; // Mặc định hiển thị sách Tháo Dây Oan Trái
            String query = exchange.getRequestURI().getQuery();
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                if (qp.containsKey("id")) {
                    try {
                        bookId = Integer.parseInt(qp.get("id").trim());
                    } catch (NumberFormatException ignored) {}
                }
            }

            User user = getAuthenticatedUser(exchange);
            String html = renderBookDetailPage(user, bookId);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    /**
     * API trả về danh sách sách dưới dạng JSON (hỗ trợ tìm kiếm & bộ lọc đa tiêu chí)
     */
    static class ApiBooksHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String query = exchange.getRequestURI().getQuery();
            String keyword = "";
            List<String> categories = new ArrayList<>();
            List<String> authors = new ArrayList<>();
            List<String> publishers = new ArrayList<>();
            String stockStatus = "all";
            Double minPrice = null;
            Double maxPrice = null;
            String sort = "newest";

            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                Map<String, List<String>> qpMulti = parseQueryStringMulti(query);

                if (qp.containsKey("q")) keyword = qp.get("q");

                if (qpMulti.containsKey("categories")) {
                    for (String val : qpMulti.get("categories")) {
                        for (String c : val.split(",")) {
                            if (!c.trim().isEmpty() && !categories.contains(c.trim())) categories.add(c.trim());
                        }
                    }
                }
                if (qpMulti.containsKey("category")) {
                    for (String val : qpMulti.get("category")) {
                        for (String c : val.split(",")) {
                            if (!c.trim().isEmpty() && !categories.contains(c.trim())) categories.add(c.trim());
                        }
                    }
                }

                if (qpMulti.containsKey("authors")) {
                    for (String val : qpMulti.get("authors")) {
                        for (String a : val.split(",")) {
                            if (!a.trim().isEmpty() && !authors.contains(a.trim())) authors.add(a.trim());
                        }
                    }
                }
                if (qpMulti.containsKey("author")) {
                    for (String val : qpMulti.get("author")) {
                        for (String a : val.split(",")) {
                            if (!a.trim().isEmpty() && !authors.contains(a.trim())) authors.add(a.trim());
                        }
                    }
                }

                if (qpMulti.containsKey("publishers")) {
                    for (String val : qpMulti.get("publishers")) {
                        for (String p : val.split(",")) {
                            if (!p.trim().isEmpty() && !publishers.contains(p.trim())) publishers.add(p.trim());
                        }
                    }
                }
                if (qpMulti.containsKey("publisher")) {
                    for (String val : qpMulti.get("publisher")) {
                        for (String p : val.split(",")) {
                            if (!p.trim().isEmpty() && !publishers.contains(p.trim())) publishers.add(p.trim());
                        }
                    }
                }

                if (qp.containsKey("stockStatus")) stockStatus = qp.get("stockStatus");
                if (qp.containsKey("minPrice")) {
                    try { minPrice = Double.parseDouble(qp.get("minPrice")); } catch (NumberFormatException ignored) {}
                }
                if (qp.containsKey("maxPrice")) {
                    try { maxPrice = Double.parseDouble(qp.get("maxPrice")); } catch (NumberFormatException ignored) {}
                }
                if (qp.containsKey("sort")) sort = qp.get("sort");
            }

            List<Book> books;
            if (query != null && parseQueryString(query).containsKey("id")) {
                int bid = 0;
                try { bid = Integer.parseInt(parseQueryString(query).get("id")); } catch (Exception ignored) {}
                Book single = DataStore.getBookById(bid);
                books = (single != null) ? Collections.singletonList(single) : Collections.emptyList();
            } else {
                books = DataStore.searchBooksMulti(keyword, categories, authors, publishers, minPrice, maxPrice, stockStatus);
            }

            if ("bestseller".equalsIgnoreCase(sort)) {
                books.sort((a, b) -> Boolean.compare(b.isBestSeller(), a.isBestSeller()));
            } else if ("price_asc".equalsIgnoreCase(sort)) {
                books.sort(Comparator.comparingDouble(Book::getPrice));
            } else if ("price_desc".equalsIgnoreCase(sort)) {
                books.sort((a, b) -> Double.compare(b.getPrice(), a.getPrice()));
            } else if ("rating".equalsIgnoreCase(sort)) {
                books.sort((a, b) -> Double.compare(b.getRating(), a.getRating()));
            } else {
                books.sort((a, b) -> Integer.compare(b.getId(), a.getId()));
            }

            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < books.size(); i++) {
                Book b = books.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format(
                        "{\"id\":%d,\"code\":%s,\"title\":%s,\"author\":%s,\"publisher\":%s,\"price\":%.0f,\"originalPrice\":%.0f,\"formattedPrice\":%s,\"formattedOriginalPrice\":%s,\"discountPercent\":%d,\"category\":%s,\"stock\":%d,\"stockStatus\":%s,\"isOutOfStock\":%b,\"rating\":%.1f,\"reviewCount\":%d,\"image\":%s,\"description\":%s,\"promotion\":%s,\"isBestSeller\":%b}",
                        b.getId(),
                        escapeJson(b.getCode()),
                        escapeJson(b.getTitle()),
                        escapeJson(b.getAuthor()),
                        escapeJson(b.getPublisher()),
                        b.getPrice(),
                        b.getOriginalPrice(),
                        escapeJson(b.getFormattedPrice()),
                        escapeJson(b.getFormattedOriginalPrice()),
                        b.getDiscountPercent(),
                        escapeJson(b.getCategory()),
                        b.getStock(),
                        escapeJson(b.getStockStatusText()),
                        b.isOutOfStock(),
                        b.getRating(),
                        b.getReviewCount(),
                        escapeJson(b.getImage()),
                        escapeJson(b.getDescription()),
                        escapeJson(b.getPromotion()),
                        b.isBestSeller()
                ));
            }
            sb.append("]");
            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }
    }

    /**
     * API gợi ý tìm kiếm tức thì theo Use Case Luồng cơ bản (1):
     * Gợi ý từ SACH, DANH_MUC, TAC_GIA và thông tin khuyến mãi KHUYEN_MAI
     */
    static class ApiSuggestionsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String query = exchange.getRequestURI().getQuery();
            String keyword = "";
            if (query != null) {
                Map<String, String> qp = parseQueryString(query);
                if (qp.containsKey("q")) keyword = qp.get("q");
            }

            DataStore.SearchSuggestionResult res = DataStore.getSearchSuggestions(keyword);

            StringBuilder sb = new StringBuilder("{");
            sb.append("\"totalMatches\":").append(res.getTotalMatches()).append(",");
            // 1. Books
            sb.append("\"books\":[");
            for (int i = 0; i < res.getBooks().size(); i++) {
                Book b = res.getBooks().get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format(
                        "{\"id\":%d,\"code\":%s,\"title\":%s,\"author\":%s,\"publisher\":%s,\"price\":%.0f,\"formattedPrice\":%s,\"originalPrice\":%.0f,\"formattedOriginalPrice\":%s,\"category\":%s,\"stock\":%d,\"stockStatus\":%s,\"isOutOfStock\":%b,\"image\":%s,\"promotion\":%s}",
                        b.getId(),
                        escapeJson(b.getCode()),
                        escapeJson(b.getTitle()),
                        escapeJson(b.getAuthor()),
                        escapeJson(b.getPublisher()),
                        b.getPrice(),
                        escapeJson(b.getFormattedPrice()),
                        b.getOriginalPrice(),
                        escapeJson(b.getFormattedOriginalPrice()),
                        escapeJson(b.getCategory()),
                        b.getStock(),
                        escapeJson(b.getStockStatusText()),
                        b.isOutOfStock(),
                        escapeJson(b.getImage()),
                        escapeJson(b.getPromotion())
                ));
            }
            sb.append("],");

            // 2. Categories
            sb.append("\"categories\":[");
            for (int i = 0; i < res.getCategories().size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(escapeJson(res.getCategories().get(i)));
            }
            sb.append("],");

            // 3. Authors
            sb.append("\"authors\":[");
            for (int i = 0; i < res.getAuthors().size(); i++) {
                if (i > 0) sb.append(",");
                sb.append(escapeJson(res.getAuthors().get(i)));
            }
            sb.append("],");

            // 4. Promotions
            sb.append("\"promotions\":[");
            for (int i = 0; i < res.getPromotions().size(); i++) {
                DataStore.PromotionItem p = res.getPromotions().get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format(
                        "{\"code\":%s,\"title\":%s,\"category\":%s,\"description\":%s}",
                        escapeJson(p.getCode()),
                        escapeJson(p.getTitle()),
                        escapeJson(p.getApplicableCategory()),
                        escapeJson(p.getDescription())
                ));
            }
            sb.append("]}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }
    }

    static class AIResult {
        enum Status { SUCCESS, SERVICE_ERROR, INSUFFICIENT_DATA }
        Status status;
        String content;
        String errorMessage;

        AIResult(Status status, String content, String errorMessage) {
            this.status = status;
            this.content = content;
            this.errorMessage = errorMessage;
        }

        static AIResult success(String content) {
            return new AIResult(Status.SUCCESS, content, null);
        }

        static AIResult error(String errorMsg) {
            return new AIResult(Status.SERVICE_ERROR, null, errorMsg);
        }

        static AIResult insufficientData(String reason) {
            return new AIResult(Status.INSUFFICIENT_DATA, null, reason);
        }
    }

    private static AIResult callGeminiAPI(String userMsg, String kbContext, List<DataStore.ChatbotMessageDTO> history) {
        String apiKey = System.getenv("GEMINI_API_KEY");
        if (apiKey == null || apiKey.trim().isEmpty()) apiKey = System.getProperty("GEMINI_API_KEY", "");
        if (apiKey == null || apiKey.trim().isEmpty()) apiKey = System.getProperty("gemini.api.key", "");
        if (apiKey == null || apiKey.trim().isEmpty()) {
            try {
                Path keyFile = AppConfig.getConfigPath("gemini.key");
                if (Files.exists(keyFile)) apiKey = new String(Files.readAllBytes(keyFile), StandardCharsets.UTF_8).trim();
            } catch (Exception ignored) { }
        }

        if (apiKey == null || apiKey.trim().isEmpty()) {
            System.err.println("⚠️ Không tìm thấy GEMINI_API_KEY trong môi trường hoặc file gemini.key!");
            return AIResult.error("Missing API Key");
        }

        StringBuilder historyContext = new StringBuilder();
        if (history != null && !history.isEmpty()) {
            historyContext.append("\n--- LỊCH SỬ HỘI THOẠI TRONG PHIÊN GẦN NHẤT ---\n");
            int startIdx = Math.max(0, history.size() - 6);
            for (int i = startIdx; i < history.size(); i++) {
                DataStore.ChatbotMessageDTO m = history.get(i);
                historyContext.append(m.getSender().equalsIgnoreCase("CHATBOT") ? "Chatbot: " : "Khách hàng: ")
                        .append(m.getContent()).append("\n");
            }
        }

        String systemPrompt = "Bạn là Trợ lý AI tư vấn sách thông minh của Nhà sách Bookora.\n"
                + "Nhiệm vụ: Trả lời thân thiện, đúng trọng tâm và gợi ý các cuốn sách phù hợp từ dữ liệu sách thực tế của Bookora.\n\n"
                + "QUY TẮC BẮT BUỘC:\n"
                + "1. Chỉ đề xuất và tư vấn các cuốn sách có thật trong danh sách dữ liệu thực tế bên dưới. Tuyệt đối KHÔNG tự bịa sách, tác giả, giá bán hoặc tình trạng tồn kho.\n"
                + "2. Trả lời bằng tiếng Việt tự nhiên, ngắn gọn, súc tích (khoảng 2-4 câu hoặc 2-3 gạch đầu dòng rõ ràng).\n"
                + "3. Sử dụng định dạng Markdown: in đậm tên sách và từ khóa quan trọng (**Tên Sách**).\n"
                + "4. Hiểu ngữ cảnh dựa vào lịch sử trò chuyện gần nhất (ví dụ nếu khách hỏi 'sách của Nguyễn Nhật Ánh' rồi hỏi tiếp 'có cuốn nào dưới 100k', hiểu rằng đang tìm sách Nguyễn Nhật Ánh dưới 100k).\n"
                + "5. Nếu câu hỏi không liên quan đến sách hoặc không có đủ dữ liệu đáng tin cậy để trả lời, hãy trả về chính xác câu: 'INSUFFICIENT_DATA'.\n\n"
                + "DỮ LIỆU SÁCH VÀ CHÍNH SÁCH BOOKORA:\n"
                + kbContext + "\n"
                + historyContext.toString() + "\n"
                + "Câu hỏi hiện tại của khách hàng: " + userMsg;

        String payload = "{\"contents\":[{\"parts\":[{\"text\":" + escapeJson(systemPrompt) + "}]}],\"generationConfig\":{\"temperature\":0.4,\"maxOutputTokens\":800}}";

        String[] models = {"gemini-3.5-flash-lite", "gemini-3.5-flash"};
        for (String model : models) {
            try {
                String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent?key=" + apiKey.trim();
                URL url = new URL(endpoint);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(12000);
                conn.setDoOutput(true);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload.getBytes(StandardCharsets.UTF_8));
                }

                int respCode = conn.getResponseCode();
                if (respCode == 200) {
                    try (InputStream is = conn.getInputStream();
                         BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) sb.append(line);

                        String resJson = sb.toString();
                        int textKey = resJson.indexOf("\"text\":");
                        if (textKey != -1) {
                            int start = resJson.indexOf("\"", textKey + 7);
                            if (start != -1) {
                                start += 1;
                                StringBuilder ansSb = new StringBuilder();
                                boolean escaped = false;
                                for (int i = start; i < resJson.length(); i++) {
                                    char c = resJson.charAt(i);
                                    if (escaped) {
                                        if (c == 'n') ansSb.append('\n');
                                        else if (c == 'r') ansSb.append('\r');
                                        else if (c == 't') ansSb.append('\t');
                                        else if (c == '\"') ansSb.append('\"');
                                        else if (c == '\\') ansSb.append('\\');
                                        else ansSb.append(c);
                                        escaped = false;
                                    } else if (c == '\\') {
                                        escaped = true;
                                    } else if (c == '"') {
                                        break;
                                    } else {
                                        ansSb.append(c);
                                    }
                                }
                                String ans = ansSb.toString().trim();
                                if (ans.equalsIgnoreCase("INSUFFICIENT_DATA") || ans.contains("INSUFFICIENT_DATA")) {
                                    return AIResult.insufficientData("Model reported insufficient data");
                                }
                                if (!ans.isEmpty()) {
                                    return AIResult.success(ans);
                                }
                            }
                        }
                    }
                } else {
                    try (InputStream err = conn.getErrorStream();
                         BufferedReader reader = new BufferedReader(new InputStreamReader(err, StandardCharsets.UTF_8))) {
                        StringBuilder errSb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) errSb.append(line);
                        System.err.println("⚠️ Gemini API Error [Model " + model + ", Code " + respCode + "]: " + errSb.toString());
                    }
                }
            } catch (Exception e) {
                System.err.println("⚠️ Call Gemini API model " + model + " failed: " + e.getMessage());
            }
        }
        return AIResult.error("All AI model attempts failed or timed out");
    }

    /**
     * API Quản lý phiên hội thoại Chatbot: GET /api/chatbot/session
     * Hỗ trợ cả khách vãng lai (guest) và khách hàng đã đăng nhập.
     */
    static class ApiChatbotSessionHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            Integer userId = (user != null) ? DataStore.findUserIdByUsername(user.getUsername()) : null;

            Map<String, String> params = parseQueryString(exchange.getRequestURI().getQuery());
            String sessionCode = params.getOrDefault("sessionCode", "").trim();
            String guestId = params.getOrDefault("guestId", "").trim();

            DataStore.ChatbotSessionDTO session = DataStore.getOrCreateChatbotSession(userId, sessionCode, guestId);

            StringBuilder sb = new StringBuilder("{");
            sb.append("\"success\":true,");
            sb.append("\"sessionId\":").append(session.getId()).append(",");
            sb.append("\"conversationId\":").append(session.getId()).append(",");
            sb.append("\"sessionCode\":").append(escapeJson(session.getSessionCode())).append(",");
            sb.append("\"guestId\":").append(escapeJson(session.getGuestId())).append(",");
            sb.append("\"isLoggedIn\":").append(user != null).append(",");
            sb.append("\"username\":").append(escapeJson(user != null ? user.getUsername() : "")).append(",");
            sb.append("\"startTime\":").append(escapeJson(session.getStartTime())).append(",");
            sb.append("\"status\":").append(escapeJson(session.getStatus())).append(",");
            sb.append("\"messages\":[");

            List<DataStore.ChatbotMessageDTO> msgs = session.getMessages();
            for (int i = 0; i < msgs.size(); i++) {
                DataStore.ChatbotMessageDTO m = msgs.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format(
                        "{\"id\":%d,\"conversationId\":%d,\"sender\":%s,\"content\":%s,\"time\":%s}",
                        m.getId(),
                        m.getConversationId(),
                        escapeJson(m.getSender()),
                        escapeJson(m.getContent()),
                        escapeJson(m.getTime())
                ));
            }
            sb.append("]}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }
    }

    /**
     * API Chatbot AI tiếp nhận và xử lý câu hỏi: POST/GET /api/chatbot
     */
    static class ApiChatbotHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String message = "";
            String sessionCode = "";
            String guestId = "";

            if ("POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                String body = readRequestBody(exchange);
                if (body != null && body.trim().startsWith("{")) {
                    message = extractJsonString(body, "message");
                    if (message == null) message = extractJsonString(body, "msg");
                    sessionCode = extractJsonString(body, "sessionCode");
                    guestId = extractJsonString(body, "guestId");
                } else {
                    Map<String, String> params = parseQueryString(body);
                    message = params.getOrDefault("message", params.getOrDefault("msg", "")).trim();
                    sessionCode = params.getOrDefault("sessionCode", "").trim();
                    guestId = params.getOrDefault("guestId", "").trim();
                }
            } else {
                String query = exchange.getRequestURI().getQuery();
                if (query != null) {
                    Map<String, String> qp = parseQueryString(query);
                    message = qp.getOrDefault("message", qp.getOrDefault("msg", "")).trim();
                    sessionCode = qp.getOrDefault("sessionCode", "").trim();
                    guestId = qp.getOrDefault("guestId", "").trim();
                }
            }

            // TRƯỜNG HỢP 1: Người dùng gửi câu hỏi trống hoặc không hợp lệ
            if (message == null || message.trim().isEmpty() || !message.trim().matches(".*[a-zA-Z0-9\\p{L}].*")) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8",
                        "{\"success\":false,\"errorType\":\"INVALID_INPUT\",\"reply\":\"Vui lòng nhập câu hỏi hợp lệ\",\"message\":\"Vui lòng nhập câu hỏi hợp lệ\",\"books\":[]}");
                return;
            }

            User user = getAuthenticatedUser(exchange);
            Integer userId = (user != null) ? DataStore.findUserIdByUsername(user.getUsername()) : null;

            // Xác định hoặc khởi tạo phiên hội thoại
            DataStore.ChatbotSessionDTO session = DataStore.getOrCreateChatbotSession(userId, sessionCode, guestId);
            int convId = session.getId();

            // Lưu tin nhắn câu hỏi của người dùng vào CHATBOT_TIN_NHAN
            DataStore.saveChatbotMessage(convId, userId, "KHACH_HANG", message.trim());

            // Tải lịch sử tin nhắn của phiên để AI hiểu ngữ cảnh (context-aware)
            List<DataStore.ChatbotMessageDTO> history = DataStore.getChatbotMessages(convId);

            String lowerMsg = message.trim().toLowerCase();

            // HỖ TRỢ KIỂM THỬ TRƯỜNG HỢP 3 & 4 THEO CÂU LỆNH TEST
            if (lowerMsg.contains("test trường hợp 3") || lowerMsg.contains("test th3") || lowerMsg.contains("test lỗi ai") || lowerMsg.contains("giả lập lỗi ai")) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8",
                        String.format("{\"success\":false,\"errorType\":\"AI_SERVICE_ERROR\",\"sessionCode\":%s,\"reply\":\"Trợ lý AI đang bận, vui lòng thử lại sau\",\"books\":[]}",
                                escapeJson(session.getSessionCode())
                        )
                );
                return;
            }

            if (lowerMsg.contains("test trường hợp 4") || lowerMsg.contains("test th4") || lowerMsg.contains("test không đủ dữ liệu") || lowerMsg.contains("test thieu du lieu")) {
                String fallbackMsg = "Xin lỗi, hiện tại tôi chưa thể trả lời câu hỏi này. Bạn vui lòng diễn đạt lại nội dung hoặc cung cấp thêm thông tin để tôi hỗ trợ tốt hơn nhé!";
                DataStore.saveChatbotMessage(convId, userId, "CHATBOT", fallbackMsg);
                sendResponse(exchange, 200, "application/json; charset=UTF-8",
                        String.format("{\"success\":true,\"sessionCode\":%s,\"reply\":%s,\"books\":[]}",
                                escapeJson(session.getSessionCode()),
                                escapeJson(fallbackMsg)
                        )
                );
                return;
            }

            // Phân tích ý định & bối cảnh câu hỏi
            String contextAuthor = null;
            String contextCategory = null;
            if (history.size() >= 2) {
                for (int i = history.size() - 2; i >= 0; i--) {
                    DataStore.ChatbotMessageDTO prev = history.get(i);
                    if ("KHACH_HANG".equalsIgnoreCase(prev.getSender())) {
                        String prevLow = prev.getContent().toLowerCase();
                        if (contextAuthor == null) {
                            for (String a : DataStore.getAuthors()) {
                                if (a.equalsIgnoreCase("Tất cả")) continue;
                                if (prevLow.contains(a.toLowerCase())) {
                                    contextAuthor = a;
                                    break;
                                }
                            }
                        }
                        if (contextCategory == null) {
                            for (String c : DataStore.getCategories()) {
                                if (c.equalsIgnoreCase("Tất cả")) continue;
                                if (prevLow.contains(c.toLowerCase())) {
                                    contextCategory = c;
                                    break;
                                }
                            }
                        }
                        if (contextAuthor != null || contextCategory != null) break;
                    }
                }
            }

            String detectedAuthor = null;
            for (String a : DataStore.getAuthors()) {
                if (a.equalsIgnoreCase("Tất cả")) continue;
                if (lowerMsg.contains(a.toLowerCase())) {
                    detectedAuthor = a;
                    break;
                }
            }

            String detectedCategory = null;
            for (String c : DataStore.getCategories()) {
                if (c.equalsIgnoreCase("Tất cả")) continue;
                if (lowerMsg.contains(c.toLowerCase())) {
                    detectedCategory = c;
                    break;
                }
            }

            // Phát hiện ý định tìm sách bán chạy (Bestseller)
            boolean isBestsellerIntent = lowerMsg.contains("bán chạy") || lowerMsg.contains("bestseller")
                    || lowerMsg.contains("hot") || lowerMsg.contains("mua nhiều") || lowerMsg.contains("nhiều người mua");

            // Phân tích mức giá
            Double maxPrice = null;
            Double minPrice = null;
            if (lowerMsg.contains("dưới 50k") || lowerMsg.contains("dưới 50.000") || lowerMsg.contains("dưới 50 nghìn") || lowerMsg.contains("dưới 50 ngàn") || lowerMsg.contains("< 50k") || lowerMsg.contains("< 50.000")) {
                maxPrice = 50000.0;
            } else if (lowerMsg.contains("dưới 100k") || lowerMsg.contains("dưới 100.000") || lowerMsg.contains("dưới 100 nghìn") || lowerMsg.contains("dưới 100 ngàn") || lowerMsg.contains("dưới 100000") || lowerMsg.contains("< 100k") || lowerMsg.contains("< 100.000")) {
                maxPrice = 100000.0;
            } else if (lowerMsg.contains("dưới 150k") || lowerMsg.contains("dưới 150.000") || lowerMsg.contains("dưới 150 nghìn") || lowerMsg.contains("dưới 150 ngàn") || lowerMsg.contains("< 150k")) {
                maxPrice = 150000.0;
            } else if (lowerMsg.contains("dưới 200k") || lowerMsg.contains("dưới 200.000") || lowerMsg.contains("dưới 200 nghìn") || lowerMsg.contains("dưới 200 ngàn") || lowerMsg.contains("< 200k")) {
                maxPrice = 200000.0;
            } else if (lowerMsg.contains("trên 200k") || lowerMsg.contains("trên 200.000") || lowerMsg.contains("trên 200 nghìn") || lowerMsg.contains("trên 200 ngàn") || lowerMsg.contains("> 200k")) {
                minPrice = 200000.0;
            }

            // Kế thừa tác giả / danh mục nếu người dùng đang hỏi nối tiếp
            if (detectedAuthor == null && (maxPrice != null || minPrice != null || lowerMsg.contains("cuốn nào") || lowerMsg.contains("sách nào"))) {
                detectedAuthor = contextAuthor;
            }
            if (detectedCategory == null && (maxPrice != null || minPrice != null || lowerMsg.contains("cuốn nào") || lowerMsg.contains("sách nào"))) {
                detectedCategory = contextCategory;
            }

            Boolean inStockOnly = null;
            if (lowerMsg.contains("còn hàng") || lowerMsg.contains("còn sách") || lowerMsg.contains("sẵn hàng")) {
                inStockOnly = true;
            }

            // Lọc sạch từ đệm, giá tiền, câu chào hỏi để trích xuất từ khóa sách thực tế
            String cleaned = lowerMsg;
            cleaned = cleaned.replaceAll("(?i)(dưới|trên|tầm|khoảng|<|>)\\s*\\d+(\\s*\\.?\\s*\\d+)?\\s*(k|nghìn|ngàn|đ|dong|đồng)?", " ");
            cleaned = cleaned.replaceAll("(?i)(hãy\\s+cho\\s+t(ô|o)i|cho\\s+t(ô|o)i|cho\\s+m(ì|i)nh|giúp\\s+t(ô|o)i|tư\\s+vấn\\s+sách|tư\\s+vấn|gợi\\s+ý\\s+sách|gợi\\s+ý|t(ô|o)i\\s+muốn\\s+tìm|tìm\\s+kiếm|tìm\\s+sách|tìm|mua\\s+sách|mua|xem\\s+sách|xem)\\s*", " ");
            cleaned = cleaned.replaceAll("(?i)(thông\\s+tin\\s+của\\s+các|thông\\s+tin\\s+của|thông\\s+tin\\s+về|thông\\s+tin|chi\\s+tiết|danh\\s+sách|liệt\\s+kê)\\s*", " ");
            cleaned = cleaned.replaceAll("(?i)(bán\\s+chạy\\s+nhất|bán\\s+chạy|bestseller|hay\\s+nhất|nổi\\s+tiếng\\s+nhất|hot\\s+nhất|mới\\s+nhất|giá\\s+rẻ)\\s*", " ");
            cleaned = cleaned.replaceAll("(?i)(các\\s+sách|những\\s+cuốn\\s+sách|các\\s+cuốn\\s+sách|sách\\s+nào|cuốn\\s+nào|có\\s+sách\\s+nào|có\\s+cuốn\\s+nào|sách|cuốn|bộ|tác\\s+phẩm)\\s*", " ");
            cleaned = cleaned.replaceAll("(?i)(nào\\s+đang|nào|đang|nhất|của|ở\\s+đây|tại\\s+cửa\\s+hàng|tại\\s+bookora|hệ\\s+thống|xem\\s+có\\s+không|có\\s+không|không|ạ|nhé|nha|với|cho|các|những|gì|đâu|nào)\\s*", " ");
            cleaned = cleaned.replaceAll("[\\?\\.,!\\-_:;]+", " ").trim();

            String searchKeyword = null;
            if (cleaned.length() >= 3 && (detectedAuthor == null || !cleaned.equalsIgnoreCase(detectedAuthor.toLowerCase()))) {
                searchKeyword = cleaned;
            }

            List<Book> allBooks = DataStore.getAllBooks();
            List<Book> queryBooks = new ArrayList<>();

            // 1. Quét tìm kiếm khớp tên sách cụ thể trong Database
            List<Book> titleMatchedBooks = new ArrayList<>();
            for (Book b : allBooks) {
                String tLow = b.getTitle().toLowerCase();
                String baseTitle = tLow.replaceAll("\\(.*?\\)", "").trim();
                if (lowerMsg.contains(tLow) || (!baseTitle.isEmpty() && baseTitle.length() >= 4 && lowerMsg.contains(baseTitle))) {
                    if (!titleMatchedBooks.contains(b)) titleMatchedBooks.add(b);
                } else if (searchKeyword != null && (tLow.contains(searchKeyword) || (!baseTitle.isEmpty() && baseTitle.contains(searchKeyword)))) {
                    if (!titleMatchedBooks.contains(b)) titleMatchedBooks.add(b);
                }
            }

            // 2. Lọc danh sách theo các tiêu chí (bán chạy, tác giả, danh mục, giá, tồn kho)
            List<Book> filteredBooks = new ArrayList<>();
            for (Book b : allBooks) {
                if (isBestsellerIntent && !b.isBestSeller()) continue;
                if (detectedAuthor != null && (b.getAuthor() == null || !b.getAuthor().toLowerCase().contains(detectedAuthor.toLowerCase()))) continue;
                if (detectedCategory != null && (b.getCategory() == null || !b.getCategory().equalsIgnoreCase(detectedCategory))) continue;
                if (maxPrice != null && b.getPrice() > maxPrice) continue;
                if (minPrice != null && b.getPrice() < minPrice) continue;
                if (Boolean.TRUE.equals(inStockOnly) && b.isOutOfStock()) continue;
                filteredBooks.add(b);
            }

            if (!titleMatchedBooks.isEmpty()) {
                queryBooks = titleMatchedBooks;
            } else if (isBestsellerIntent || detectedAuthor != null || detectedCategory != null || maxPrice != null || minPrice != null || inStockOnly != null) {
                queryBooks = filteredBooks;
            } else if (searchKeyword != null) {
                queryBooks = DataStore.searchBooksForChatbot(searchKeyword, detectedCategory, maxPrice, minPrice, detectedAuthor, null, inStockOnly);
            }

            // Kiểm tra: TRƯỜNG HỢP 2 (Không tìm thấy sách phù hợp)
            // Chỉ kích hoạt khi người dùng ĐANG TÌM KIẾM CỤ THỂ một đầu sách/tác giả/tiêu chí rõ ràng mà DB không có
            boolean hasBookSearchIntent = lowerMsg.contains("sách") || lowerMsg.contains("cuốn") || lowerMsg.contains("truyện")
                    || lowerMsg.contains("tác phẩm") || lowerMsg.contains("tác giả") || lowerMsg.contains("mua")
                    || lowerMsg.contains("tìm") || lowerMsg.contains("giá") || lowerMsg.contains("thể loại")
                    || lowerMsg.contains("danh mục") || lowerMsg.contains("nhà xuất bản") || lowerMsg.contains("nxb")
                    || detectedAuthor != null || detectedCategory != null || maxPrice != null || minPrice != null
                    || isBestsellerIntent;

            boolean isExplicitSearch = hasBookSearchIntent && ((detectedAuthor != null && !detectedAuthor.isEmpty())
                    || (searchKeyword != null && searchKeyword.length() >= 3)
                    || (maxPrice != null && detectedAuthor != null)
                    || maxPrice != null || minPrice != null || isBestsellerIntent);

            if (isExplicitSearch && queryBooks.isEmpty()) {
                // TRƯỜNG HỢP 2: Không tìm thấy sách phù hợp
                String noBookMsg = "Hiện tại, tôi chưa tìm thấy sách phù hợp với yêu cầu của bạn. Bạn có thể thay đổi từ khóa hoặc cung cấp thêm thông tin để tôi hỗ trợ tìm kiếm chính xác hơn nhé!";
                DataStore.saveChatbotMessage(convId, userId, "CHATBOT", noBookMsg);
                sendResponse(exchange, 200, "application/json; charset=UTF-8",
                        String.format("{\"success\":true,\"sessionCode\":%s,\"reply\":%s,\"books\":[]}",
                                escapeJson(session.getSessionCode()),
                                escapeJson(noBookMsg)
                        )
                );
                return;
            }

            List<Book> contextBooks = new ArrayList<>(queryBooks);
            if (contextBooks.size() > 10) {
                contextBooks = contextBooks.subList(0, 10);
            } else if (contextBooks.size() < 10 && !isBestsellerIntent && maxPrice == null && minPrice == null) {
                for (Book b : allBooks) {
                    boolean exists = false;
                    for (Book cb : contextBooks) {
                        if (cb.getId() == b.getId()) { exists = true; break; }
                    }
                    if (!exists) {
                        contextBooks.add(b);
                        if (contextBooks.size() >= 10) break;
                    }
                }
            }

            StringBuilder kbContext = new StringBuilder();
            kbContext.append("--- DỮ LIỆU SÁCH VÀ TỒN KHO THỰC TẾ TRONG HỆ THỐNG ---\n");
            for (Book b : contextBooks) {
                kbContext.append("- ID ").append(b.getId()).append(": ").append(b.getTitle())
                        .append(" | Mã: ").append(b.getCode())
                        .append(" | Tác giả: ").append(b.getAuthor())
                        .append(" | NXB: ").append(b.getPublisher())
                        .append(" | Thể loại: ").append(b.getCategory())
                        .append(" | Giá bán: ").append(b.getPrice()).append("đ (Gốc: ").append(b.getOriginalPrice()).append("đ)")
                        .append(" | Tồn kho: ").append(b.getStock()).append(" cuốn (Trạng thái: ").append(b.isOutOfStock() ? "HẾT HÀNG" : "CÒN HÀNG").append(")")
                        .append(b.getDescription() != null && !b.getDescription().isEmpty() ? " | Mô tả tóm tắt: " + b.getDescription() : "")
                        .append("\n");
            }

            kbContext.append("\n--- CHÍNH SÁCH VÀ THÔNG TIN DỊCH VỤ BOOKORA ---\n");
            List<ChatbotContent> kbItems = DataStore.getAllChatbotContents("ALL", "");
            for (ChatbotContent c : kbItems) {
                kbContext.append("- [").append(c.getCategoryTypeName()).append("] ").append(c.getTitle()).append(": ").append(c.getContent()).append("\n");
            }

            AIResult aiRes = callGeminiAPI(message, kbContext.toString(), history);

            // TRƯỜNG HỢP 3: Dịch vụ AI gặp lỗi hoặc quá thời gian chờ
            if (aiRes.status == AIResult.Status.SERVICE_ERROR) {
                sendResponse(exchange, 200, "application/json; charset=UTF-8",
                        String.format("{\"success\":false,\"errorType\":\"AI_SERVICE_ERROR\",\"sessionCode\":%s,\"reply\":\"Trợ lý AI đang bận, vui lòng thử lại sau\",\"books\":[]}",
                                escapeJson(session.getSessionCode())
                        )
                );
                return;
            }

            // TRƯỜNG HỢP 4: AI không trả về câu trả lời phù hợp hoặc không đủ dữ liệu
            if (aiRes.status == AIResult.Status.INSUFFICIENT_DATA || aiRes.content == null || aiRes.content.trim().isEmpty()) {
                String fallbackMsg = "Xin lỗi, hiện tại tôi chưa thể trả lời câu hỏi này. Bạn vui lòng diễn đạt lại nội dung hoặc cung cấp thêm thông tin để tôi hỗ trợ tốt hơn nhé!";
                DataStore.saveChatbotMessage(convId, userId, "CHATBOT", fallbackMsg);
                sendResponse(exchange, 200, "application/json; charset=UTF-8",
                        String.format("{\"success\":true,\"sessionCode\":%s,\"reply\":%s,\"books\":[]}",
                                escapeJson(session.getSessionCode()),
                                escapeJson(fallbackMsg)
                        )
                );
                return;
            }

            String aiReply = aiRes.content;

            List<Book> suggestedBooks = new ArrayList<>();
            for (Book b : contextBooks) {
                String titleLower = b.getTitle().toLowerCase();
                String simpleTitle = titleLower.replaceAll("\\(.*?\\)", "").trim();
                if (aiReply.toLowerCase().contains(titleLower) || (!simpleTitle.isEmpty() && aiReply.toLowerCase().contains(simpleTitle))) {
                    if (!suggestedBooks.contains(b) && suggestedBooks.size() < 4) {
                        suggestedBooks.add(b);
                    }
                }
            }
            if (suggestedBooks.isEmpty() && !queryBooks.isEmpty()) {
                for (Book b : queryBooks) {
                    if (suggestedBooks.size() < 3) suggestedBooks.add(b);
                }
            }

            // Lưu câu trả lời của Chatbot vào bảng CHATBOT_TIN_NHAN
            DataStore.saveChatbotMessage(convId, userId, "CHATBOT", aiReply);

            // Trả về JSON cho Frontend
            StringBuilder sb = new StringBuilder("{");
            sb.append("\"success\":true,");
            sb.append("\"sessionCode\":").append(escapeJson(session.getSessionCode())).append(",");
            sb.append("\"reply\":").append(escapeJson(aiReply)).append(",");
            sb.append("\"books\":[");
            for (int i = 0; i < suggestedBooks.size(); i++) {
                Book b = suggestedBooks.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format(
                        "{\"id\":%d,\"code\":%s,\"title\":%s,\"author\":%s,\"publisher\":%s,\"price\":%.0f,\"formattedPrice\":%s,\"category\":%s,\"stock\":%d,\"stockStatus\":%s,\"isOutOfStock\":%b,\"image\":%s}",
                        b.getId(),
                        escapeJson(b.getCode()),
                        escapeJson(b.getTitle()),
                        escapeJson(b.getAuthor()),
                        escapeJson(b.getPublisher()),
                        b.getPrice(),
                        escapeJson(b.getFormattedPrice()),
                        escapeJson(b.getCategory()),
                        b.getStock(),
                        escapeJson(b.getStockStatusText()),
                        b.isOutOfStock(),
                        escapeJson(b.getImage())
                ));
            }
            sb.append("],\"recommendations\":[");
            for (int i = 0; i < suggestedBooks.size(); i++) {
                Book b = suggestedBooks.get(i);
                if (i > 0) sb.append(",");
                sb.append(String.format(
                        "{\"id\":%d,\"code\":%s,\"title\":%s,\"author\":%s,\"publisher\":%s,\"price\":%.0f,\"formattedPrice\":%s,\"category\":%s,\"stock\":%d,\"stockStatus\":%s,\"isOutOfStock\":%b,\"image\":%s}",
                        b.getId(),
                        escapeJson(b.getCode()),
                        escapeJson(b.getTitle()),
                        escapeJson(b.getAuthor()),
                        escapeJson(b.getPublisher()),
                        b.getPrice(),
                        escapeJson(b.getFormattedPrice()),
                        escapeJson(b.getCategory()),
                        b.getStock(),
                        escapeJson(b.getStockStatusText()),
                        b.isOutOfStock(),
                        escapeJson(b.getImage())
                ));
            }
            sb.append("]}");

            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }
    }

    /**
     * API trả về thông tin người dùng hiện tại
     */
    static class ApiMeHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json", "{\"success\":false,\"error\":\"Unauthorized\"}");
                return;
            }
            String json = String.format(
                    "{\"success\":true,\"username\":%s,\"fullName\":%s,\"email\":%s,\"role\":%s,\"avatar\":%s}",
                    escapeJson(user.getUsername()),
                    escapeJson(user.getFullName()),
                    escapeJson(user.getEmail()),
                    escapeJson(user.getRole()),
                    escapeJson(user.getAvatar())
            );
            sendResponse(exchange, 200, "application/json; charset=UTF-8", json);
        }
    }

    /**
     * API Giỏ hàng riêng biệt theo từng tài khoản (/api/cart)
     * GET: Lấy danh sách sản phẩm trong giỏ của người dùng đang đăng nhập
     * POST: Lưu/đồng bộ toàn bộ giỏ hàng của người dùng đang đăng nhập
     * DELETE: Xóa sạch giỏ hàng của người dùng đang đăng nhập
     */
    static class ApiCartHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String method = exchange.getRequestMethod();
            User user = getAuthenticatedUser(exchange);

            if ("GET".equalsIgnoreCase(method)) {
                if (user == null) {
                    sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"guest\":true,\"items\":[]}");
                    return;
                }
                List<OrderItem> items = DataStore.getCartByUsername(user.getUsername());
                StringBuilder sb = new StringBuilder("{\"success\":true,\"username\":");
                sb.append(escapeJson(user.getUsername())).append(",\"items\":[");
                for (int i = 0; i < items.size(); i++) {
                    OrderItem it = items.get(i);
                    Book b = DataStore.getBookById(it.getBookId());
                    int stock = (b != null) ? b.getStock() : 10;
                    String author = (b != null) ? b.getAuthor() : "";
                    String publisher = (b != null) ? b.getPublisher() : "";
                    String category = (b != null) ? b.getCategory() : "";
                    if (i > 0) sb.append(",");
                    sb.append(String.format(Locale.US,
                        "{\"id\":%d,\"code\":%s,\"title\":%s,\"image\":%s,\"price\":%.0f,\"quantity\":%d,\"stock\":%d,\"author\":%s,\"publisher\":%s,\"category\":%s}",
                        it.getBookId(),
                        escapeJson(it.getBookCode() != null ? it.getBookCode() : ""),
                        escapeJson(it.getBookTitle() != null ? it.getBookTitle() : ""),
                        escapeJson(it.getBookImage() != null ? it.getBookImage() : ""),
                        it.getPrice(),
                        it.getQuantity(),
                        stock,
                        escapeJson(author),
                        escapeJson(publisher),
                        escapeJson(category)
                    ));
                }
                sb.append("]}");
                sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());

            } else if ("POST".equalsIgnoreCase(method)) {
                if (user == null) {
                    sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"needLogin\":true,\"message\":\"Vui lòng đăng nhập!\"}");
                    return;
                }
                String body = readRequestBody(exchange);
                List<OrderItemReq> reqs = extractOrderItems(body);
                List<OrderItem> cartItems = new ArrayList<>();
                for (OrderItemReq req : reqs) {
                    Book b = DataStore.getBookById(req.bookId);
                    if (b != null) {
                        if (req.quantity > b.getStock()) {
                            sendResponse(exchange, 200, "application/json; charset=UTF-8",
                                    "{\"success\":false,\"message\":\"Số lượng sách không đủ\"}");
                            return;
                        }
                        OrderItem oi = new OrderItem(b.getId(), b.getCode(), b.getTitle(), b.getImage(), b.getPrice(), req.quantity);
                        cartItems.add(oi);
                    }
                }
                DataStore.syncCartToDb(user.getUsername(), cartItems);
                sendResponse(exchange, 200, "application/json; charset=UTF-8",
                        String.format(Locale.US, "{\"success\":true,\"count\":%d}", cartItems.size()));

            } else if ("DELETE".equalsIgnoreCase(method)) {
                if (user != null) {
                    DataStore.syncCartToDb(user.getUsername(), Collections.emptyList());
                }
                sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true}");
            } else {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
            }
        }
    }

    /**
     * API Danh sách yêu thích riêng biệt theo từng tài khoản (/api/wishlist)
     * GET: Lấy danh sách sách yêu thích của người dùng đang đăng nhập
     * DELETE: Xóa sách khỏi yêu thích
     */
    static class ApiWishlistHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String method = exchange.getRequestMethod();
            User user = getAuthenticatedUser(exchange);

            if ("GET".equalsIgnoreCase(method)) {
                if (user == null) {
                    sendResponse(exchange, 200, "application/json; charset=UTF-8", "{\"success\":true,\"guest\":true,\"items\":[]}");
                    return;
                }
                List<Book> books = DataStore.getWishlistByUsername(user.getUsername());
                StringBuilder sb = new StringBuilder("{\"success\":true,\"username\":");
                sb.append(escapeJson(user.getUsername())).append(",\"items\":[");
                for (int i = 0; i < books.size(); i++) {
                    Book b = books.get(i);
                    if (i > 0) sb.append(",");
                    sb.append(String.format(Locale.US,
                        "{\"id\":%d,\"code\":%s,\"title\":%s,\"image\":%s,\"price\":%s,\"priceNum\":%.0f,\"author\":%s,\"stock\":%d}",
                        b.getId(),
                        escapeJson(b.getCode()),
                        escapeJson(b.getTitle()),
                        escapeJson(b.getImage()),
                        escapeJson(b.getFormattedPrice()),
                        b.getPrice(),
                        escapeJson(b.getAuthor()),
                        b.getStock()
                    ));
                }
                sb.append("]}");
                sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());

            } else if ("DELETE".equalsIgnoreCase(method)) {
                if (user == null) {
                    sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"needLogin\":true}");
                    return;
                }
                String body = readRequestBody(exchange);
                int bookId = extractJsonInt(body, "bookId", 0);
                if (bookId <= 0) bookId = extractJsonInt(body, "id", 0);
                DataStore.removeFromWishlist(user.getUsername(), bookId);
                int count = DataStore.getWishlistByUsername(user.getUsername()).size();
                sendResponse(exchange, 200, "application/json; charset=UTF-8", String.format(Locale.US, "{\"success\":true,\"count\":%d}", count));
            } else {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
            }
        }
    }

    /**
     * API Thêm/bớt sách vào danh sách yêu thích (/api/wishlist/toggle)
     */
    static class ApiWishlistToggleHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }
            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"needLogin\":true,\"message\":\"Vui lòng đăng nhập để lưu sách yêu thích!\"}");
                return;
            }
            String body = readRequestBody(exchange);
            int bookId = extractJsonInt(body, "bookId", 0);
            if (bookId <= 0) bookId = extractJsonInt(body, "id", 0);
            if (bookId <= 0) {
                sendResponse(exchange, 400, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Thiếu bookId hợp lệ!\"}");
                return;
            }
            String action = extractJsonString(body, "action");
            boolean active;
            if ("add".equalsIgnoreCase(action)) {
                active = DataStore.addToWishlist(user.getUsername(), bookId);
            } else if ("remove".equalsIgnoreCase(action)) {
                DataStore.removeFromWishlist(user.getUsername(), bookId);
                active = false;
            } else {
                active = DataStore.toggleWishlist(user.getUsername(), bookId);
            }
            int count = DataStore.getWishlistByUsername(user.getUsername()).size();
            sendResponse(exchange, 200, "application/json; charset=UTF-8",
                    String.format(Locale.US, "{\"success\":true,\"active\":%b,\"count\":%d}", active, count));
        }
    }

    /**
     * API Xóa sách khỏi danh sách yêu thích (/api/wishlist/remove)
     */
    static class ApiWishlistRemoveHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendResponse(exchange, 405, "application/json; charset=UTF-8", "{\"success\":false,\"message\":\"Method Not Allowed\"}");
                return;
            }
            User user = getAuthenticatedUser(exchange);
            if (user == null) {
                sendResponse(exchange, 401, "application/json; charset=UTF-8", "{\"success\":false,\"needLogin\":true}");
                return;
            }
            String body = readRequestBody(exchange);
            int bookId = extractJsonInt(body, "bookId", 0);
            if (bookId <= 0) bookId = extractJsonInt(body, "id", 0);
            DataStore.removeFromWishlist(user.getUsername(), bookId);
            int count = DataStore.getWishlistByUsername(user.getUsername()).size();
            sendResponse(exchange, 200, "application/json; charset=UTF-8",
                    String.format(Locale.US, "{\"success\":true,\"count\":%d}", count));
        }
    }

    /**
     * Phục vụ các file tĩnh (CSS, JS, Hình ảnh)
     */
    static class StaticFileHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/")) path = path.substring(1);
            if (path.startsWith("home/")) path = path.substring(5);
            if (path.startsWith("category/")) path = path.substring(9);
            if (path.startsWith("book/")) path = path.substring(5);
            if (path.startsWith("cart/")) path = path.substring(5);
            if (path.startsWith("login/")) path = path.substring(6);
            if (path.startsWith("register/")) path = path.substring(9);
            if (path.startsWith("profile/")) path = path.substring(8);
            Path filePath = WEBAPP_DIR.resolve(path);

            if (Files.exists(filePath) && !Files.isDirectory(filePath)) {
                String mime = getMimeType(filePath.toString());
                byte[] bytes = Files.readAllBytes(filePath);
                exchange.getResponseHeaders().set("Content-Type", mime);
                exchange.getResponseHeaders().set("Cache-Control", "no-cache, no-store, must-revalidate");
                exchange.getResponseHeaders().set("Pragma", "no-cache");
                exchange.getResponseHeaders().set("Expires", "0");
                exchange.sendResponseHeaders(200, bytes.length);
                OutputStream os = exchange.getResponseBody();
                os.write(bytes);
                os.close();
            } else {
                String msg = "404 Not Found: " + path;
                exchange.sendResponseHeaders(404, msg.length());
                OutputStream os = exchange.getResponseBody();
                os.write(msg.getBytes());
                os.close();
            }
        }
    }

    // ====================== TEMPLATE RENDERING ======================

    private static String renderLoginPage(String error, String info, String username) {
        Path templatePath = WEBAPP_DIR.resolve("login.html");
        String content = "";
        try {
            content = Files.readString(templatePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            content = "<h1>Login Template Missing</h1>";
        }

        String errorHtml = (error != null && !error.isEmpty()) 
                ? "<div class=\"alert alert-danger\"><i class=\"fas fa-exclamation-circle\"></i> " + error + "</div>" 
                : "";
        String infoHtml = (info != null && !info.isEmpty()) 
                ? "<div class=\"alert alert-success\"><i class=\"fas fa-check-circle\"></i> " + info + "</div>" 
                : "";

        content = content.replace("<!-- ${ALERT_MESSAGE} -->", errorHtml + infoHtml);
        content = content.replace("${username}", (username != null) ? username : "");
        return content;
    }

    public static boolean isStrongPassword(String password) {
        return PasswordValidator.isValid(password);
    }

    private static String renderRegisterPage(String error, String fullName, String username, String email, String phone) {
        return renderRegisterPage(error, fullName, username, email, phone, "", "", false);
    }

    private static String renderRegisterPage(String error, String fullName, String username, String email, String phone, String password, String confirmPassword, boolean agreeTermsChecked) {
        Path templatePath = WEBAPP_DIR.resolve("register.html");
        String content = "";
        try {
            content = Files.readString(templatePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            content = "<h1>Register Template Missing</h1>";
        }

        String errorHtml = (error != null && !error.isEmpty()) 
                ? "<div class=\"alert alert-danger\"><i class=\"fas fa-exclamation-circle\"></i> " + error + "</div>" 
                : "";

        content = content.replace("<!-- ${ALERT_MESSAGE} -->", errorHtml);
        content = content.replace("${fullName}", (fullName != null) ? escapeAttr(fullName) : "");
        content = content.replace("${username}", (username != null) ? escapeAttr(username) : "");
        content = content.replace("${email}", (email != null) ? escapeAttr(email) : "");
        content = content.replace("${phone}", (phone != null) ? escapeAttr(phone) : "");
        content = content.replace("${password}", (password != null) ? escapeAttr(password) : "");
        content = content.replace("${confirmPassword}", (confirmPassword != null) ? escapeAttr(confirmPassword) : "");
        content = content.replace("${agreeTermsChecked}", agreeTermsChecked ? "checked" : "");
        return content;
    }

    private static String renderProfilePage(User user, String activeTab, String success, String error) {
        Path templatePath = WEBAPP_DIR.resolve("profile.html");
        String content = "";
        try {
            content = Files.readString(templatePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            content = "<h1>Profile Template Missing</h1>";
        }

        String errorHtml = (error != null && !error.isEmpty()) 
                ? "<div class=\"alert alert-danger\"><i class=\"fas fa-exclamation-circle\"></i> " + escapeHtml(error) + "</div>" 
                : "";
        String successHtml = (success != null && !success.isEmpty()) 
                ? "<div class=\"alert alert-success\"><i class=\"fas fa-check-circle\"></i> " + escapeHtml(success) + "</div>" 
                : "";

        content = content.replace("<!-- ${ALERT_MESSAGE} -->", errorHtml + successHtml);
        content = content.replace("${user.username}", escapeAttr(user.getUsername()));
        content = content.replace("${user.fullName}", escapeAttr(user.getFullName()));
        content = content.replace("${user.email}", escapeAttr(user.getEmail() != null ? user.getEmail() : ""));
        content = content.replace("${user.phone}", escapeAttr(user.getPhone() != null ? user.getPhone() : ""));
        content = content.replace("${user.role}", escapeAttr(user.getRole()));
        content = content.replace("${user.avatar}", escapeAttr(user.getAvatar() != null ? user.getAvatar() : "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150"));
        content = content.replace("${activeTab}", (activeTab != null && !activeTab.isEmpty()) ? activeTab : "profile");

        return injectCurrentUserScript(content, user);
    }

    private static String renderCartPage(User user) {
        Path templatePath = WEBAPP_DIR.resolve("cart.html");
        String content = "";
        try {
            content = Files.readString(templatePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            content = "<h1>Cart Template Missing</h1>";
        }

        if (user != null) {
            String topbarAuth = String.format(
                    "<div class=\"topbar-auth-links\">" +
                    "    <span class=\"topbar-welcome\"><i class=\"fas fa-circle-user\"></i> Xin chào, <strong>%s</strong></span>" +
                    "    <span class=\"topbar-divider\">|</span>" +
                    "    <a href=\"logout\" class=\"topbar-auth-btn\"><i class=\"fas fa-arrow-right-from-bracket\"></i> ĐĂNG XUẤT</a>" +
                    "</div>",
                    escapeAttr(user.getFullName())
            );

            String headerAuth = String.format(
                    "<div class=\"user-dropdown\">\n" +
                    "    <button type=\"button\" class=\"user-profile-trigger\" id=\"userMenuTrigger\">\n" +
                    "        <img src=\"%s\" alt=\"Avatar\" class=\"user-avatar-img\" onerror=\"this.src='https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150';\">\n" +
                    "        <div class=\"user-meta\">\n" +
                    "            <div class=\"user-greeting\">Xin chào,</div>\n" +
                    "            <div class=\"user-fullname\">%s</div>\n" +
                    "        </div>\n" +
                    "        <span class=\"user-role-tag\">%s</span>\n" +
                    "        <i class=\"fas fa-chevron-down\" style=\"font-size: 11px; color: var(--text-muted); margin-left: 4px;\"></i>\n" +
                    "    </button>\n" +
                    "    <div class=\"user-menu-dropdown\" id=\"userMenuDropdown\">\n" +
                    "        <div class=\"dropdown-header-info\">\n" +
                    "            <div style=\"font-weight: 700; font-size: 13px; color: var(--primary);\">%s</div>\n" +
                    "            <div class=\"dropdown-email\">%s</div>\n" +
                    "        </div>\n" +
                    "        <a href=\"profile\" class=\"dropdown-item\">\n" +
                    "            <i class=\"fas fa-user-circle\"></i> Hồ sơ tài khoản\n" +
                    "        </a>\n" +
                    "        <a href=\"profile?tab=orders#orders\" class=\"dropdown-item\">\n" +
                    "            <i class=\"fas fa-box-archive\"></i> Đơn hàng của tôi\n" +
                    "        </a>\n" +
                    "        <a href=\"javascript:void(0)\" class=\"dropdown-item\" onclick=\"openWishlistFromMenu(event)\">\n" +
                    "            <i class=\"fas fa-heart\" style=\"color: #ef4444;\"></i> Danh sách yêu thích\n" +
                    "        </a>\n" +
                    "        <a href=\"logout\" class=\"dropdown-item logout\">\n" +
                    "            <i class=\"fas fa-arrow-right-from-bracket\"></i> Đăng xuất\n" +
                    "        </a>\n" +
                    "    </div>\n" +
                    "</div>",
                    escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""),
                    escapeAttr(user.getFullName()),
                    escapeAttr(user.getRole()),
                    escapeAttr(user.getFullName()),
                    escapeAttr(user.getEmail() != null ? user.getEmail() : "")
            );

            content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
            content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
            content = content.replace("${user.fullName}", escapeAttr(user.getFullName()));
            content = content.replace("${user.username}", escapeAttr(user.getUsername()));
            content = content.replace("${user.role}", escapeAttr(user.getRole()));
            content = content.replace("${user.avatar}", escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""));
            content = content.replace("${user.email}", escapeAttr(user.getEmail() != null ? user.getEmail() : ""));
        } else {
            String topbarAuth =
                    "<div class=\"topbar-auth-links\">" +
                    "    <span style=\"color: #cbd5e1;\"><i class=\"fas fa-truck-fast\"></i> Miễn phí vận chuyển từ 250.000 đ</span>" +
                    "</div>";

            String headerAuth =
                    "<div class=\"guest-auth-buttons\">\n" +
                    "    <a href=\"login\" class=\"btn-guest btn-guest-login\">\n" +
                    "        <i class=\"fas fa-arrow-right-to-bracket\"></i>\n" +
                    "        <span>Đăng Nhập</span>\n" +
                    "    </a>\n" +
                    "    <a href=\"register\" class=\"btn-guest btn-guest-register\">\n" +
                    "        <i class=\"fas fa-user-plus\"></i>\n" +
                    "        <span>Đăng Ký</span>\n" +
                    "    </a>\n" +
                    "</div>";

            content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
            content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
            content = content.replace("${user.fullName}", "Khách");
            content = content.replace("${user.username}", "guest");
            content = content.replace("${user.role}", "GUEST");
            content = content.replace("${user.avatar}", "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150");
            content = content.replace("${user.email}", "");
        }

        content = content.replace("${searchKeyword}", "");
        return injectCurrentUserScript(content, user);
    }

    private static String renderContentPage(String templateFileName, User user) {
        Path templatePath = WEBAPP_DIR.resolve(templateFileName);
        String content = "";
        try {
            content = Files.readString(templatePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            content = "<h1>Template Missing: " + templateFileName + "</h1>";
        }

        if (user != null) {
            String topbarAuth = String.format(
                    "<div class=\"topbar-auth-links\">" +
                    "    <span class=\"topbar-welcome\"><i class=\"fas fa-circle-user\"></i> Xin chào, <strong>%s</strong></span>" +
                    "    <span class=\"topbar-divider\">|</span>" +
                    "    <a href=\"logout\" class=\"topbar-auth-btn\"><i class=\"fas fa-arrow-right-from-bracket\"></i> ĐĂNG XUẤT</a>" +
                    "</div>",
                    escapeAttr(user.getFullName())
            );

            String headerAuth = String.format(
                    "<div class=\"user-dropdown\">\n" +
                    "    <button type=\"button\" class=\"user-profile-trigger\" id=\"userMenuTrigger\">\n" +
                    "        <img src=\"%s\" alt=\"Avatar\" class=\"user-avatar-img\" onerror=\"this.src='https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150';\">\n" +
                    "        <div class=\"user-meta\">\n" +
                    "            <div class=\"user-greeting\">Xin chào,</div>\n" +
                    "            <div class=\"user-fullname\">%s</div>\n" +
                    "        </div>\n" +
                    "        <span class=\"user-role-tag\">%s</span>\n" +
                    "        <i class=\"fas fa-chevron-down\" style=\"font-size: 11px; color: var(--text-muted); margin-left: 4px;\"></i>\n" +
                    "    </button>\n" +
                    "    <div class=\"user-menu-dropdown\" id=\"userMenuDropdown\">\n" +
                    "        <div class=\"dropdown-header-info\">\n" +
                    "            <div style=\"font-weight: 700; font-size: 13px; color: var(--primary);\">%s</div>\n" +
                    "            <div class=\"dropdown-email\">%s</div>\n" +
                    "        </div>\n" +
                    "        <a href=\"profile\" class=\"dropdown-item\">\n" +
                    "            <i class=\"fas fa-user-circle\"></i> Hồ sơ tài khoản\n" +
                    "        </a>\n" +
                    "        <a href=\"profile?tab=orders#orders\" class=\"dropdown-item\">\n" +
                    "            <i class=\"fas fa-box-archive\"></i> Đơn hàng của tôi\n" +
                    "        </a>\n" +
                    "        <a href=\"javascript:void(0)\" class=\"dropdown-item\" onclick=\"openWishlistFromMenu(event)\">\n" +
                    "            <i class=\"fas fa-heart\" style=\"color: #ef4444;\"></i> Danh sách yêu thích\n" +
                    "        </a>\n" +
                    "        <a href=\"logout\" class=\"dropdown-item logout\">\n" +
                    "            <i class=\"fas fa-arrow-right-from-bracket\"></i> Đăng xuất\n" +
                    "        </a>\n" +
                    "    </div>\n" +
                    "</div>",
                    escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""),
                    escapeAttr(user.getFullName()),
                    escapeAttr(user.getRole()),
                    escapeAttr(user.getFullName()),
                    escapeAttr(user.getEmail() != null ? user.getEmail() : "")
            );

            content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
            content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
            content = content.replace("${user.fullName}", escapeAttr(user.getFullName()));
            content = content.replace("${user.username}", escapeAttr(user.getUsername()));
            content = content.replace("${user.role}", escapeAttr(user.getRole()));
            content = content.replace("${user.avatar}", escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""));
            content = content.replace("${user.email}", escapeAttr(user.getEmail() != null ? user.getEmail() : ""));
        } else {
            String topbarAuth =
                    "<div class=\"topbar-auth-links\">" +
                    "    <span style=\"color: #cbd5e1;\"><i class=\"fas fa-truck-fast\"></i> Miễn phí vận chuyển từ 250.000 đ</span>" +
                    "</div>";

            String headerAuth =
                    "<div class=\"guest-auth-buttons\">\n" +
                    "    <a href=\"login\" class=\"btn-guest btn-guest-login\">\n" +
                    "        <i class=\"fas fa-arrow-right-to-bracket\"></i>\n" +
                    "        <span>Đăng Nhập</span>\n" +
                    "    </a>\n" +
                    "    <a href=\"register\" class=\"btn-guest btn-guest-register\">\n" +
                    "        <i class=\"fas fa-user-plus\"></i>\n" +
                    "        <span>Đăng Ký</span>\n" +
                    "    </a>\n" +
                    "</div>";

            content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
            content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
            content = content.replace("${user.fullName}", "Khách");
            content = content.replace("${user.username}", "guest");
            content = content.replace("${user.role}", "GUEST");
            content = content.replace("${user.avatar}", "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150");
            content = content.replace("${user.email}", "");
        }

        content = content.replace("${searchKeyword}", "");
        return injectCurrentUserScript(content, user);
    }

    private static String renderBookDetailPage(User user, int bookId) {
        Path templatePath = WEBAPP_DIR.resolve("book.html");
        String content = "";
        try {
            content = Files.readString(templatePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            content = "<h1>Book Detail Template Missing</h1>";
        }

        Book book = DataStore.getBookById(bookId);
        if (book == null) {
            book = DataStore.getBookById(25);
        }
        if (book == null) {
            List<Book> all = DataStore.getAllBooks();
            if (!all.isEmpty()) book = all.get(0);
        }

        if (user != null) {
            String topbarAuth = String.format(
                    "<div class=\"topbar-auth-links\">" +
                    "    <span class=\"topbar-welcome\"><i class=\"fas fa-circle-user\"></i> Xin chào, <strong>%s</strong></span>" +
                    "    <span class=\"topbar-divider\">|</span>" +
                    "    <a href=\"logout\" class=\"topbar-auth-btn\"><i class=\"fas fa-arrow-right-from-bracket\"></i> ĐĂNG XUẤT</a>" +
                    "</div>",
                    escapeAttr(user.getFullName())
            );

            String headerAuth = String.format(
                    "<div class=\"user-dropdown\">\n" +
                    "    <button type=\"button\" class=\"user-profile-trigger\" id=\"userMenuTrigger\">\n" +
                    "        <img src=\"%s\" alt=\"Avatar\" class=\"user-avatar-img\" onerror=\"this.src='https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150';\">\n" +
                    "        <div class=\"user-meta\">\n" +
                    "            <div class=\"user-greeting\">Xin chào,</div>\n" +
                    "            <div class=\"user-fullname\">%s</div>\n" +
                    "        </div>\n" +
                    "        <span class=\"user-role-tag\">%s</span>\n" +
                    "        <i class=\"fas fa-chevron-down\" style=\"font-size: 11px; color: var(--text-muted); margin-left: 4px;\"></i>\n" +
                    "    </button>\n" +
                    "    <div class=\"user-menu-dropdown\" id=\"userMenuDropdown\">\n" +
                    "        <div class=\"dropdown-header-info\">\n" +
                    "            <div style=\"font-weight: 700; font-size: 13px; color: var(--primary);\">%s</div>\n" +
                    "            <div class=\"dropdown-email\">%s</div>\n" +
                    "        </div>\n" +
                    "        <a href=\"profile\" class=\"dropdown-item\">\n" +
                    "            <i class=\"fas fa-user-circle\"></i> Hồ sơ tài khoản\n" +
                    "        </a>\n" +
                    "        <a href=\"profile?tab=orders#orders\" class=\"dropdown-item\">\n" +
                    "            <i class=\"fas fa-box-archive\"></i> Đơn hàng của tôi\n" +
                    "        </a>\n" +
                    "        <a href=\"javascript:void(0)\" class=\"dropdown-item\" onclick=\"openWishlistFromMenu(event)\">\n" +
                    "            <i class=\"fas fa-heart\" style=\"color: #ef4444;\"></i> Danh sách yêu thích\n" +
                    "        </a>\n" +
                    "        <a href=\"logout\" class=\"dropdown-item logout\">\n" +
                    "            <i class=\"fas fa-arrow-right-from-bracket\"></i> Đăng xuất\n" +
                    "        </a>\n" +
                    "    </div>\n" +
                    "</div>",
                    escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""),
                    escapeAttr(user.getFullName()),
                    escapeAttr(user.getRole()),
                    escapeAttr(user.getFullName()),
                    escapeAttr(user.getEmail() != null ? user.getEmail() : "")
            );

            content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
            content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
            content = content.replace("${user.fullName}", escapeAttr(user.getFullName()));
            content = content.replace("${user.username}", escapeAttr(user.getUsername()));
            content = content.replace("${user.role}", escapeAttr(user.getRole()));
            content = content.replace("${user.avatar}", escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""));
            content = content.replace("${user.email}", escapeAttr(user.getEmail() != null ? user.getEmail() : ""));
        } else {
            String topbarAuth =
                    "<div class=\"topbar-auth-links\">" +
                    "    <span style=\"color: #cbd5e1;\"><i class=\"fas fa-truck-fast\"></i> Miễn phí vận chuyển từ 250.000 đ</span>" +
                    "</div>";

            String headerAuth =
                    "<div class=\"guest-auth-buttons\">\n" +
                    "    <a href=\"login\" class=\"btn-guest btn-guest-login\">\n" +
                    "        <i class=\"fas fa-arrow-right-to-bracket\"></i>\n" +
                    "        <span>Đăng Nhập</span>\n" +
                    "    </a>\n" +
                    "    <a href=\"register\" class=\"btn-guest btn-guest-register\">\n" +
                    "        <i class=\"fas fa-user-plus\"></i>\n" +
                    "        <span>Đăng Ký</span>\n" +
                    "    </a>\n" +
                    "</div>";

            content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
            content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
            content = content.replace("${user.fullName}", "Khách");
            content = content.replace("${user.username}", "guest");
            content = content.replace("${user.role}", "GUEST");
            content = content.replace("${user.avatar}", "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150");
            content = content.replace("${user.email}", "");
        }

        if (book != null) {
            content = content.replace("${book.id}", String.valueOf(book.getId()));
            content = content.replace("${book.title}", escapeHtml(book.getTitle()));
            content = content.replace("${book.code}", escapeHtml(book.getCode()));
            content = content.replace("${book.author}", escapeHtml(book.getAuthor()));
            content = content.replace("${book.publisher}", escapeHtml(book.getPublisher()));
            String translator = "Đang cập nhật";
            if ("8935278601425".equals(book.getCode()) || book.getId() == 25) {
                translator = "Nguyễn Văn Tuấn";
            } else if (book.getAuthor() != null && (book.getAuthor().contains("Uncle Bob") || book.getAuthor().contains("Dale Carnegie") || book.getAuthor().contains("Paulo Coelho"))) {
                translator = "Nhiều dịch giả";
            }
            content = content.replace("${book.translator}", escapeHtml(translator));
            content = content.replace("${book.publishYear}", String.valueOf(book.getPublishYear()));
            content = content.replace("${book.pageCount}", String.valueOf(book.getPageCount()));
            content = content.replace("${book.weight}", String.valueOf(book.getWeight()));
            content = content.replace("${book.dimensions}", escapeHtml(book.getDimensions()));
            content = content.replace("${book.coverFormat}", escapeHtml(book.getCoverFormat()));
            content = content.replace("${book.price}", String.format(Locale.US, "%.0f", book.getPrice()));
            content = content.replace("${book.originalPrice}", String.format(Locale.US, "%.0f", book.getOriginalPrice()));
            content = content.replace("${book.formattedPrice}", escapeHtml(book.getFormattedPrice()));
            content = content.replace("${book.formattedOriginalPrice}", escapeHtml(book.getFormattedOriginalPrice()));
            content = content.replace("${book.category}", escapeHtml(book.getCategory()));
            content = content.replace("${book.image}", escapeAttr(book.getImage()));
            content = content.replace("${book.description}", book.getDescription() != null ? escapeHtml(book.getDescription()) : "");
            content = content.replace("${book.stock}", String.valueOf(book.getStock()));
            content = content.replace("${book.stockStatusClass}", book.isOutOfStock() ? "out-of-stock" : "in-stock");
            content = content.replace("${book.stockStatusText}", escapeHtml(book.getStockStatusText()));

            if (book.getReviewCount() <= 0) {
                content = content.replace("${book.rating}", "—");
                content = content.replace("(${book.reviewCount} đánh giá hợp lệ)", "(Hiện chưa có đánh giá nào)");
            } else {
                content = content.replace("${book.rating}", String.format(Locale.US, "%.1f", book.getRating()));
                content = content.replace("${book.reviewCount}", String.valueOf(book.getReviewCount()));
            }

            if (book.getOriginalPrice() > book.getPrice()) {
                String origPriceHtml = String.format(
                        "<span class=\"detail-price-original\">%s</span>\n<span class=\"detail-discount-badge\">-%d%%</span>",
                        escapeHtml(book.getFormattedOriginalPrice()),
                        book.getDiscountPercent()
                );
                content = content.replace("<!-- ${DETAIL_ORIGINAL_PRICE_HTML} -->", origPriceHtml);
            } else {
                content = content.replace("<!-- ${DETAIL_ORIGINAL_PRICE_HTML} -->", "");
            }

            // SẢN PHẨM NỔI BẬT (Ảnh 2)
            List<Book> featuredBooks = DataStore.getFeaturedBooks(4);
            StringBuilder fbHtml = new StringBuilder();
            for (Book fb : featuredBooks) {
                String badgeHtml = "";
                if (fb.isOutOfStock()) {
                    badgeHtml = "<span class=\"featured-badge badge-black\">Hết hàng</span>";
                } else if (fb.getDiscountPercent() > 0) {
                    badgeHtml = "<span class=\"featured-badge badge-red\">-" + fb.getDiscountPercent() + "%</span>";
                }
                String origPriceHtml = fb.getOriginalPrice() > fb.getPrice()
                        ? "<span class=\"featured-price-orig\">" + escapeHtml(fb.getFormattedOriginalPrice()) + "</span>"
                        : "";

                fbHtml.append(String.format(
                        "<div class=\"featured-book-item\" onclick=\"window.location.href='book?id=%d'\">\n" +
                        "    <div class=\"featured-thumb-wrap\">\n" +
                        "        <img src=\"%s\" alt=\"%s\" class=\"featured-thumb\" onerror=\"this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=500';\">\n" +
                        "        %s\n" +
                        "    </div>\n" +
                        "    <div class=\"featured-meta\">\n" +
                        "        <h4 class=\"featured-book-title\" title=\"%s\">%s</h4>\n" +
                        "        <div class=\"featured-price-row\">\n" +
                        "            <span class=\"featured-price-red\">%s</span>\n" +
                        "            %s\n" +
                        "        </div>\n" +
                        "    </div>\n" +
                        "</div>\n",
                        fb.getId(),
                        escapeAttr(fb.getImage()),
                        escapeAttr(fb.getTitle()),
                        badgeHtml,
                        escapeAttr(fb.getTitle()),
                        escapeHtml(fb.getTitle()),
                        escapeHtml(fb.getFormattedPrice()),
                        origPriceHtml
                ));
            }
            content = content.replace("<!-- ${FEATURED_PRODUCTS_HTML} -->", fbHtml.toString());

            // SẢN PHẨM LIÊN QUAN (Ảnh 3 - Đồng bộ chuẩn form thẻ sách với Trang chủ và Danh mục)
            List<Book> relatedBooks = DataStore.getRelatedBooks(book.getId(), book.getCategory(), 4);
            StringBuilder rbHtml = new StringBuilder();
            for (Book rb : relatedBooks) {
                String bestsellerBadge = rb.isBestSeller() ? "<span class=\"badge-tag badge-bestseller\">Bán chạy</span>" : "";
                String discountBadge = (rb.getDiscountPercent() > 0) 
                        ? "<span class=\"badge-tag badge-discount\">-" + rb.getDiscountPercent() + "%</span>" 
                        : "";
                String originalPriceHtml = (rb.getOriginalPrice() > 0 && rb.getOriginalPrice() > rb.getPrice()) 
                        ? "<span class=\"price-original\">" + rb.getFormattedOriginalPrice() + "</span>" 
                        : "";

                boolean outOfStock = rb.isOutOfStock();
                String stockBadge = outOfStock
                        ? "<span class=\"badge-tag badge-stock badge-outofstock\"><i class=\"fas fa-ban\"></i> Hết hàng</span>"
                        : "<span class=\"badge-tag badge-stock badge-instock\"><i class=\"fas fa-check\"></i> Còn " + rb.getStock() + "</span>";

                String cartButtonHtml = outOfStock
                        ? String.format("<button type=\"button\" class=\"btn-add-cart disabled\" onclick=\"notifyOutOfStock('%s')\" title=\"Sách đã hết hàng trong kho\"><i class=\"fas fa-bell\"></i></button>", escapeAttr(rb.getTitle()))
                        : String.format("<button type=\"button\" class=\"btn-add-cart\" onclick=\"addToCart(%d)\" title=\"Thêm vào giỏ\"><i class=\"fas fa-cart-plus\"></i></button>", rb.getId());

                String cardClasses = outOfStock ? "book-card is-out-of-stock" : "book-card";

                String rbRatingHtml = (rb.getReviewCount() <= 0)
                        ? "<span class=\"no-rating-text\"><i class=\"far fa-star\"></i> Hiện chưa có đánh giá nào</span>"
                        : String.format("<div class=\"book-rating-group\"><div class=\"stars\"><i class=\"fas fa-star\"></i> <span>%.1f</span></div>\n                <span class=\"review-count\">(%d đánh giá)</span></div>", rb.getRating(), rb.getReviewCount());

                rbHtml.append(String.format(
                        "<div class=\"%s\" data-id=\"%d\" data-code=\"%s\" data-title=\"%s\" data-author=\"%s\" data-publisher=\"%s\" data-price=\"%.0f\" data-original-price=\"%.0f\" data-formatted-price=\"%s\" data-category=\"%s\" data-stock=\"%d\" data-is-out-of-stock=\"%b\" data-promotion=\"%s\" data-image=\"%s\" data-desc=\"%s\" data-rating=\"%.1f\" data-review-count=\"%d\">\n" +
                        "    <div class=\"book-card-inner\">\n" +
                        "        <div class=\"book-cover-wrap\">\n" +
                        "            <img src=\"%s\" alt=\"%s\" class=\"book-cover\" loading=\"lazy\" onclick=\"goToBookDetail(%d)\" style=\"cursor: pointer;\" onerror=\"this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=500';\">\n" +
                        "            <div class=\"badge-container\">%s%s%s</div>\n" +
                        "            <div class=\"book-actions-overlay\">\n" +
                        "                <button type=\"button\" class=\"btn-quickview\" onclick=\"goToBookDetail(%d)\"><i class=\"fas fa-eye\"></i> Xem chi tiết</button>\n" +
                        "            </div>\n" +
                        "        </div>\n" +
                        "        <div class=\"book-info\">\n" +
                        "            <div class=\"book-meta-top\">\n" +
                        "                <span class=\"book-category\">%s</span>\n" +
                        "                <span class=\"book-code\" title=\"Mã sách: %s\"><i class=\"fas fa-barcode\"></i> %s</span>\n" +
                        "            </div>\n" +
                        "            <h3 class=\"book-title\" title=\"%s\" onclick=\"goToBookDetail(%d)\" style=\"cursor: pointer;\">%s</h3>\n" +
                        "            <p class=\"book-author\" title=\"Tác giả\"><i class=\"fas fa-feather-alt\"></i> %s</p>\n" +
                        "            <p class=\"book-publisher\" title=\"Nhà xuất bản\"><i class=\"fas fa-building-columns\"></i> %s</p>\n" +
                        "            <div class=\"book-rating-row\">\n" +
                        "                %s\n" +
                        "                <span class=\"stock-pill %s\">%s</span>\n" +
                        "            </div>\n" +
                        "            <div class=\"book-price-row\">\n" +
                        "                <div class=\"price-box\">\n" +
                        "                    <span class=\"price-current\">%s</span>\n" +
                        "                    %s\n" +
                        "                </div>\n" +
                        "                %s\n" +
                        "            </div>\n" +
                        "        </div>\n" +
                        "    </div>\n" +
                        "</div>\n",
                        cardClasses,
                        rb.getId(),
                        escapeAttr(rb.getCode()),
                        escapeAttr(rb.getTitle()),
                        escapeAttr(rb.getAuthor()),
                        escapeAttr(rb.getPublisher()),
                        rb.getPrice(),
                        rb.getOriginalPrice(),
                        escapeAttr(rb.getFormattedPrice()),
                        escapeAttr(rb.getCategory()),
                        rb.getStock(),
                        rb.isOutOfStock(),
                        escapeAttr(rb.getPromotion()),
                        escapeAttr(rb.getImage()),
                        escapeAttr(rb.getDescription()),
                        rb.getRating(),
                        rb.getReviewCount(),
                        escapeAttr(rb.getImage()),
                        escapeAttr(rb.getTitle()),
                        rb.getId(),
                        stockBadge,
                        bestsellerBadge,
                        discountBadge,
                        rb.getId(),
                        escapeHtml(rb.getCategory()),
                        escapeAttr(rb.getCode()),
                        escapeHtml(rb.getCode()),
                        escapeAttr(rb.getTitle()),
                        rb.getId(),
                        escapeHtml(rb.getTitle()),
                        escapeHtml(rb.getAuthor()),
                        escapeHtml(rb.getPublisher()),
                        rbRatingHtml,
                        rb.isOutOfStock() ? "stock-out" : "stock-in",
                        escapeHtml(rb.getStockStatusText()),
                        escapeHtml(rb.getFormattedPrice()),
                        originalPriceHtml,
                        cartButtonHtml
                ));
            }
            content = content.replace("<!-- ${RELATED_PRODUCTS_HTML} -->", rbHtml.toString());
        }

        content = content.replace("${searchKeyword}", "");
        return injectCurrentUserScript(content, user);
    }

    private static String renderCategoryPage(User user, String categoryName, String sortOrder) {
        List<String> cats = new ArrayList<>();
        if (categoryName != null && !categoryName.trim().isEmpty() && !"Tất cả".equalsIgnoreCase(categoryName.trim()) && !"Tất cả sách".equalsIgnoreCase(categoryName.trim())) {
            cats.add(categoryName.trim());
        }
        return renderCategoryPage(user, cats, Collections.emptyList(), Collections.emptyList(), null, null, sortOrder);
    }

    private static String renderCategoryPage(User user, List<String> selectedCategories, List<String> selectedAuthors, 
                                             List<String> selectedPublishers, Double minPrice, Double maxPrice, String sortOrder) {
        Path templatePath = WEBAPP_DIR.resolve("category.html");
        String content = "";
        try {
            content = Files.readString(templatePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            content = "<h1>Category Template Missing</h1>";
        }

        if (user != null) {
            String topbarAuth = String.format(
                    "<div class=\"topbar-auth-links\">" +
                    "    <span class=\"topbar-welcome\"><i class=\"fas fa-circle-user\"></i> Xin chào, <strong>%s</strong></span>" +
                    "    <span class=\"topbar-divider\">|</span>" +
                    "    <a href=\"logout\" class=\"topbar-auth-btn\"><i class=\"fas fa-arrow-right-from-bracket\"></i> ĐĂNG XUẤT</a>" +
                    "</div>",
                    escapeAttr(user.getFullName())
            );

            String headerAuth = String.format(
                    "<div class=\"user-dropdown\">\n" +
                    "    <button type=\"button\" class=\"user-profile-trigger\" id=\"userMenuTrigger\">\n" +
                    "        <img src=\"%s\" alt=\"Avatar\" class=\"user-avatar-img\" onerror=\"this.src='https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150';\">\n" +
                    "        <div class=\"user-meta\">\n" +
                    "            <div class=\"user-greeting\">Xin chào,</div>\n" +
                    "            <div class=\"user-fullname\">%s</div>\n" +
                    "        </div>\n" +
                    "        <span class=\"user-role-tag\">%s</span>\n" +
                    "        <i class=\"fas fa-chevron-down\" style=\"font-size: 11px; color: var(--text-muted); margin-left: 4px;\"></i>\n" +
                    "    </button>\n" +
                    "    <div class=\"user-menu-dropdown\" id=\"userMenuDropdown\">\n" +
                    "        <div class=\"dropdown-header-info\">\n" +
                    "            <div style=\"font-weight: 700; font-size: 13px; color: var(--primary);\">%s</div>\n" +
                    "            <div class=\"dropdown-email\">%s</div>\n" +
                    "        </div>\n" +
                    "        <a href=\"profile\" class=\"dropdown-item\">\n" +
                    "            <i class=\"fas fa-user-circle\"></i> Hồ sơ tài khoản\n" +
                    "        </a>\n" +
                    "        <a href=\"profile?tab=orders#orders\" class=\"dropdown-item\">\n" +
                    "            <i class=\"fas fa-box-archive\"></i> Đơn hàng của tôi\n" +
                    "        </a>\n" +
                    "        <a href=\"javascript:void(0)\" class=\"dropdown-item\" onclick=\"openWishlistFromMenu(event)\">\n" +
                    "            <i class=\"fas fa-heart\" style=\"color: #ef4444;\"></i> Danh sách yêu thích\n" +
                    "        </a>\n" +
                    "        <a href=\"logout\" class=\"dropdown-item logout\">\n" +
                    "            <i class=\"fas fa-arrow-right-from-bracket\"></i> Đăng xuất\n" +
                    "        </a>\n" +
                    "    </div>\n" +
                    "</div>",
                    escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""),
                    escapeAttr(user.getFullName()),
                    escapeAttr(user.getRole()),
                    escapeAttr(user.getFullName()),
                    escapeAttr(user.getEmail() != null ? user.getEmail() : "")
            );

            content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
            content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
            content = content.replace("${user.fullName}", escapeAttr(user.getFullName()));
            content = content.replace("${user.username}", escapeAttr(user.getUsername()));
            content = content.replace("${user.role}", escapeAttr(user.getRole()));
            content = content.replace("${user.avatar}", escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""));
            content = content.replace("${user.email}", escapeAttr(user.getEmail() != null ? user.getEmail() : ""));
        } else {
            String topbarAuth =
                    "<div class=\"topbar-auth-links\">" +
                    "    <span style=\"color: #cbd5e1;\"><i class=\"fas fa-truck-fast\"></i> Miễn phí vận chuyển từ 250.000 đ</span>" +
                    "</div>";

            String headerAuth =
                    "<div class=\"guest-auth-buttons\">\n" +
                    "    <a href=\"login\" class=\"btn-guest btn-guest-login\">\n" +
                    "        <i class=\"fas fa-arrow-right-to-bracket\"></i>\n" +
                    "        <span>Đăng Nhập</span>\n" +
                    "    </a>\n" +
                    "    <a href=\"register\" class=\"btn-guest btn-guest-register\">\n" +
                    "        <i class=\"fas fa-user-plus\"></i>\n" +
                    "        <span>Đăng Ký</span>\n" +
                    "    </a>\n" +
                    "</div>";

            content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
            content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
            content = content.replace("${user.fullName}", "Khách");
            content = content.replace("${user.username}", "guest");
            content = content.replace("${user.role}", "GUEST");
            content = content.replace("${user.avatar}", "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150");
            content = content.replace("${user.email}", "");
        }

        // Tạo danh sách checkbox Danh mục từ Database
        List<String> allCategories = DataStore.getCategories();
        StringBuilder catCbHtml = new StringBuilder();
        for (String c : allCategories) {
            if ("Tất cả".equalsIgnoreCase(c) || c.trim().isEmpty()) continue;
            boolean checked = selectedCategories != null && selectedCategories.contains(c);
            catCbHtml.append(String.format(
                    "<label class=\"filter-checkbox-item\">\n" +
                    "    <input type=\"checkbox\" name=\"categoryFilter\" value=\"%s\" %s>\n" +
                    "    <span class=\"custom-checkbox\"></span>\n" +
                    "    <span class=\"filter-label-text\">%s</span>\n" +
                    "</label>\n",
                    escapeAttr(c), checked ? "checked" : "", escapeHtml(c)
            ));
        }

        // Tạo danh sách checkbox Tác giả từ Database
        List<String> allAuthors = DataStore.getAuthors();
        StringBuilder authorCbHtml = new StringBuilder();
        for (String a : allAuthors) {
            if ("Tất cả".equalsIgnoreCase(a) || a.trim().isEmpty()) continue;
            boolean checked = selectedAuthors != null && selectedAuthors.contains(a);
            authorCbHtml.append(String.format(
                    "<label class=\"filter-checkbox-item\">\n" +
                    "    <input type=\"checkbox\" name=\"authorFilter\" value=\"%s\" %s>\n" +
                    "    <span class=\"custom-checkbox\"></span>\n" +
                    "    <span class=\"filter-label-text\">%s</span>\n" +
                    "</label>\n",
                    escapeAttr(a), checked ? "checked" : "", escapeHtml(a)
            ));
        }

        // Tạo danh sách checkbox Nhà xuất bản từ Database
        List<String> allPublishers = DataStore.getPublishers();
        StringBuilder pubCbHtml = new StringBuilder();
        for (String p : allPublishers) {
            if ("Tất cả".equalsIgnoreCase(p) || p.trim().isEmpty()) continue;
            boolean checked = selectedPublishers != null && selectedPublishers.contains(p);
            pubCbHtml.append(String.format(
                    "<label class=\"filter-checkbox-item\">\n" +
                    "    <input type=\"checkbox\" name=\"publisherFilter\" value=\"%s\" %s>\n" +
                    "    <span class=\"custom-checkbox\"></span>\n" +
                    "    <span class=\"filter-label-text\">%s</span>\n" +
                    "</label>\n",
                    escapeAttr(p), checked ? "checked" : "", escapeHtml(p)
            ));
        }

        // Tìm kiếm sách theo tiêu chí đa lựa chọn
        List<Book> books = DataStore.searchBooksMulti("", selectedCategories, selectedAuthors, selectedPublishers, minPrice, maxPrice, "all");

        // Sorting
        if ("bestseller".equalsIgnoreCase(sortOrder)) {
            books.sort((a, b) -> Boolean.compare(b.isBestSeller(), a.isBestSeller()));
        } else if ("price_asc".equalsIgnoreCase(sortOrder)) {
            books.sort(Comparator.comparingDouble(Book::getPrice));
        } else if ("price_desc".equalsIgnoreCase(sortOrder)) {
            books.sort((a, b) -> Double.compare(b.getPrice(), a.getPrice()));
        } else if ("rating".equalsIgnoreCase(sortOrder)) {
            books.sort((a, b) -> Double.compare(b.getRating(), a.getRating()));
        } else {
            books.sort((a, b) -> Integer.compare(b.getId(), a.getId()));
        }

        // Tiêu đề trang
        String categoryTitle = "Tất cả";
        if (selectedCategories != null && !selectedCategories.isEmpty()) {
            if (selectedCategories.size() == 1) {
                categoryTitle = selectedCategories.get(0);
            } else {
                categoryTitle = String.join(", ", selectedCategories);
            }
        }

        StringBuilder gridHtml = new StringBuilder();
        if (books.isEmpty()) {
            gridHtml.append(
                    "<div class=\"no-books-found\" style=\"grid-column: 1 / -1;\">\n" +
                    "    <div class=\"empty-icon-wrap\"><i class=\"fas fa-filter-circle-xmark\"></i></div>\n" +
                    "    <h3 class=\"empty-title\">Không tìm thấy sách phù hợp với bộ lọc</h3>\n" +
                    "    <p style=\"color: #64748b; font-size: 14px; margin-top: 6px;\">Vui lòng thử điều chỉnh hoặc xóa bớt các tiêu chí lọc để tìm thêm sách phù hợp.</p>\n" +
                    "    <div class=\"empty-action\" style=\"margin-top: 16px;\">\n" +
                    "        <button type=\"button\" class=\"btn-empty-reset\" onclick=\"resetCategoryFilter()\">\n" +
                    "            <i class=\"fas fa-rotate-left\"></i> Xóa bộ lọc\n" +
                    "        </button>\n" +
                    "    </div>\n" +
                    "</div>"
            );
        } else {
            for (Book b : books) {
                String bestsellerBadge = b.isBestSeller() ? "<span class=\"badge-tag badge-bestseller\">Bán chạy</span>" : "";
                String discountBadge = (b.getDiscountPercent() > 0) 
                        ? "<span class=\"badge-tag badge-discount\">-" + b.getDiscountPercent() + "%</span>" 
                        : "";
                String originalPriceHtml = (b.getOriginalPrice() > 0 && b.getOriginalPrice() > b.getPrice()) 
                        ? "<span class=\"price-original\">" + b.getFormattedOriginalPrice() + "</span>" 
                        : "";

                boolean outOfStock = b.isOutOfStock();
                String stockBadge = outOfStock
                        ? "<span class=\"badge-tag badge-stock badge-outofstock\"><i class=\"fas fa-ban\"></i> Hết hàng</span>"
                        : "<span class=\"badge-tag badge-stock badge-instock\"><i class=\"fas fa-check\"></i> Còn " + b.getStock() + "</span>";

                String cartButtonHtml = outOfStock
                        ? String.format("<button type=\"button\" class=\"btn-add-cart disabled\" onclick=\"notifyOutOfStock('%s')\" title=\"Sách đã hết hàng trong kho\"><i class=\"fas fa-bell\"></i></button>", escapeAttr(b.getTitle()))
                        : String.format("<button type=\"button\" class=\"btn-add-cart\" onclick=\"addToCart(%d)\" title=\"Thêm vào giỏ\"><i class=\"fas fa-cart-plus\"></i></button>", b.getId());

                String cardClasses = outOfStock ? "book-card is-out-of-stock" : "book-card";

                gridHtml.append(String.format(
                        "<div class=\"%s\" data-id=\"%d\" data-code=\"%s\" data-title=\"%s\" data-author=\"%s\" data-publisher=\"%s\" data-price=\"%.0f\" data-original-price=\"%.0f\" data-formatted-price=\"%s\" data-category=\"%s\" data-stock=\"%d\" data-is-out-of-stock=\"%b\" data-promotion=\"%s\" data-image=\"%s\" data-desc=\"%s\" data-rating=\"%.1f\">\n" +
                        "    <div class=\"book-card-inner\">\n" +
                        "        <div class=\"book-cover-wrap\">\n" +
                        "            <img src=\"%s\" alt=\"%s\" class=\"book-cover\" loading=\"lazy\" onclick=\"goToBookDetail(%d)\" style=\"cursor: pointer;\" onerror=\"this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=500';\">\n" +
                        "            <div class=\"badge-container\">%s%s%s</div>\n" +
                        "            <div class=\"book-actions-overlay\">\n" +
                        "                <button type=\"button\" class=\"btn-quickview\" onclick=\"goToBookDetail(%d)\"><i class=\"fas fa-eye\"></i> Xem chi tiết</button>\n" +
                        "            </div>\n" +
                        "        </div>\n" +
                        "        <div class=\"book-info\">\n" +
                        "            <div class=\"book-meta-top\">\n" +
                        "                <span class=\"book-category\">%s</span>\n" +
                        "                <span class=\"book-code\" title=\"Mã sách: %s\"><i class=\"fas fa-barcode\"></i> %s</span>\n" +
                        "            </div>\n" +
                        "            <h3 class=\"book-title\" title=\"%s\" onclick=\"goToBookDetail(%d)\" style=\"cursor: pointer;\">%s</h3>\n" +
                        "            <p class=\"book-author\" title=\"Tác giả\"><i class=\"fas fa-feather-alt\"></i> %s</p>\n" +
                        "            <p class=\"book-publisher\" title=\"Nhà xuất bản\"><i class=\"fas fa-building-columns\"></i> %s</p>\n" +
                        "            <div class=\"book-rating-row\">\n" +
                        "                <div class=\"book-rating-group\"><div class=\"stars\"><i class=\"fas fa-star\"></i> <span>%.1f</span></div>\n" +
                        "                <span class=\"review-count\">(%d đánh giá)</span></div>\n" +
                        "                <span class=\"stock-pill %s\">%s</span>\n" +
                        "            </div>\n" +
                        "            <div class=\"book-price-row\">\n" +
                        "                <div class=\"price-box\">\n" +
                        "                    <span class=\"price-current\">%s</span>\n" +
                        "                    %s\n" +
                        "                </div>\n" +
                        "                %s\n" +
                        "            </div>\n" +
                        "        </div>\n" +
                        "    </div>\n" +
                        "</div>\n",
                        cardClasses,
                        b.getId(),
                        escapeAttr(b.getCode()),
                        escapeAttr(b.getTitle()),
                        escapeAttr(b.getAuthor()),
                        escapeAttr(b.getPublisher()),
                        b.getPrice(),
                        b.getOriginalPrice(),
                        escapeAttr(b.getFormattedPrice()),
                        escapeAttr(b.getCategory()),
                        b.getStock(),
                        outOfStock,
                        escapeAttr(b.getPromotion()),
                        escapeAttr(b.getImage()),
                        escapeAttr(b.getDescription()),
                        b.getRating(),
                        b.getImage(),
                        escapeAttr(b.getTitle()),
                        b.getId(),
                        stockBadge,
                        bestsellerBadge,
                        discountBadge,
                        b.getId(),
                        escapeHtml(b.getCategory()),
                        escapeAttr(b.getCode()),
                        escapeHtml(b.getCode()),
                        escapeAttr(b.getTitle()),
                        b.getId(),
                        escapeHtml(b.getTitle()),
                        escapeHtml(b.getAuthor()),
                        escapeHtml(b.getPublisher()),
                        b.getRating(),
                        b.getReviewCount(),
                        outOfStock ? "stock-pill-empty" : "stock-pill-ok",
                        outOfStock ? "Hết hàng" : "Kho: " + b.getStock(),
                        b.getFormattedPrice(),
                        originalPriceHtml,
                        cartButtonHtml
                ));
            }
        }

        content = content.replace("<!-- ${CATEGORY_FILTER_CHECKBOXES} -->", catCbHtml.toString());
        content = content.replace("<!-- ${AUTHOR_FILTER_CHECKBOXES} -->", authorCbHtml.toString());
        content = content.replace("<!-- ${PUBLISHER_FILTER_CHECKBOXES} -->", pubCbHtml.toString());
        content = content.replace("${CATEGORY_TITLE}", escapeHtml(categoryTitle));
        content = content.replace("${bookCount}", String.valueOf(books.size()));
        content = content.replace("<!-- ${CATEGORY_BOOK_GRID} -->", gridHtml.toString());
        content = content.replace("${searchKeyword}", "");

        if (minPrice != null && minPrice > 0) {
            content = content.replace("id=\"filterPriceMin\"", "id=\"filterPriceMin\" value=\"" + String.format("%.0f", minPrice) + "\"");
        }
        if (maxPrice != null && maxPrice > 0) {
            content = content.replace("id=\"filterPriceMax\"", "id=\"filterPriceMax\" value=\"" + String.format("%.0f", maxPrice) + "\"");
        }

        // Set selected in dropdown
        String selectedSort = (sortOrder != null) ? sortOrder : "newest";
        content = content.replace("value=\"" + selectedSort + "\"", "value=\"" + selectedSort + "\" selected");

        return injectCurrentUserScript(content, user);
    }

    private static String renderHomePage(User user, List<Book> books, List<String> categories, String selectedCat, String keyword) {
        return renderHomePage(user, books, categories, DataStore.getAuthors(), DataStore.getPublishers(), DataStore.getPromotions(),
                selectedCat, "Tất cả", "Tất cả", null, null, "all", keyword);
    }

    private static String renderHomePage(User user, List<Book> books, List<String> categories, 
                                         List<String> authors, List<String> publishers, 
                                         List<DataStore.PromotionItem> promotions,
                                         String selectedCat, String selectedAuthor, String selectedPublisher, 
                                         Double selectedMinPrice, Double selectedMaxPrice, String selectedStockStatus, 
                                         String keyword) {
        Path templatePath = WEBAPP_DIR.resolve("home.html");
        String content = "";
        try {
            content = Files.readString(templatePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            content = "<h1>Home Template Missing</h1>";
        }

        // Top-bar Auth & Main Header Auth (Khách vãng lai vs Đã đăng nhập)
        if (user != null) {
            String topbarAuth = String.format(
                    "<div class=\"topbar-auth-links\">" +
                    "    <span class=\"topbar-welcome\"><i class=\"fas fa-circle-user\"></i> Xin chào, <strong>%s</strong></span>" +
                    "    <span class=\"topbar-divider\">|</span>" +
                    "    <a href=\"logout\" class=\"topbar-auth-btn\"><i class=\"fas fa-arrow-right-from-bracket\"></i> ĐĂNG XUẤT</a>" +
                    "</div>",
                    escapeAttr(user.getFullName())
            );

            String headerAuth = String.format(
                    "<div class=\"user-dropdown\">\n" +
                    "    <button type=\"button\" class=\"user-profile-trigger\" id=\"userMenuTrigger\">\n" +
                    "        <img src=\"%s\" alt=\"Avatar\" class=\"user-avatar-img\" onerror=\"this.src='https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150';\">\n" +
                    "        <div class=\"user-meta\">\n" +
                    "            <div class=\"user-greeting\">Xin chào,</div>\n" +
                    "            <div class=\"user-fullname\">%s</div>\n" +
                    "        </div>\n" +
                    "        <span class=\"user-role-tag\">%s</span>\n" +
                    "        <i class=\"fas fa-chevron-down\" style=\"font-size: 11px; color: var(--text-muted); margin-left: 4px;\"></i>\n" +
                    "    </button>\n" +
                    "    <div class=\"user-menu-dropdown\" id=\"userMenuDropdown\">\n" +
                    "        <div class=\"dropdown-header-info\">\n" +
                    "            <div style=\"font-weight: 700; font-size: 13px; color: var(--primary);\">%s</div>\n" +
                    "            <div class=\"dropdown-email\">%s</div>\n" +
                    "        </div>\n" +
                    "        <a href=\"profile\" class=\"dropdown-item\">\n" +
                    "            <i class=\"fas fa-user-circle\"></i> Hồ sơ tài khoản\n" +
                    "        </a>\n" +
                    "        <a href=\"profile?tab=orders#orders\" class=\"dropdown-item\">\n" +
                    "            <i class=\"fas fa-box-archive\"></i> Đơn hàng của tôi\n" +
                    "        </a>\n" +
                    "        <a href=\"javascript:void(0)\" class=\"dropdown-item\" onclick=\"openWishlistFromMenu(event)\">\n" +
                    "            <i class=\"fas fa-heart\" style=\"color: #ef4444;\"></i> Danh sách yêu thích\n" +
                    "        </a>\n" +
                    "        <a href=\"logout\" class=\"dropdown-item logout\">\n" +
                    "            <i class=\"fas fa-arrow-right-from-bracket\"></i> Đăng xuất\n" +
                    "        </a>\n" +
                    "    </div>\n" +
                    "</div>",
                    escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""),
                    escapeAttr(user.getFullName()),
                    escapeAttr(user.getRole()),
                    escapeAttr(user.getFullName()),
                    escapeAttr(user.getEmail() != null ? user.getEmail() : "")
            );

            content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
            content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
            content = content.replace("<!-- ${HERO_GREETING} -->", "thành viên <strong>" + escapeAttr(user.getFullName()) + "</strong>");
            content = content.replace("${user.fullName}", escapeAttr(user.getFullName()));
            content = content.replace("${user.username}", escapeAttr(user.getUsername()));
            content = content.replace("${user.role}", escapeAttr(user.getRole()));
            content = content.replace("${user.avatar}", escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""));
            content = content.replace("${user.email}", escapeAttr(user.getEmail() != null ? user.getEmail() : ""));
        } else {
            String topbarAuth =
                    "<div class=\"topbar-auth-links\">" +
                    "    <span style=\"color: #cbd5e1;\"><i class=\"fas fa-truck-fast\"></i> Miễn phí vận chuyển từ 250.000 đ</span>" +
                    "</div>";

            String headerAuth =
                    "<div class=\"guest-auth-buttons\">\n" +
                    "    <a href=\"login\" class=\"btn-guest btn-guest-login\">\n" +
                    "        <i class=\"fas fa-arrow-right-to-bracket\"></i>\n" +
                    "        <span>Đăng Nhập</span>\n" +
                    "    </a>\n" +
                    "    <a href=\"register\" class=\"btn-guest btn-guest-register\">\n" +
                    "        <i class=\"fas fa-user-plus\"></i>\n" +
                    "        <span>Đăng Ký</span>\n" +
                    "    </a>\n" +
                    "</div>";

            content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
            content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
            content = content.replace("<!-- ${HERO_GREETING} -->", "quý độc giả và thành viên mới");
            content = content.replace("${user.fullName}", "Khách");
            content = content.replace("${user.username}", "guest");
            content = content.replace("${user.role}", "GUEST");
            content = content.replace("${user.avatar}", "https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150");
            content = content.replace("${user.email}", "");
        }

        content = content.replace("${searchKeyword}", (keyword != null) ? keyword : "");

        // Render Categories Pills
        StringBuilder catHtml = new StringBuilder();
        for (String cat : categories) {
            boolean active = cat.equalsIgnoreCase(selectedCat);
            catHtml.append(String.format(
                    "<button type=\"button\" class=\"category-pill %s\" data-category=\"%s\">%s</button>",
                    active ? "active" : "",
                    escapeAttr(cat),
                    escapeHtml(cat)
            ));
        }
        content = content.replace("<!-- ${CATEGORY_PILLS} -->", catHtml.toString());

        // Render Authors Options
        StringBuilder authorOptionsHtml = new StringBuilder();
        for (String a : authors) {
            boolean sel = a.equalsIgnoreCase(selectedAuthor);
            authorOptionsHtml.append(String.format("<option value=\"%s\" %s>%s</option>",
                    escapeAttr(a), sel ? "selected" : "", escapeHtml(a)));
        }
        content = content.replace("<!-- ${AUTHOR_OPTIONS} -->", authorOptionsHtml.toString());

        // Render Publishers Options
        StringBuilder pubOptionsHtml = new StringBuilder();
        for (String p : publishers) {
            boolean sel = p.equalsIgnoreCase(selectedPublisher);
            pubOptionsHtml.append(String.format("<option value=\"%s\" %s>%s</option>",
                    escapeAttr(p), sel ? "selected" : "", escapeHtml(p)));
        }
        content = content.replace("<!-- ${PUBLISHER_OPTIONS} -->", pubOptionsHtml.toString());

        content = content.replace("<!-- ${PROMOTIONS_BANNER} -->", "");

        // Render Book Cards
        StringBuilder booksHtml = new StringBuilder();
        if (books.isEmpty()) {
            booksHtml.append(
                    "<div class=\"no-books-found\">\n" +
                    "    <div class=\"empty-icon-wrap\"><i class=\"fas fa-book-open\"></i></div>\n" +
                    "    <h3 class=\"empty-title\">Không có sách phù hợp với tiêu chí đã chọn</h3>\n" +
                    "    <div class=\"empty-ai-suggestion\">\n" +
                    "        <div class=\"empty-ai-msg\" onclick=\"openChatbot('Gợi ý sách cho tôi')\">\n" +
                    "            <i class=\"fas fa-robot ai-robot-icon\"></i>\n" +
                    "            <span>Gợi ý: Bạn có thể tìm kiếm bằng Chatbot AI!</span>\n" +
                    "        </div>\n" +
                    "        <div class=\"empty-ai-action\">\n" +
                    "            <button type=\"button\" class=\"btn-empty-ai\" onclick=\"openChatbot('Gợi ý cho tôi các cuốn sách đang được yêu thích nhất')\">\n" +
                    "                <i class=\"fas fa-comments\"></i> Hỏi Chatbot AI ngay\n" +
                    "            </button>\n" +
                    "            <button type=\"button\" class=\"btn-empty-reset\" onclick=\"resetAllFilters()\">\n" +
                    "                <i class=\"fas fa-rotate-left\"></i> Đặt lại bộ lọc\n" +
                    "            </button>\n" +
                    "        </div>\n" +
                    "    </div>\n" +
                    "</div>"
            );
        } else {
            for (Book b : books) {
                String bestsellerBadge = b.isBestSeller() ? "<span class=\"badge-tag badge-bestseller\">Bán chạy</span>" : "";
                String discountBadge = (b.getDiscountPercent() > 0) 
                        ? "<span class=\"badge-tag badge-discount\">-" + b.getDiscountPercent() + "%</span>" 
                        : "";
                String originalPriceHtml = (b.getOriginalPrice() > 0) 
                        ? "<span class=\"price-original\">" + b.getFormattedOriginalPrice() + "</span>" 
                        : "";

                boolean outOfStock = b.isOutOfStock();
                String stockBadge = outOfStock
                        ? "<span class=\"badge-tag badge-stock badge-outofstock\"><i class=\"fas fa-ban\"></i> Hết hàng</span>"
                        : "<span class=\"badge-tag badge-stock badge-instock\"><i class=\"fas fa-check\"></i> Còn " + b.getStock() + "</span>";

                String cartButtonHtml = outOfStock
                        ? String.format("<button type=\"button\" class=\"btn-add-cart disabled\" onclick=\"notifyOutOfStock('%s')\" title=\"Sách đã hết hàng trong kho\"><i class=\"fas fa-bell\"></i></button>", escapeAttr(b.getTitle()))
                        : String.format("<button type=\"button\" class=\"btn-add-cart\" onclick=\"addToCart(%d)\" title=\"Thêm vào giỏ\"><i class=\"fas fa-cart-plus\"></i></button>", b.getId());

                String cardClasses = outOfStock ? "book-card is-out-of-stock" : "book-card";

                String ratingHtml = (b.getReviewCount() <= 0)
                        ? "<span class=\"no-rating-text\"><i class=\"far fa-star\"></i> Hiện chưa có đánh giá nào</span>"
                        : String.format("<div class=\"book-rating-group\"><div class=\"stars\"><i class=\"fas fa-star\"></i> <span>%.1f</span></div>\n                <span class=\"review-count\">(%d đánh giá)</span></div>", b.getRating(), b.getReviewCount());

                booksHtml.append(String.format(
                        "<div class=\"%s\" data-id=\"%d\" data-code=\"%s\" data-title=\"%s\" data-author=\"%s\" data-publisher=\"%s\" data-price=\"%.0f\" data-original-price=\"%.0f\" data-formatted-price=\"%s\" data-category=\"%s\" data-stock=\"%d\" data-is-out-of-stock=\"%b\" data-promotion=\"%s\" data-image=\"%s\" data-desc=\"%s\" data-rating=\"%.1f\" data-review-count=\"%d\">\n" +
                        "    <div class=\"book-card-inner\">\n" +
                        "        <div class=\"book-cover-wrap\">\n" +
                        "            <img src=\"%s\" alt=\"%s\" class=\"book-cover\" loading=\"lazy\" onclick=\"goToBookDetail(%d)\" style=\"cursor: pointer;\" onerror=\"this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=500';\">\n" +
                        "            <div class=\"badge-container\">%s%s%s</div>\n" +
                        "            <div class=\"book-actions-overlay\">\n" +
                        "                <button type=\"button\" class=\"btn-quickview\" onclick=\"goToBookDetail(%d)\"><i class=\"fas fa-eye\"></i> Xem chi tiết</button>\n" +
                        "            </div>\n" +
                        "        </div>\n" +
                        "        <div class=\"book-info\">\n" +
                        "            <div class=\"book-meta-top\">\n" +
                        "                <span class=\"book-category\">%s</span>\n" +
                        "                <span class=\"book-code\" title=\"Mã sách: %s\"><i class=\"fas fa-barcode\"></i> %s</span>\n" +
                        "            </div>\n" +
                        "            <h3 class=\"book-title\" title=\"%s\" onclick=\"goToBookDetail(%d)\" style=\"cursor: pointer;\">%s</h3>\n" +
                        "            <p class=\"book-author\" title=\"Tác giả\"><i class=\"fas fa-feather-alt\"></i> %s</p>\n" +
                        "            <p class=\"book-publisher\" title=\"Nhà xuất bản\"><i class=\"fas fa-building-columns\"></i> %s</p>\n" +
                        "            <div class=\"book-rating-row\">\n" +
                        "                %s\n" +
                        "                <span class=\"stock-pill %s\">%s</span>\n" +
                        "            </div>\n" +
                        "            <div class=\"book-price-row\">\n" +
                        "                <div class=\"price-box\">\n" +
                        "                    <span class=\"price-current\">%s</span>\n" +
                        "                    %s\n" +
                        "                </div>\n" +
                        "                %s\n" +
                        "            </div>\n" +
                        "        </div>\n" +
                        "    </div>\n" +
                        "</div>\n",
                        cardClasses,
                        b.getId(),
                        escapeAttr(b.getCode()),
                        escapeAttr(b.getTitle()),
                        escapeAttr(b.getAuthor()),
                        escapeAttr(b.getPublisher()),
                        b.getPrice(),
                        b.getOriginalPrice(),
                        escapeAttr(b.getFormattedPrice()),
                        escapeAttr(b.getCategory()),
                        b.getStock(),
                        outOfStock,
                        escapeAttr(b.getPromotion()),
                        escapeAttr(b.getImage()),
                        escapeAttr(b.getDescription()),
                        b.getRating(),
                        b.getReviewCount(),
                        b.getImage(),
                        escapeAttr(b.getTitle()),
                        b.getId(),
                        stockBadge,
                        bestsellerBadge,
                        discountBadge,
                        b.getId(),
                        escapeHtml(b.getCategory()),
                        escapeAttr(b.getCode()),
                        escapeHtml(b.getCode()),
                        escapeAttr(b.getTitle()),
                        b.getId(),
                        escapeHtml(b.getTitle()),
                        escapeHtml(b.getAuthor()),
                        escapeHtml(b.getPublisher()),
                        ratingHtml,
                        outOfStock ? "stock-pill-empty" : "stock-pill-ok",
                        outOfStock ? "Hết hàng" : "Kho: " + b.getStock(),
                        b.getFormattedPrice(),
                        originalPriceHtml,
                        cartButtonHtml
                ));
            }
        }
        content = content.replace("<!-- ${BOOK_GRID} -->", booksHtml.toString());
        content = content.replace("${bookCount}", String.valueOf(books.size()));

        return injectCurrentUserScript(content, user);
    }

    // ====================== UTILITY FUNCTIONS ======================

    private static String injectCurrentUserScript(String content, User user) {
        if (content == null) return "";
        String script = "<script>\n" +
                "  window.CURRENT_USER = " + (user != null 
                    ? String.format("{\"username\":%s,\"fullName\":%s,\"role\":%s,\"email\":%s}", 
                        escapeJson(user.getUsername()), 
                        escapeJson(user.getFullName()), 
                        escapeJson(user.getRole()),
                        escapeJson(user.getEmail() != null ? user.getEmail() : ""))
                    : "null") + ";\n" +
                "</script>";
        if (content.contains("</head>")) {
            return content.replace("</head>", script + "\n</head>");
        }
        return script + "\n" + content;
    }

    private static User getAuthenticatedUser(HttpExchange exchange) {
        String token = getSessionToken(exchange);
        if (token != null && activeSessions.containsKey(token)) {
            String username = activeSessions.get(token);
            User u = DataStore.findUser(username);
            if (u != null && "LOCKED".equalsIgnoreCase(u.getStatus())) {
                activeSessions.remove(token);
                return null;
            }
            return u;
        }
        return null;
    }

    private static String getSessionToken(HttpExchange exchange) {
        List<String> cookies = exchange.getRequestHeaders().get("Cookie");
        if (cookies != null) {
            for (String cookieHeader : cookies) {
                String[] pairs = cookieHeader.split(";");
                for (String pair : pairs) {
                    String[] kv = pair.trim().split("=", 2);
                    if (kv.length == 2 && "BOOKSTORE_SESSION".equals(kv[0].trim())) {
                        return kv[1].trim();
                    }
                }
            }
        }
        return null;
    }

    private static Map<String, String> parseFormData(HttpExchange exchange) throws IOException {
        InputStream is = exchange.getRequestBody();
        String body = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        return parseQueryString(body);
    }

    private static Map<String, String> parseQueryString(String qs) {
        Map<String, String> map = new HashMap<>();
        if (qs == null || qs.isEmpty()) return map;
        String[] pairs = qs.split("&");
        for (String pair : pairs) {
            String[] kv = pair.split("=", 2);
            String key = URLDecoder.decode(kv[0], StandardCharsets.UTF_8);
            String val = kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "";
            map.put(key, val);
        }
        return map;
    }

    private static Map<String, List<String>> parseQueryStringMulti(String qs) {
        Map<String, List<String>> map = new HashMap<>();
        if (qs == null || qs.isEmpty()) return map;
        String[] pairs = qs.split("&");
        for (String pair : pairs) {
            String[] kv = pair.split("=", 2);
            String key = URLDecoder.decode(kv[0], StandardCharsets.UTF_8);
            String val = kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "";
            map.computeIfAbsent(key, k -> new ArrayList<>()).add(val);
        }
        return map;
    }

    private static void redirect(HttpExchange exchange, String location) throws IOException {
        exchange.getResponseHeaders().set("Location", location);
        exchange.sendResponseHeaders(302, -1);
    }

    private static void sendResponse(HttpExchange exchange, int status, String contentType, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        OutputStream os = exchange.getResponseBody();
        os.write(bytes);
        os.close();
    }

    private static String getMimeType(String filename) {
        String lower = filename.toLowerCase();
        if (lower.endsWith(".css")) return "text/css; charset=UTF-8";
        if (lower.endsWith(".js")) return "application/javascript; charset=UTF-8";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".ico")) return "image/x-icon";
        if (lower.endsWith(".json")) return "application/json; charset=UTF-8";
        return "text/html; charset=UTF-8";
    }

    private static String escapeHtml(String input) {
        if (input == null) return "";
        return input.replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;");
    }

    private static String escapeAttr(String input) {
        if (input == null) return "";
        return input.replace("&", "&amp;")
                    .replace("\"", "&quot;")
                    .replace("'", "&#39;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;");
    }

    private static String escapeJson(String input) {
        if (input == null) return "\"\"";
        StringBuilder sb = new StringBuilder("\"");
        for (char c : input.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < ' ') {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append("\"");
        return sb.toString();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // BEST SELLER PAGE
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Phục vụ trang HTML Sách Bán Chạy (/bestseller)
     */
    static class BestSellerHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/bestseller/css/") || path.startsWith("/bestseller/js/") || path.startsWith("/bestseller/images/")) {
                new StaticFileHandler().handle(exchange);
                return;
            }

            User user = getAuthenticatedUser(exchange);

            Path templatePath = WEBAPP_DIR.resolve("bestseller.html");
            String content;
            try {
                content = Files.readString(templatePath, StandardCharsets.UTF_8);
            } catch (IOException e) {
                content = "<h1>bestseller.html not found</h1>";
            }

            if (user != null) {
                // ── Auth header (logged-in user) ──────────────────────────────────
                String topbarAuth = String.format(
                        "<div class=\"topbar-auth-links\">" +
                        "    <span class=\"topbar-welcome\"><i class=\"fas fa-circle-user\"></i> Xin chào, <strong>%s</strong></span>" +
                        "    <span class=\"topbar-divider\">|</span>" +
                        "    <a href=\"logout\" class=\"topbar-auth-btn\"><i class=\"fas fa-arrow-right-from-bracket\"></i> ĐĂNG XUẤT</a>" +
                        "</div>",
                        escapeAttr(user.getFullName())
                );

                String headerAuth = String.format(
                        "<div class=\"user-dropdown\">\n" +
                        "    <button type=\"button\" class=\"user-profile-trigger\" id=\"userMenuTrigger\">\n" +
                        "        <img src=\"%s\" alt=\"Avatar\" class=\"user-avatar-img\" onerror=\"this.src='https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150';\">\n" +
                        "        <div class=\"user-meta\">\n" +
                        "            <div class=\"user-greeting\">Xin chào,</div>\n" +
                        "            <div class=\"user-fullname\">%s</div>\n" +
                        "        </div>\n" +
                        "        <span class=\"user-role-tag\">%s</span>\n" +
                        "        <i class=\"fas fa-chevron-down\" style=\"font-size: 11px; color: var(--text-muted); margin-left: 4px;\"></i>\n" +
                        "    </button>\n" +
                        "    <div class=\"user-menu-dropdown\" id=\"userMenuDropdown\">\n" +
                        "        <div class=\"dropdown-header-info\">\n" +
                        "            <div style=\"font-weight: 700; font-size: 13px; color: var(--primary);\">%s</div>\n" +
                        "            <div class=\"dropdown-email\">%s</div>\n" +
                        "        </div>\n" +
                        "        <a href=\"profile\" class=\"dropdown-item\">\n" +
                        "            <i class=\"fas fa-user-circle\"></i> Hồ sơ tài khoản\n" +
                        "        </a>\n" +
                        "        <a href=\"profile?tab=orders#orders\" class=\"dropdown-item\">\n" +
                        "            <i class=\"fas fa-box-archive\"></i> Đơn hàng của tôi\n" +
                        "        </a>\n" +
                        "        <a href=\"javascript:void(0)\" class=\"dropdown-item\" onclick=\"openWishlistFromMenu(event)\">\n" +
                        "            <i class=\"fas fa-heart\" style=\"color: #ef4444;\"></i> Danh sách yêu thích\n" +
                        "        </a>\n" +
                        "        <a href=\"logout\" class=\"dropdown-item logout\">\n" +
                        "            <i class=\"fas fa-arrow-right-from-bracket\"></i> Đăng xuất\n" +
                        "        </a>\n" +
                        "    </div>\n" +
                        "</div>",
                        escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""),
                        escapeAttr(user.getFullName()),
                        escapeAttr(user.getRole()),
                        escapeAttr(user.getFullName()),
                        escapeAttr(user.getEmail() != null ? user.getEmail() : "")
                );

                content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
                content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
                content = content.replace("${user.fullName}", escapeAttr(user.getFullName()));
                content = content.replace("${user.username}", escapeAttr(user.getUsername()));
                content = content.replace("${user.role}", escapeAttr(user.getRole()));
                content = content.replace("${user.avatar}", escapeAttr(user.getAvatar() != null ? user.getAvatar() : ""));
                content = content.replace("${user.email}", escapeAttr(user.getEmail() != null ? user.getEmail() : ""));
            } else {
                String topbarAuth =
                        "<div class=\"topbar-auth-links\">" +
                        "    <span style=\"color: #cbd5e1;\"><i class=\"fas fa-truck-fast\"></i> Miễn phí vận chuyển từ 250.000 đ</span>" +
                        "</div>";

                String headerAuth =
                        "<div class=\"guest-auth-buttons\">\n" +
                        "    <a href=\"login\" class=\"btn-guest btn-guest-login\">\n" +
                        "        <i class=\"fas fa-arrow-right-to-bracket\"></i>\n" +
                        "        <span>Đăng Nhập</span>\n" +
                        "    </a>\n" +
                        "    <a href=\"register\" class=\"btn-guest btn-guest-register\">\n" +
                        "        <i class=\"fas fa-user-plus\"></i>\n" +
                        "        <span>Đăng Ký</span>\n" +
                        "    </a>\n" +
                        "</div>";

                content = content.replace("<!-- ${TOPBAR_AUTH} -->", topbarAuth);
                content = content.replace("<!-- ${HEADER_AUTH} -->", headerAuth);
                content = content.replace("${user.fullName}", "");
                content = content.replace("${user.username}", "");
                content = content.replace("${user.role}", "");
                content = content.replace("${user.avatar}", "");
                content = content.replace("${user.email}", "");
            }

            content = content.replace("${searchKeyword}", "");
            content = injectCurrentUserScript(content, user);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", content);
        }
    }

    /**
     * API JSON: Danh sách sách bán chạy với bộ lọc + phân trang
     * GET /api/bestseller?category=&author=&publisher=&minPrice=&maxPrice=&sort=bestseller&page=1&pageSize=12
     */
    static class ApiBestSellerHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String query = exchange.getRequestURI().getQuery();
            Map<String, String> qp = (query != null) ? parseQueryString(query) : new HashMap<>();

            String category  = qp.getOrDefault("category", "");
            String author    = qp.getOrDefault("author", "");
            String publisher = qp.getOrDefault("publisher", "");
            String sort      = qp.getOrDefault("sort", "bestseller");
            Double minPrice  = null;
            Double maxPrice  = null;
            int page         = 1;
            int pageSize     = 12;

            try { minPrice  = Double.parseDouble(qp.get("minPrice")); }  catch (Exception ignored) {}
            try { maxPrice  = Double.parseDouble(qp.get("maxPrice")); }  catch (Exception ignored) {}
            try { page      = Math.max(1, Integer.parseInt(qp.get("page"))); }     catch (Exception ignored) {}
            try { pageSize  = Math.max(1, Integer.parseInt(qp.get("pageSize"))); } catch (Exception ignored) {}

            // Load all best-seller data (sorted by soldCount DESC by default)
            List<DataStore.BestSellerBook> all = DataStore.getBestSellerBooks();

            // ── Filter ───────────────────────────────────────────────────────
            List<DataStore.BestSellerBook> filtered = new ArrayList<>();
            for (DataStore.BestSellerBook bs : all) {
                Book b = bs.book;
                if (!category.isEmpty() && !"Tất cả".equals(category)
                        && !category.equalsIgnoreCase(b.getCategory())) continue;
                if (!author.isEmpty() && !"Tất cả".equals(author)
                        && !author.equalsIgnoreCase(b.getAuthor())) continue;
                if (!publisher.isEmpty() && !"Tất cả".equals(publisher)
                        && !publisher.equalsIgnoreCase(b.getPublisher())) continue;
                if (minPrice != null && b.getPrice() < minPrice) continue;
                if (maxPrice != null && b.getPrice() > maxPrice) continue;
                filtered.add(bs);
            }

            // ── Sort ─────────────────────────────────────────────────────────
            if ("price_asc".equalsIgnoreCase(sort)) {
                filtered.sort((a, x) -> Double.compare(a.book.getPrice(), x.book.getPrice()));
            } else if ("price_desc".equalsIgnoreCase(sort)) {
                filtered.sort((a, x) -> Double.compare(x.book.getPrice(), a.book.getPrice()));
            } else if ("rating".equalsIgnoreCase(sort)) {
                filtered.sort((a, x) -> Double.compare(x.book.getRating(), a.book.getRating()));
            } else if ("newest".equalsIgnoreCase(sort)) {
                filtered.sort((a, x) -> Integer.compare(x.book.getId(), a.book.getId()));
            }
            // "bestseller" (default) already sorted by soldCount DESC from DataStore

            // ── Paginate ─────────────────────────────────────────────────────
            int total      = filtered.size();
            int totalPages = (int) Math.ceil((double) total / pageSize);
            int from       = Math.min((page - 1) * pageSize, total);
            int to         = Math.min(from + pageSize, total);
            List<DataStore.BestSellerBook> pageItems = filtered.subList(from, to);

            // ── Rank: position in sorted-by-soldCount list ────────────────────
            // Build a map bookId -> rank from the original "bestseller" ordering
            Map<Integer, Integer> rankMap = new HashMap<>();
            if ("bestseller".equalsIgnoreCase(sort)) {
                for (int i = 0; i < filtered.size(); i++) {
                    rankMap.put(filtered.get(i).book.getId(), i + 1);
                }
            } else {
                // Rank still based on global bestseller order (all list)
                for (int i = 0; i < all.size(); i++) {
                    rankMap.put(all.get(i).book.getId(), i + 1);
                }
            }

            // ── Build JSON ────────────────────────────────────────────────────
            StringBuilder sb = new StringBuilder();
            sb.append("{\"success\":true,\"books\":[");
            for (int i = 0; i < pageItems.size(); i++) {
                DataStore.BestSellerBook bs = pageItems.get(i);
                Book b = bs.book;
                int rank = rankMap.getOrDefault(b.getId(), 0);
                if (i > 0) sb.append(",");
                sb.append(String.format(
                    "{\"id\":%d,\"title\":%s,\"author\":%s,\"publisher\":%s,\"category\":%s," +
                    "\"price\":%.0f,\"originalPrice\":%.0f,\"discountPercent\":%d," +
                    "\"image\":%s,\"stock\":%d,\"rating\":%.1f,\"reviewCount\":%d," +
                    "\"soldCount\":%d,\"isBestSeller\":%b,\"rank\":%d}",
                    b.getId(),
                    escapeJson(b.getTitle()),
                    escapeJson(b.getAuthor()),
                    escapeJson(b.getPublisher()),
                    escapeJson(b.getCategory()),
                    b.getPrice(),
                    b.getOriginalPrice(),
                    b.getDiscountPercent(),
                    escapeJson(b.getImage()),
                    b.getStock(),
                    b.getRating(),
                    b.getReviewCount(),
                    bs.soldCount,
                    b.isBestSeller(),
                    rank
                ));
            }
            sb.append(String.format("],\"total\":%d,\"page\":%d,\"pageSize\":%d,\"totalPages\":%d}",
                    total, page, pageSize, totalPages));

            sendResponse(exchange, 200, "application/json; charset=UTF-8", sb.toString());
        }
    }

    /**
     * Trang xem trực quan dữ liệu MySQL trực tiếp trên trình duyệt
     */
    static class DatabaseViewerHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            StringBuilder html = new StringBuilder();
            html.append("<!DOCTYPE html><html lang=\"vi\"><head><meta charset=\"UTF-8\">");
            html.append("<title>Cơ Sở Dữ Liệu MySQL - Bookora</title>");
            html.append("<style>");
            html.append("body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background: #f8fafc; color: #0f172a; padding: 30px; }");
            html.append(".container { max-width: 1000px; margin: 0 auto; }");
            html.append(".header { background: #1e1b4b; color: white; padding: 24px; border-radius: 12px; margin-bottom: 24px; }");
            html.append(".badge { display: inline-block; padding: 4px 10px; border-radius: 99px; font-weight: bold; font-size: 12px; background: #10b981; color: white; margin-left: 10px; }");
            html.append(".card { background: white; border-radius: 12px; padding: 24px; box-shadow: 0 4px 12px rgba(0,0,0,0.05); margin-bottom: 24px; border: 1px solid #e2e8f0; }");
            html.append("h2 { color: #1e1b4b; font-size: 20px; margin-bottom: 16px; display: flex; align-items: center; justify-content: space-between; }");
            html.append("table { width: 100%; border-collapse: collapse; margin-top: 10px; font-size: 14px; }");
            html.append("th, td { padding: 12px 14px; text-align: left; border-bottom: 1px solid #e2e8f0; }");
            html.append("th { background: #f1f5f9; color: #475569; font-weight: 700; }");
            html.append("tr:hover { background: #f8fafc; }");
            html.append(".role-admin { background: #fee2e2; color: #b91c1c; padding: 2px 8px; border-radius: 6px; font-weight: 700; font-size: 11px; }");
            html.append(".role-cust { background: #e0e7ff; color: #4338ca; padding: 2px 8px; border-radius: 6px; font-weight: 700; font-size: 11px; }");
            html.append(".btn { display: inline-block; background: #d97706; color: white; text-decoration: none; padding: 8px 16px; border-radius: 8px; font-weight: 600; margin-top: 10px; }");
            html.append("</style></head><body><div class=\"container\">");

            html.append("<div class=\"header\">");
            html.append("<h1>🗄️ Dữ Liệu Cơ Sở Dữ Liệu MySQL: web_bookora <span class=\"badge\">ĐÃ KẾT NỐI</span></h1>");
            html.append("<p style=\"color: #cbd5e1; margin-top: 6px;\">Host: 127.0.0.1:3306 | User: root | Database: web_bookora</p>");
            html.append("<div style=\"margin-top: 14px;\"><a href=\"/login\" class=\"btn\">⬅️ Quay lại trang Đăng nhập</a></div>");
            html.append("</div>");

            // Bảng Users
            html.append("<div class=\"card\">");
            html.append("<h2>👥 Bảng `users` (Danh sách tài khoản)</h2>");
            html.append("<table><thead><tr><th>ID</th><th>Tên đăng nhập (username)</th><th>Mật khẩu (password)</th><th>Họ và tên</th><th>Email</th><th>Vai trò (role)</th></tr></thead><tbody>");
            
            try (java.sql.Connection conn = com.bookstore.data.DBContext.getConnection();
                 java.sql.PreparedStatement ps = conn.prepareStatement("SELECT id, username, password, full_name, email, role FROM users ORDER BY id ASC");
                 java.sql.ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String roleClass = "ADMIN".equalsIgnoreCase(rs.getString("role")) ? "role-admin" : "role-cust";
                    html.append(String.format("<tr><td>%d</td><td><strong>%s</strong></td><td><code>%s</code></td><td>%s</td><td>%s</td><td><span class=\"%s\">%s</span></td></tr>",
                            rs.getInt("id"),
                            escapeHtml(rs.getString("username")),
                            escapeHtml(rs.getString("password")),
                            escapeHtml(rs.getString("full_name")),
                            escapeHtml(rs.getString("email")),
                            roleClass,
                            escapeHtml(rs.getString("role"))
                    ));
                }
            } catch (java.sql.SQLException e) {
                html.append("<tr><td colspan=\"6\" style=\"color: red;\">Lỗi truy vấn users: ").append(e.getMessage()).append("</td></tr>");
            }
            html.append("</tbody></table></div>");

            // Bảng Books
            html.append("<div class=\"card\">");
            html.append("<h2>📚 Bảng `books` (Danh mục sách)</h2>");
            html.append("<table><thead><tr><th>ID</th><th>Tên sách</th><th>Tác giả</th><th>Thể loại</th><th>Giá bán</th><th>Đánh giá</th></tr></thead><tbody>");
            List<Book> books = DataStore.getAllBooks();
            for (Book b : books) {
                html.append(String.format("<tr><td>%d</td><td><strong>%s</strong></td><td>%s</td><td>%s</td><td style=\"color: #d97706; font-weight: bold;\">%s</td><td>★ %.1f</td></tr>",
                        b.getId(),
                        escapeHtml(b.getTitle()),
                        escapeHtml(b.getAuthor()),
                        escapeHtml(b.getCategory()),
                        escapeHtml(b.getFormattedPrice()),
                        b.getRating()
                ));
            }
            html.append("</tbody></table></div>");

            html.append("</div></body></html>");
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html.toString());
        }
    }
}
