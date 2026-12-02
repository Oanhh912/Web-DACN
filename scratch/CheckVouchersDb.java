import java.sql.*;
public class CheckVouchersDb {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        try (Connection c = DriverManager.getConnection(url, "root", "");
             Statement s = c.createStatement()) {
            try (ResultSet rs = s.executeQuery("DESCRIBE ma_giam_gia")) {
                while (rs.next()) {
                    System.out.println("COL: " + rs.getString(1) + " | " + rs.getString(2));
                }
            }
            System.out.println("--- ROWS ---");
            try (ResultSet rs = s.executeQuery("SELECT id, code, title, description, discount_type, discount_value, min_order_value, max_discount_amount, category_type, status FROM ma_giam_gia")) {
                while (rs.next()) {
                    System.out.println(rs.getInt("id") + " | " + rs.getString("code")
                        + " | min=" + rs.getDouble("min_order_value")
                        + " | type=" + rs.getString("discount_type")
                        + " | val=" + rs.getDouble("discount_value")
                        + " | max=" + rs.getDouble("max_discount_amount")
                        + " | cat=" + rs.getString("category_type")
                        + " | status=" + rs.getString("status")
                        + " | title=" + rs.getString("title"));
                }
            }
        }
    }
}