package vn.rikkei.cinemabox.booking;

import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.rikkei.cinemabox.common.InvalidStateException;
import vn.rikkei.cinemabox.common.NotEnoughSeatsException;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

/**
 * Tầng nghiệp vụ đặt vé, xem chi tiết vé và huỷ vé.
 * Kết hợp khoá phân mảnh theo showtimeId ở mức ứng dụng với khoá bi quan PESSIMISTIC_WRITE
 * ở mức CSDL để đảm bảo dữ liệu nhất quán khi có nhiều request đồng thời.
 */
@Service
public class BookingService {

    private static final int LOCK_STRIPES = 64;
    private static final String STATUS_CONFIRMED = "CONFIRMED";
    private static final String STATUS_CANCELLED = "CANCELLED";

    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final ShowtimeRepository showtimeRepository;
    private final PaymentGateway paymentGateway;
    private final TransactionTemplate transactionTemplate;
    private final ReentrantLock[] showtimeLocks;

    public BookingService(
            BookingRepository bookingRepository,
            CustomerRepository customerRepository,
            ShowtimeRepository showtimeRepository,
            PaymentGateway paymentGateway,
            PlatformTransactionManager transactionManager) {
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.showtimeRepository = showtimeRepository;
        this.paymentGateway = paymentGateway;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        // Khởi tạo sẵn 64 lock cố định theo showtimeId để tránh phình bộ nhớ và giảm tranh chấp kết nối HikariCP
        this.showtimeLocks = new ReentrantLock[LOCK_STRIPES];
        for (int i = 0; i < LOCK_STRIPES; i++) {
            this.showtimeLocks[i] = new ReentrantLock();
        }
    }

    /** Xem chi tiết một vé (mọi trạng thái). Mở transaction chỉ đọc để truy cập các quan hệ LAZY. */
    @Transactional(readOnly = true)
    public BookingDetailResponse getBookingDetail(Long id) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + id));
        return BookingDetailResponse.from(booking);
    }

    /**
     * Đặt vé an toàn dưới tải đồng thời:
     * 1. Giữ khoá theo showtimeId trước khi mở transaction để các request cùng suất xếp hàng ở Java,
     *    không giữ kết nối DB chờ trong lúc cổng thanh toán mất ~80 ms.
     * 2. Trong transaction, nếu thanh toán lỗi sẽ tự động rollback toàn bộ thay đổi.
     */
    public BookingResponse createBooking(CreateBookingRequest request) {
        ReentrantLock lock = lockForShowtime(request.showtimeId());
        lock.lock();
        try {
            return transactionTemplate.execute(status -> createBookingInTx(request));
        } finally {
            lock.unlock();
        }
    }

    /**
     * Huỷ vé CONFIRMED: chuyển sang CANCELLED và cộng trả ghế cho suất chiếu trong cùng một transaction.
     * Khoá Booking trước rồi mới khoá Showtime (cùng chiều phụ thuộc Booking -> Showtime) nên không gây deadlock.
     */
    @Transactional
    public BookingResponse cancelBooking(Long id) {
        Booking booking = bookingRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + id));

        if (!STATUS_CONFIRMED.equals(booking.getStatus())) {
            throw new InvalidStateException("Chỉ có thể huỷ vé ở trạng thái CONFIRMED, hiện tại: " + booking.getStatus());
        }

        Showtime showtime = showtimeRepository.findByIdForUpdate(booking.getShowtime().getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy suất chiếu id=" + booking.getShowtime().getId()));

        booking.setStatus(STATUS_CANCELLED);
        showtime.setAvailableSeats(showtime.getAvailableSeats() + booking.getQuantity());

        return BookingResponse.from(booking);
    }

    /** Xử lý logic đặt vé bên trong một database transaction nguyên tử. */
    private BookingResponse createBookingInTx(CreateBookingRequest request) {
        Customer customer = customerRepository.findById(request.customerId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy khách hàng id=" + request.customerId()));

        // Khoá dòng showtime bằng SELECT ... FOR UPDATE trước khi kiểm tra số ghế
        Showtime showtime = showtimeRepository.findByIdForUpdate(request.showtimeId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy suất chiếu id=" + request.showtimeId()));

        if (showtime.getAvailableSeats() < request.quantity()) {
            throw new NotEnoughSeatsException("Suất chiếu id=" + showtime.getId() + " không còn đủ ghế trống");
        }

        // Khách GOLD được giảm 15%, nhân trước khi chia 100 để làm tròn xuống chính xác tới đơn vị đồng
        long baseAmount = showtime.getPrice() * request.quantity();
        long totalAmount = "GOLD".equals(customer.getMemberLevel())
                ? (baseAmount * 85) / 100
                : baseAmount;

        // Gọi cổng thanh toán; nếu ném PaymentFailedException (RuntimeException), TransactionTemplate sẽ rollback
        String paymentRef = paymentGateway.charge(customer.getId(), totalAmount);

        showtime.setAvailableSeats(showtime.getAvailableSeats() - request.quantity());

        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setShowtime(showtime);
        booking.setQuantity(request.quantity());
        booking.setTotalAmount(totalAmount);
        booking.setStatus(STATUS_CONFIRMED);
        booking.setPaymentRef(paymentRef);

        Booking saved = bookingRepository.save(booking);
        return BookingResponse.from(saved);
    }

    /** Ánh xạ showtimeId về một trong 64 lock phân mảnh; hai suất chiếu khác nhau hiếm khi chờ nhau. */
    private ReentrantLock lockForShowtime(Long showtimeId) {
        int index = Math.floorMod(showtimeId.hashCode(), LOCK_STRIPES);
        return showtimeLocks[index];
    }
}
