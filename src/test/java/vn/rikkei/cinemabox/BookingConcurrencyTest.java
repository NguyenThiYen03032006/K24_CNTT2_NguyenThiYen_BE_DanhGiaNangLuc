package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.rikkei.cinemabox.booking.CreateBookingRequest;
import vn.rikkei.cinemabox.movie.Movie;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.Room;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

/**
 * Kiểm thử đa luồng thực tế qua HTTP (embedded Tomcat) để chứng minh API đặt vé
 * không bán vượt ghế, không từ chối nhầm và giữ đúng dữ liệu khi lẫn giao dịch lỗi thanh toán.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingConcurrencyTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Showtime createTestShowtime(long price, int seats) {
        Movie movie = movieRepository.findById(1L).orElseThrow();
        Room room = roomRepository.findById(1L).orElseThrow();
        Showtime s = new Showtime();
        s.setMovie(movie);
        s.setRoom(room);
        s.setStartTime(LocalDateTime.of(2026, 12, 15, 20, 0, 0));
        s.setPrice(price);
        s.setAvailableSeats(seats);
        return showtimeRepository.save(s);
    }

    /** 25 luồng cùng đặt vào 1 suất chiếu có 10 ghế: đúng 10 thành công (201), 15 nhận 409, mọi vé CONFIRMED đều có payment_ref. */
    @Test
    void concurrentBookingsOnSingleShowtime_neverOversellsOrFalseRejects() throws Exception {
        int initialSeats = 10;
        int totalRequests = 25;
        Showtime showtime = createTestShowtime(100000L, initialSeats);

        ExecutorService pool = Executors.newFixedThreadPool(totalRequests);
        CountDownLatch ready = new CountDownLatch(totalRequests);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> futures = new ArrayList<>();

        for (int i = 0; i < totalRequests; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                // Chờ tất cả luồng sẵn sàng rồi mới đồng loạt gửi request
                start.await();
                return restTemplate.postForEntity(
                        "/api/bookings",
                        new CreateBookingRequest(2L, showtime.getId(), 1),
                        String.class);
            }));
        }

        ready.await();
        start.countDown();

        int createdCount = 0;
        int notEnoughSeatsCount = 0;
        for (Future<ResponseEntity<String>> f : futures) {
            ResponseEntity<String> res = f.get();
            if (res.getStatusCode() == HttpStatus.CREATED) {
                createdCount++;
            } else if (res.getStatusCode() == HttpStatus.CONFLICT) {
                notEnoughSeatsCount++;
            } else {
                fail("Mã trạng thái không mong đợi: " + res.getStatusCode() + " body=" + res.getBody());
            }
        }
        pool.shutdown();

        assertEquals(initialSeats, createdCount);
        assertEquals(totalRequests - initialSeats, notEnoughSeatsCount);

        Showtime updated = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(0, updated.getAvailableSeats());

        Integer confirmedTickets = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, showtime.getId());
        assertEquals(initialSeats, confirmedTickets);

        Integer missingPaymentRef = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED' AND payment_ref IS NULL",
                Integer.class, showtime.getId());
        assertEquals(0, missingPaymentRef);
    }

    /** Đặt đồng thời vào 2 suất chiếu khác nhau (6 ghế và 7 ghế): cả 2 bán đúng số ghế và không ảnh hưởng nhau. */
    @Test
    void concurrentBookingsOnTwoShowtimes_bothStayConsistent() throws Exception {
        Showtime showtimeA = createTestShowtime(100000L, 6);
        Showtime showtimeB = createTestShowtime(120000L, 7);

        int requestsPerShowtime = 15;
        int total = requestsPerShowtime * 2;
        ExecutorService pool = Executors.newFixedThreadPool(total);
        CountDownLatch ready = new CountDownLatch(total);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> futuresA = new ArrayList<>();
        List<Future<ResponseEntity<String>>> futuresB = new ArrayList<>();

        for (int i = 0; i < requestsPerShowtime; i++) {
            futuresA.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return restTemplate.postForEntity(
                        "/api/bookings",
                        new CreateBookingRequest(2L, showtimeA.getId(), 1),
                        String.class);
            }));
            futuresB.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return restTemplate.postForEntity(
                        "/api/bookings",
                        new CreateBookingRequest(2L, showtimeB.getId(), 1),
                        String.class);
            }));
        }

        ready.await();
        start.countDown();

        int okA = 0;
        for (Future<ResponseEntity<String>> f : futuresA) {
            if (f.get().getStatusCode() == HttpStatus.CREATED) okA++;
        }
        int okB = 0;
        for (Future<ResponseEntity<String>> f : futuresB) {
            if (f.get().getStatusCode() == HttpStatus.CREATED) okB++;
        }
        pool.shutdown();

        assertEquals(6, okA);
        assertEquals(7, okB);
        assertEquals(0, showtimeRepository.findById(showtimeA.getId()).orElseThrow().getAvailableSeats());
        assertEquals(0, showtimeRepository.findById(showtimeB.getId()).orElseThrow().getAvailableSeats());
    }

    /**
     * Đồng thời lẫn request thanh toán lỗi:
     * 15 ghế gồm 10 request hợp lệ (qty=1, 250k) và 5 request vượt hạn mức (qty=5, 1.25M > 1M).
     * Sau khi 10 vé hợp lệ thành công vẫn còn đúng 5 ghế nên mọi request qty=5 đều đi tới cổng thanh toán và trả 402.
     */
    @Test
    void concurrentBookingsMixedWithPaymentFailures_keepsExactStatusesAndData() throws Exception {
        int initialSeats = 15;
        int validRequests = 10;
        int failingRequests = 5;
        Showtime showtime = createTestShowtime(250000L, initialSeats);

        int totalRequests = validRequests + failingRequests;
        ExecutorService pool = Executors.newFixedThreadPool(totalRequests);
        CountDownLatch ready = new CountDownLatch(totalRequests);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> futures = new ArrayList<>();

        for (int i = 0; i < totalRequests; i++) {
            final int qty = (i < failingRequests) ? 5 : 1;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return restTemplate.postForEntity(
                        "/api/bookings",
                        new CreateBookingRequest(2L, showtime.getId(), qty),
                        String.class);
            }));
        }

        ready.await();
        start.countDown();

        int createdCount = 0;
        int paymentFailedCount = 0;
        for (Future<ResponseEntity<String>> f : futures) {
            ResponseEntity<String> res = f.get();
            if (res.getStatusCode() == HttpStatus.CREATED) {
                createdCount++;
            } else if (res.getStatusCode() == HttpStatus.PAYMENT_REQUIRED) {
                paymentFailedCount++;
            } else {
                fail("Mã trạng thái không mong đợi: " + res.getStatusCode() + " body=" + res.getBody());
            }
        }
        pool.shutdown();

        assertEquals(validRequests, createdCount);
        assertEquals(failingRequests, paymentFailedCount);

        Showtime updated = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertEquals(initialSeats - validRequests, updated.getAvailableSeats());

        Integer confirmedTickets = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, showtime.getId());
        assertEquals(validRequests, confirmedTickets);
    }
}
