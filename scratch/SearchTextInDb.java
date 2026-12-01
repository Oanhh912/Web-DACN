import java.sql.*;

public class SearchTextInDb {
    public static void main(String[] args) {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        try (Connection conn = DriverManager.getConnection(url, "root", "")) {
            String[] tables = {"books", "categories", "khuyen_mai", "ma_giam_gia", "chatbot_noi_dung"};
            for (String table : tables) {
                try (Statement stmt = conn.createStatement();
                     ResultSet rs = stmt.executeQuery("SELECT * FROM " + table)) {
                    ResultSetMetaData md = rs.getMetaData();
                    int cols = md.getColumnCount();
                    while (rs.next()) {
                        for (int i = 1; i <= cols; i++) {
                            String val = rs.getString(i);
                            if (val != null && val.toLowerCase().contains("văn phòng")) {
                                System.out.println("Found in " + table + "." + md.getColumnName(i) + ": " + val);
                            }
                        }
                    }
                } catch (Exception e) {}
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}