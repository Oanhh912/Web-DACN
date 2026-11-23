import java.sql.*;
public class CheckReviews {
    public static void main(String[] args) throws Exception {
        Class.forName("com.mysql.cj.jdbc.Driver");
        try (Connection conn = DriverManager.getConnection("jdbc:mysql://localhost:3306/web_bookora?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8", "root", "123456")) {
            Statement st = conn.createStatement();
            ResultSet rs = st.executeQuery("SELECT d.ma_danh_gia, d.ma_sach, d.ma_nd, d.so_sao, d.noi_dung, d.trang_thai, d.ngay_danh_gia, s.ten_sach FROM danh_gia d JOIN sach s ON d.ma_sach = s.ma_sach ORDER BY d.ma_danh_gia DESC LIMIT 5");
            while (rs.next()) {
                System.out.println("ID: " + rs.getInt(1) + " | BookId: " + rs.getInt(2) + " (" + rs.getString(8) + ") | User: " + rs.getInt(3) + " | Stars: " + rs.getInt(4) + " | Status: " + rs.getString(6) + " | Content: " + rs.getString(5));
            }
        }
    }
}
