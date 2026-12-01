import java.sql.*;

public class CreateNotificationTables {
    public static void main(String[] args) {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        
        String sqlCreateNotify = "CREATE TABLE IF NOT EXISTS thong_bao_admin ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, "
                + "title VARCHAR(255) NOT NULL, "
                + "message TEXT NOT NULL, "
                + "type VARCHAR(50) NOT NULL, " // ORDER_NEW, ORDER_CANCEL, REVIEW_NEW, CONTACT_NEW, STOCK_LOW, STOCK_OUT
                + "reference_id VARCHAR(100), " // mã đơn hoặc book_id hoặc review_id
                + "link VARCHAR(255), " // /admin/orders?orderCode=DH... hoặc /admin/books?bookId=...
                + "is_read TINYINT(1) DEFAULT 0, " // Trạng thái đọc mặc định
                + "created_at DATETIME DEFAULT CURRENT_TIMESTAMP, "
                + "INDEX idx_type (type), "
                + "INDEX idx_is_read (is_read), "
                + "INDEX idx_created_at (created_at)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;";

        String sqlCreateNotifyRead = "CREATE TABLE IF NOT EXISTS thong_bao_admin_read ("
                + "id INT AUTO_INCREMENT PRIMARY KEY, "
                + "notification_id INT NOT NULL, "
                + "username VARCHAR(50) NOT NULL, "
                + "read_at DATETIME DEFAULT CURRENT_TIMESTAMP, "
                + "UNIQUE KEY uq_notify_user (notification_id, username), "
                + "FOREIGN KEY (notification_id) REFERENCES thong_bao_admin(id) ON DELETE CASCADE"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;";

        try (Connection conn = DriverManager.getConnection(url, "root", "");
             Statement stmt = conn.createStatement()) {
            stmt.execute(sqlCreateNotify);
            stmt.execute(sqlCreateNotifyRead);
            System.out.println("✅ Đã tạo thành công bảng thong_bao_admin và thong_bao_admin_read!");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}