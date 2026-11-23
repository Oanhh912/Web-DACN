$javaCode = @"
import java.sql.*;
import com.bookstore.data.DBContext;

public class CheckSales {
    public static void main(String[] args) throws Exception {
        Connection c = DBContext.getConnection();
        Statement s = c.createStatement();
        ResultSet rs = s.executeQuery("SELECT b.id, b.title, b.is_bestseller, " +
            "COALESCE(sales.sold_qty, 0) AS total_sold " +
            "FROM books b " +
            "LEFT JOIN (" +
            "    SELECT ct.book_id, SUM(ct.quantity) AS sold_qty " +
            "    FROM ct_don_hang ct " +
            "    JOIN don_hang dh ON dh.id = ct.order_id " +
            "    WHERE UPPER(dh.order_status) IN ('HOAN_THANH', 'DA_GIAO') " +
            "    GROUP BY ct.book_id " +
            ") sales ON sales.book_id = b.id " +
            "ORDER BY total_sold DESC, b.id ASC");
        while (rs.next()) {
            int id = rs.getInt("id");
            String title = rs.getString("title");
            boolean bs = rs.getBoolean("is_bestseller");
            int sold = rs.getInt("total_sold");
            System.out.println(String.format("ID: %02d | Sold: %d | is_bs: %b | %s", id, sold, bs, title));
        }
        c.close();
    }
}
"@
[System.IO.File]::WriteAllText("CheckSales.java", $javaCode)
& javac -cp "backend\build\classes;backend\lib\servlet-api.jar;backend\lib\mysql-connector-j.jar" CheckSales.java
& java -cp ".;backend\build\classes;backend\lib\servlet-api.jar;backend\lib\mysql-connector-j.jar" CheckSales
Remove-Item CheckSales.* -Force
