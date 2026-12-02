import java.sql.*;
public class AlterDanhGiaTable {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        try (Connection c = DriverManager.getConnection(url, "root", "");
             Statement s = c.createStatement()) {
            try {
                s.executeUpdate("ALTER TABLE danh_gia ADD COLUMN images TEXT DEFAULT NULL AFTER content");
                System.out.println("Added column images");
            } catch (SQLException e) {
                System.out.println("Column images info: " + e.getMessage());
            }
            try {
                s.executeUpdate("ALTER TABLE danh_gia ADD UNIQUE KEY uq_danh_gia_user_book (username, book_id)");
                System.out.println("Added unique key uq_danh_gia_user_book");
            } catch (SQLException e) {
                System.out.println("Unique key info: " + e.getMessage());
            }
            try (ResultSet rs = s.executeQuery("DESCRIBE danh_gia")) {
                while (rs.next()) {
                    System.out.println(rs.getString(1) + " | " + rs.getString(2) + " | " + rs.getString(4));
                }
            }
        }
    }
}