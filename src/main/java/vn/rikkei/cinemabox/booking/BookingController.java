package vn.rikkei.cinemabox.booking;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/bookings")
public class BookingController {
    private final BookingService bookingService;

    public BookingController(BookingService bookingService) {
        this.bookingService = bookingService;
    }

    @GetMapping({"/id"})
    public BookingDetailResponse getBookingDetail(@PathVariable Long id) {
        return bookingService.getBookingDetail(id);
    }
}