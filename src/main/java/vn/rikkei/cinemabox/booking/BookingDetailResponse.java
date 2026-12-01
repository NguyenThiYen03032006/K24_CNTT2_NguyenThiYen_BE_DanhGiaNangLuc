package vn.rikkei.cinemabox.booking;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

/** DTO chi tiết một vé cho GET /api/bookings/{id}. Không trả entity trực tiếp ra ngoài. */
public record BookingDetailResponse(
        Long id,
        String customerName,
        String movieTitle,
        // Cố định định dạng yyyy-MM-ddTHH:mm:ss để không bị lược mất phần giây :00
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
        LocalDateTime startTime,
        Integer quantity,
        Long totalAmount,
        String status) {

    /** Chuyển từ entity Booking sang DTO bên trong transaction để đọc an toàn các quan hệ LAZY. */
    public static BookingDetailResponse from(Booking booking) {
        return new BookingDetailResponse(
                booking.getId(),
                booking.getCustomer().getFullName(),
                booking.getShowtime().getMovie().getTitle(),
                booking.getShowtime().getStartTime(),
                booking.getQuantity(),
                booking.getTotalAmount(),
                booking.getStatus()
        );
    }
}
