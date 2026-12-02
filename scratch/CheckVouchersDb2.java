import java.sql.*;
public class CheckVouchersDb2 {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        try (Connection c = DriverManager.getConnection(url, "root", "");
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT id, code, title, description, discount_type, discount_value, min_order_amount, max_discount_amount, is_active FROM ma_giam_gia")) {
            while (rs.next()) {
                System.out.println(rs.getInt("id") + " | " + rs.getString("code")
                    + " | min=" + rs.getDouble("min_order_amount")
                    + " | type=" + rs.getString("discount_type")
                    + " | val=" + rs.getDouble("discount_value")
                    + " | max=" + rs.getDouble("max_discount_amount")
                    + " | active=" + rs.getInt("is_active")
                    + " | title=" + rs.getString("title")
                    + " | desc=" + rs.getString("description"));
            }
        }
    }
}