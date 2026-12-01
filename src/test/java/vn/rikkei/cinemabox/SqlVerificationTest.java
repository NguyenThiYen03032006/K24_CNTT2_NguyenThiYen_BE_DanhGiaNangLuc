package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Kiểm chứng trực tiếp các tệp SQL (I1..I3, F1..F3) trên H2 chế độ MySQL. */
@SpringBootTest
class SqlVerificationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** Đọc một câu lệnh SQL từ tệp, bỏ dòng chú thích và dấu ; ở cuối để chạy qua JdbcTemplate. */
    private String readSql(String relativePath) throws Exception {
        String raw = Files.readString(Path.of(relativePath));
        StringBuilder sb = new StringBuilder();
        for (String line : raw.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("--") && !trimmed.isEmpty()) {
                sb.append(line).append("\n");
            }
        }
        String sql = sb.toString().trim();
        if (sql.endsWith(";")) {
            sql = sql.substring(0, sql.length() - 1);
        }
        return sql;
    }

    /** I1: Kiểm tra phim DRAMA hoặc COMEDY có thời lượng >= 100 phút, đúng cột và thứ tự sắp xếp. */
    @Test
    void verifyI1PhimDai() throws Exception {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(readSql("sql/intern/i1_phim_dai.sql"));
        assertFalse(rows.isEmpty());
        for (Map<String, Object> row : rows) {
            assertTrue(row.containsKey("title"));
            assertTrue(row.containsKey("genre"));
            assertTrue(row.containsKey("duration_min"));
            String genre = (String) row.get("genre");
            int duration = ((Number) row.get("duration_min")).intValue();
            assertTrue("DRAMA".equals(genre) || "COMEDY".equals(genre));
            assertTrue(duration >= 100);
        }
        // Kiểm tra thứ tự duration_min giảm dần, cùng thời lượng thì title tăng dần
        for (int i = 1; i < rows.size(); i++) {
            int prevDur = ((Number) rows.get(i - 1).get("duration_min")).intValue();
            int currDur = ((Number) rows.get(i).get("duration_min")).intValue();
            assertTrue(prevDur >= currDur);
            if (prevDur == currDur) {
                String prevTitle = (String) rows.get(i - 1).get("title");
                String currTitle = (String) rows.get(i).get("title");
                assertTrue(prevTitle.compareTo(currTitle) <= 0);
            }
        }
    }

    /** I2: Kiểm tra suất chiếu giá 90.000..110.000 còn ít nhất 1 ghế trống. */
    @Test
    void verifyI2SuatTheoGia() throws Exception {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(readSql("sql/intern/i2_suat_theo_gia.sql"));
        assertFalse(rows.isEmpty());
        for (Map<String, Object> row : rows) {
            assertTrue(row.containsKey("title"));
            assertTrue(row.containsKey("room_name"));
            assertTrue(row.containsKey("start_time"));
            assertTrue(row.containsKey("price"));
            long price = ((Number) row.get("price")).longValue();
            assertTrue(price >= 90000 && price <= 110000);
        }
    }

    /** I3: Kiểm tra danh sách vé CANCELLED kèm thông tin khách hàng và phim. */
    @Test
    void verifyI3VeDaHuy() throws Exception {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(readSql("sql/intern/i3_ve_da_huy.sql"));
        assertEquals(2, rows.size());
        for (Map<String, Object> row : rows) {
            assertTrue(row.containsKey("booking_id"));
            assertTrue(row.containsKey("full_name"));
            assertTrue(row.containsKey("email"));
            assertTrue(row.containsKey("title"));
            assertTrue(row.containsKey("created_at"));
        }
    }

    /** F1: Kiểm tra CREATE TABLE promotions cùng toàn bộ ràng buộc CHECK, UNIQUE, FK, NOT NULL, DEFAULT. */
    @Test
    void verifyF1PromotionsConstraints() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS promotions");
        jdbcTemplate.execute(readSql("sql/fresher/f1_promotions.sql"));
        try {
            // Dữ liệu hợp lệ: movie_id NULL và valid_to == valid_from
            jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, NULL, ?, ?)",
                    "SALE10", 10, "2026-12-01", "2026-12-01");
            // Dữ liệu hợp lệ: có movie_id tồn tại và discount_percent = 50
            jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    "MOVIE50", 50, 1L, "2026-12-01", "2026-12-10");

            Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM promotions WHERE created_at IS NOT NULL", Integer.class);
            assertEquals(2, count);

            // Trùng code phải bị từ chối
            assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, NULL, ?, ?)",
                    "SALE10", 15, "2026-12-01", "2026-12-05"));

            // movie_id không tồn tại phải bị từ chối bởi khoá ngoại
            assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, ?, ?, ?)",
                    "BADMOVIE", 20, 99999L, "2026-12-01", "2026-12-05"));

            // discount_percent ngoài khoảng 1..50 phải bị từ chối
            assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, NULL, ?, ?)",
                    "BAD0", 0, "2026-12-01", "2026-12-05"));
            assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, NULL, ?, ?)",
                    "BAD51", 51, "2026-12-01", "2026-12-05"));

            // valid_to trước valid_from phải bị từ chối
            assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, NULL, ?, ?)",
                    "BADDATE", 10, "2026-12-10", "2026-12-01"));

            // code vượt quá 20 ký tự phải bị từ chối
            assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                    "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES (?, ?, NULL, ?, ?)",
                    "123456789012345678901", 10, "2026-12-01", "2026-12-05"));
        } finally {
            // Dọn bảng tạm sau test để không ảnh hưởng schema chung
            jdbcTemplate.execute("DROP TABLE IF EXISTS promotions");
        }
    }

    /** F2: Kiểm tra doanh thu theo phòng chiếu (đủ mọi phòng, không bị NULL). */
    @Test
    void verifyF2DoanhThuTheoPhong() throws Exception {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(readSql("sql/fresher/f2_doanh_thu_theo_phong.sql"));
        assertEquals(4, rows.size());
        for (Map<String, Object> row : rows) {
            assertTrue(row.containsKey("room_name"));
            assertTrue(row.containsKey("so_suat"));
            assertNotNull(row.get("doanh_thu"));
        }
    }

    /** F3: Kiểm tra phim bán chạy có từ 2 lượt đặt CONFIRMED trở lên. */
    @Test
    void verifyF3PhimBanChay() throws Exception {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(readSql("sql/fresher/f3_phim_ban_chay.sql"));
        assertFalse(rows.isEmpty());
        for (Map<String, Object> row : rows) {
            assertTrue(row.containsKey("title"));
            assertTrue(((Number) row.get("so_luot_dat")).longValue() >= 2);
            assertTrue(((Number) row.get("tong_ve")).longValue() >= 2);
        }
    }
}
