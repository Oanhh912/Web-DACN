import java.sql.*;

public class CheckChatbotDb {
    public static void main(String[] args) {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        try (Connection conn = DriverManager.getConnection(url, "root", "");
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT id, title, content FROM chatbot_noi_dung LIMIT 5")) {
            while (rs.next()) {
                System.out.println("ID: " + rs.getInt("id"));
                System.out.println("Title: " + rs.getString("title"));
                System.out.println("Content: " + rs.getString("content"));
                System.out.println("---");
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}