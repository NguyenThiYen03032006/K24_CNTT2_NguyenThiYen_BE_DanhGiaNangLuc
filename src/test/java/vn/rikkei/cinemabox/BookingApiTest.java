package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.movie.Movie;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.Room;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

/** Kiểm thử API đặt vé, xem chi tiết vé, huỷ vé, hoàn tác khi thanh toán lỗi và ràng buộc CSDL. */
@SpringBootTest
@AutoConfigureMockMvc
class BookingApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    /** Tạo suất chiếu riêng cho từng test để tránh làm sai lệch dữ liệu của các test khác. */
    private Showtime createTestShowtime(long price, int seats) {
        Movie movie = movieRepository.findById(1L).orElseThrow();
        Room room = roomRepository.findById(1L).orElseThrow();
        Showtime s = new Showtime();
        s.setMovie(movie);
        s.setRoom(room);
        s.setStartTime(LocalDateTime.of(2026, 12, 10, 19, 30, 0));
        s.setPrice(price);
        s.setAvailableSeats(seats);
        return showtimeRepository.save(s);
    }

    /** Kiểm tra GET /api/bookings/{id} với vé CANCELLED và id không tồn tại (404). */
    @Test
    void getBookingDetail_cancelledAndNotFound() throws Exception {
        mvc.perform(get("/api/bookings/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.customerName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.movieTitle").value("Hành Tinh Cát Đỏ"))
                .andExpect(jsonPath("$.startTime").value("2026-12-04T20:30:00"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(180000))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mvc.perform(get("/api/bookings/99999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    /** Đặt vé khách GOLD (giảm 15% làm tròn xuống), trừ ghế rồi huỷ vé hoàn trả ghế và chặn huỷ lần 2. */
    @Test
    void createBooking_goldDiscountAndFloorRounding_andCancelRestoresSeats() throws Exception {
        // price = 100001 * 1 * 85 / 100 = 85000 (làm tròn xuống từ 85000.85)
        Showtime showtime = createTestShowtime(100001L, 5);
        String body = """
                { "customerId": 1, "showtimeId": %d, "quantity": 1 }
                """.formatted(showtime.getId());

        MvcResult result = mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(1))
                .andExpect(jsonPath("$.showtimeId").value(showtime.getId()))
                .andExpect(jsonPath("$.quantity").value(1))
                .andExpect(jsonPath("$.totalAmount").value(85000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty())
                .andReturn();

        Showtime afterBook = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(4, afterBook.getAvailableSeats());

        JsonNode created = objectMapper.readTree(result.getResponse().getContentAsString());
        long bookingId = created.get("id").asLong();

        // Huỷ vé hợp lệ -> trả 200 status=CANCELLED và cộng trả ghế
        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(bookingId))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        Showtime afterCancel = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(5, afterCancel.getAvailableSeats());

        // Huỷ lại vé đã CANCELLED -> trả 409 INVALID_STATE
        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        // Huỷ vé không tồn tại -> trả 404 NOT_FOUND
        mvc.perform(post("/api/bookings/999999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    /** Thanh toán vượt hạn mức 1.000.000 bị từ chối (402) và toàn bộ dữ liệu ghế + vé được hoàn tác. */
    @Test
    void createBooking_paymentFailed_rollsBackSeatsAndBooking() throws Exception {
        // price = 250000, quantity = 5 => 1.250.000 > 1.000.000 => PaymentFailedException
        Showtime showtime = createTestShowtime(250000L, 6);
        Integer bookingsBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ?", Integer.class, showtime.getId());

        String body = """
                { "customerId": 2, "showtimeId": %d, "quantity": 5 }
                """.formatted(showtime.getId());

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        // Số ghế giữ nguyên như ban đầu và không có dòng booking nào được lưu
        Showtime afterFail = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(6, afterFail.getAvailableSeats());

        Integer bookingsAfter = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ?", Integer.class, showtime.getId());
        assertEquals(bookingsBefore, bookingsAfter);
    }

    /** Kiểm tra các trường hợp hết ghế (409), sai validation (400), không tìm thấy (404) và đặt vừa khít số ghế còn lại. */
    @Test
    void createBooking_notEnoughSeats_andValidationAndNotFound() throws Exception {
        Showtime showtime = createTestShowtime(100000L, 2);

        // Đặt vượt số ghế còn lại -> 409 NOT_ENOUGH_SEATS, số ghế không đổi
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": %d, "quantity": 3 }
                                """.formatted(showtime.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));
        assertEquals(2, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());

        // quantity = 9 ngoài phạm vi 1..8 -> 400 VALIDATION_FAILED
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": %d, "quantity": 9 }
                                """.formatted(showtime.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        // Khách hàng không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 999999, "showtimeId": %d, "quantity": 1 }
                                """.formatted(showtime.getId())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Đặt đúng bằng số ghế còn lại -> 201 và available_seats về 0
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "customerId": 2, "showtimeId": %d, "quantity": 2 }
                                """.formatted(showtime.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(200000));
        assertEquals(0, showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats());
    }

    /** Kiểm tra ràng buộc CHECK (available_seats >= 0) ngay trong CSDL từ chối cập nhật số ghế âm. */
    @Test
    void dbConstraint_preventsNegativeAvailableSeats() {
        Showtime showtime = createTestShowtime(100000L, 1);
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("UPDATE showtimes SET available_seats = -1 WHERE id = ?", showtime.getId()));
    }
}
