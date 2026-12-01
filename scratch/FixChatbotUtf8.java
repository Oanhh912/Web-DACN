import java.sql.*;

public class FixChatbotUtf8 {
    public static void main(String[] args) {
        String url = "jdbc:mysql://localhost:3306/web_bookora?useUnicode=true&characterEncoding=UTF-8&useSSL=false&serverTimezone=Asia/Ho_Chi_Minh";
        
        String[][] data = {
            {
                "1",
                "CHINH_SACH_MUA_HANG",
                "Quy trình và điều kiện đặt hàng sách",
                "Quý khách có thể chọn sách, thêm vào giỏ hàng, chọn địa chỉ nhận hàng và phương thức thanh toán để hoàn tất đơn hàng. Bookora tiếp nhận đơn hàng 24/7 trên phạm vi toàn quốc.",
                "mua hàng, quy trình đặt hàng, làm sao đặt sách, hướng dẫn mua sách",
                "ACTIVE"
            },
            {
                "2",
                "CHINH_SACH_THANH_TOAN",
                "Phương thức thanh toán hỗ trợ",
                "Bookora hỗ trợ 2 phương thức thanh toán: 1) Thanh toán tiền mặt khi nhận hàng (COD). 2) Thanh toán trực tuyến chuyển khoản ngân hàng nhanh VietQR/MoMo 24/7 hoàn toàn không mất phí.",
                "thanh toán, cod, chuyển khoản, vietqr, momo, tiền mặt",
                "ACTIVE"
            },
            {
                "3",
                "CHINH_SACH_GIAO_HANG",
                "Phạm vi, thời gian và phí vận chuyển",
                "Phạm vi giao hàng: Toàn quốc. Phí giao hàng tiêu chuẩn là 30.000đ. Đơn hàng từ 250.000đ được MIỄN PHÍ VẬN CHUYỂN toàn quốc. Thời gian giao hàng từ 1 - 3 ngày làm việc.",
                "giao hàng, phí ship, bao lâu nhận được, miễn phí vận chuyển, freeship",
                "ACTIVE"
            },
            {
                "4",
                "CAU_HOI_THUONG_GAP",
                "Chính sách đổi trả và hoàn tiền",
                "Khách hàng được quyền yêu cầu đổi trả sách trong vòng 7 ngày kể từ khi nhận hàng nếu sách có lỗi kỹ thuật (rách bìa, thiếu trang, rách hỏng do vận chuyển). Liên hệ hotline 0988123456 để được hỗ trợ.",
                "đổi trả, hoàn tiền, rách sách, sách lỗi, chính sách trả hàng",
                "ACTIVE"
            },
            {
                "5",
                "THONG_TIN_SACH",
                "Giới thiệu danh mục sách bán chạy & khuyến mãi",
                "Bookora sở hữu bộ sưu tập sách phong phú gồm các thể loại: Văn học, Kỹ năng sống, Công nghệ & AI, Kinh tế, Tâm lý học. Nhiều chương trình ưu đãi giảm đến 25% kèm quà tặng bookmark độc quyền.",
                "sách bán chạy, danh mục sách, ưu đãi sách, giảm giá sách, thể loại sách",
                "ACTIVE"
            }
        };

        try (Connection conn = DriverManager.getConnection(url, "root", "")) {
            // Đảm bảo character set phiên kết nối
            try (Statement s = conn.createStatement()) {
                s.execute("SET NAMES utf8mb4");
            }

            String sql = "REPLACE INTO chatbot_noi_dung (id, category_type, title, content, keywords, status) VALUES (?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (String[] row : data) {
                    ps.setInt(1, Integer.parseInt(row[0]));
                    ps.setString(2, row[1]);
                    ps.setString(3, row[2]);
                    ps.setString(4, row[3]);
                    ps.setString(5, row[4]);
                    ps.setString(6, row[5]);
                    ps.executeUpdate();
                    System.out.println("✅ Đã cập nhật dòng " + row[0] + ": " + row[2]);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}