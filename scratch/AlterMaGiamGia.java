import java.sql.*;
public class AlterMaGiamGia {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        try (Connection c = DriverManager.getConnection(url, "root", "");
             Statement s = c.createStatement()) {
            try {
                s.executeUpdate("ALTER TABLE ma_giam_gia ADD COLUMN max_order_amount DOUBLE DEFAULT 0 AFTER min_order_amount");
                System.out.println("Added column max_order_amount");
            } catch (SQLException e) {
                System.out.println("Column info: " + e.getMessage());
            }
        }
    }
}