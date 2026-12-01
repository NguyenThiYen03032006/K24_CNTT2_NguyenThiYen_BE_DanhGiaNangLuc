package vn.rikkei.cinemabox.booking;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public class BookingDetailResponse {
    private Long id;
    private String customerName;
    private String movieTitle;
    private LocalDateTime startTime;
    private Integer quantity;
    private BigDecimal totalAmount;
    private String status;

    public BookingDetailResponse(Long id, String customerName, String movieTitle, LocalDateTime startTime, Integer quantity, BigDecimal totalAmount, String status) {
        this.id = id;
        this.customerName = customerName;
        this.movieTitle = movieTitle;
        this.startTime = startTime;
        this.quantity = quantity;
        this.totalAmount = totalAmount;
        this.status = status;
    }

    public Long getId() { return id; }
    public String getCustomerName() { return customerName; }
    public String getMovieTitle() { return movieTitle; }
    public LocalDateTime getStartTime() { return startTime; }
    public Integer getQuantity() { return quantity; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public String getStatus() { return status; }
}