import java.sql.*;
public class CleanupTestReview {
    public static void main(String[] args) throws Exception {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        try (Connection c = DriverManager.getConnection(url, "root", "");
             PreparedStatement ps = c.prepareStatement("DELETE FROM danh_gia WHERE username = 'oanh' AND book_id = 7 AND content = 'Sach_rat_cam_dong_va_dep'")) {
            int deleted = ps.executeUpdate();
            System.out.println("Deleted test review rows: " + deleted);
        }
    }
}