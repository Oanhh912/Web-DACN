import java.sql.*;

public class CheckMessagesDb {
    public static void main(String[] args) {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        try (Connection conn = DriverManager.getConnection(url, "root", "");
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT TinNhanID, NoiDung FROM chatbot_tin_nhan LIMIT 5")) {
            while (rs.next()) {
                System.out.println("ID: " + rs.getInt("TinNhanID"));
                System.out.println("NoiDung: " + rs.getString("NoiDung"));
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}