import java.sql.*;
public class InspectDanhGia {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        try (Connection c = DriverManager.getConnection(url, "root", "");
             Statement s = c.createStatement()) {
            try (ResultSet rs = s.executeQuery("DESCRIBE danh_gia")) {
                while (rs.next()) {
                    System.out.println(rs.getString(1) + " | " + rs.getString(2));
                }
            }
            System.out.println("--- Duplicates check ---");
            try (ResultSet rs = s.executeQuery("SELECT LOWER(username) u, book_id, COUNT(*) cnt FROM danh_gia GROUP BY LOWER(username), book_id HAVING cnt > 1")) {
                while (rs.next()) {
                    System.out.println(rs.getString("u") + " book=" + rs.getInt("book_id") + " cnt=" + rs.getInt("cnt"));
                }
            }
        }
    }
}