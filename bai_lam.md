# Bài làm CinemaBox – Database + Backend

Họ tên: Nguyễn Thị Yến
Mã sinh viên: PTIT-HN-158
Lớp: CNTT2

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/bookings/{id}
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Kết hợp khoá mức ứng dụng theo `showtimeId` (`ReentrantLock` phân mảnh 64 stripe trong `BookingService`) với khoá bi quan mức cơ sở dữ liệu (`@Lock(LockModeType.PESSIMISTIC_WRITE)` trong `ShowtimeRepository.findByIdForUpdate`, sinh câu lệnh `SELECT ... FOR UPDATE`). Nhờ khoá phân mảnh theo `showtimeId`, các request vào cùng một suất chiếu được tuần tự hoá trước khi chiếm kết nối HikariCP (tránh cạn connection pool hoặc chạm `LOCK_TIMEOUT` khi `FakePaymentGateway` ngủ 80 ms), trong khi các suất chiếu khác nhau vẫn xử lý song song và không từ chối nhầm request hợp lệ khi một giao dịch khác bị lỗi thanh toán. Đồng thời bổ sung ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql` làm lớp bảo vệ cuối ở CSDL. Cơ chế này được kiểm chứng bằng các test đa luồng thực tế qua HTTP (`BookingConcurrencyTest`).

### Cách bạn hoàn tác khi thanh toán lỗi

Toàn bộ bước kiểm tra ghế, tính tiền, gọi `PaymentGateway.charge(...)`, trừ `available_seats` và lưu `Booking` được đặt trong cùng một transaction (`TransactionTemplate` trong `BookingService.createBookingInTx`). Khi `PaymentGateway.charge(...)` ném `PaymentFailedException` (một `RuntimeException`), Spring tự động rollback toàn bộ transaction, giữ nguyên `available_seats` và không lưu dòng `bookings` nào; sau đó `GlobalExceptionHandler` bắt `PaymentFailedException` và trả về HTTP `402 PAYMENT_FAILED` theo đúng định dạng `ApiError`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

- `SqlVerificationTest`:
  - `verifyI1PhimDai`: chạy `sql/intern/i1_phim_dai.sql` trên H2, kiểm tra cột, điều kiện `DRAMA`/`COMEDY`, `duration_min >= 100` và thứ tự sắp xếp.
  - `verifyI2SuatTheoGia`: chạy `sql/intern/i2_suat_theo_gia.sql`, kiểm tra cột và khoảng giá 90.000–110.000.
  - `verifyI3VeDaHuy`: chạy `sql/intern/i3_ve_da_huy.sql`, kiểm tra cột và tập vé `CANCELLED`.
  - `verifyF1PromotionsConstraints`: thực thi `sql/fresher/f1_promotions.sql` và kiểm tra ràng buộc `UNIQUE(code)`, `FK(movie_id)`, `CHECK(discount_percent 1..50)`, `CHECK(valid_to >= valid_from)`, `VARCHAR(20)` và `DEFAULT CURRENT_TIMESTAMP`.
  - `verifyF2DoanhThuTheoPhong`: chạy `sql/fresher/f2_doanh_thu_theo_phong.sql`, kiểm tra đủ 4 phòng, cột và `doanh_thu` không NULL.
  - `verifyF3PhimBanChay`: chạy `sql/fresher/f3_phim_ban_chay.sql`, kiểm tra điều kiện `HAVING COUNT >= 2` và tên cột.
- `CustomerApiTest`:
  - `createCustomer_validWithDefaults_returns201AndReadable`: tạo khách hàng mặc định `STANDARD`, trả 201 đủ trường gồm `createdAt`.
  - `createCustomer_goldWithoutPhone_returns201`: tạo khách `GOLD` không gửi `phone`.
  - `createCustomer_validationErrors_returns400WithDetails`: kiểm tra `400 VALIDATION_FAILED` và đủ 4 lỗi trong `details`.
  - `createCustomer_duplicateEmail_returns409Conflict`: email trùng trả `409 CONFLICT`.
  - `createCustomer_malformedJson_returns400BadRequest`: JSON hỏng trả `400 BAD_REQUEST`.
  - `getCustomer_existingAndMissing`: kiểm tra `200` khi tồn tại và `404 NOT_FOUND` khi không tồn tại.
  - `listCustomers_paginationAndBadParams`: kiểm tra phân trang mặc định `page=0&size=5`, sắp xếp `createdAt` giảm dần, trang vượt quá trả mảng rỗng, `page < 0` / `size > 20` / `page=abc` trả `400 BAD_REQUEST`.
- `BookingApiTest`:
  - `getBookingDetail_cancelledAndNotFound`: kiểm tra `GET /api/bookings/{id}` với vé `CANCELLED`, định dạng `startTime` và `404 NOT_FOUND`.
  - `createBooking_goldDiscountAndFloorRounding_andCancelRestoresSeats`: kiểm tra giảm 15% làm tròn xuống cho `GOLD`, trừ ghế, huỷ vé (`POST /api/bookings/{id}/cancel`) trả lại ghế, huỷ lại lần 2 trả `409 INVALID_STATE`, id lạ trả `404`.
  - `createBooking_paymentFailed_rollsBackSeatsAndBooking`: kiểm tra thanh toán vượt 1.000.000 trả `402 PAYMENT_FAILED`, hoàn tác số ghế và không tạo bản ghi `bookings`.
  - `createBooking_notEnoughSeats_andValidationAndNotFound`: kiểm tra `409 NOT_ENOUGH_SEATS`, `400 VALIDATION_FAILED`, `404 NOT_FOUND` và đặt đúng bằng số ghế còn lại.
  - `dbConstraint_preventsNegativeAvailableSeats`: kiểm tra ràng buộc CSDL chặn `available_seats < 0`.
- `BookingConcurrencyTest`:
  - `concurrentBookingsOnSingleShowtime_neverOversellsOrFalseRejects`: 25 luồng đặt cùng lúc vào suất 10 ghế -> đúng 10 thành công (`201`), 15 nhận `409 NOT_ENOUGH_SEATS`, `available_seats = 0`, mọi vé `CONFIRMED` đều có `payment_ref`.
  - `concurrentBookingsOnTwoShowtimes_bothStayConsistent`: đặt đồng thời trên 2 suất chiếu khác nhau (6 ghế và 7 ghế), cả 2 bán đúng số ghế và không xung đột.
  - `concurrentBookingsMixedWithPaymentFailures_keepsExactStatusesAndData`: 15 luồng đồng thời gồm 10 request hợp lệ và 5 request lỗi thanh toán (`> 1.000.000`), kiểm tra đủ 10 `201`, 5 `402 PAYMENT_FAILED` và số ghế còn lại chính xác.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Kiểm tra và sửa lỗi biên dịch/mapping ở tầng Intern và Fresher (`booking`, `customer`, `GlobalExceptionHandler`) | Sửa route `@GetMapping("/{id}")`, bổ sung `createdAt` vào `CustomerResponse`, dùng `record` cho `CustomerRequest`/`BookingDetailResponse`, xử lý tập trung `MethodArgumentNotValidException`, `HttpMessageNotReadableException`, `MethodArgumentTypeMismatchException`, `DuplicateException` | Giữ và áp dụng toàn bộ; kiểm chứng bằng `CustomerApiTest` và `BookingApiTest` với mọi trường hợp biên (`400`, `404`, `409`) |
| 2 | Thiết kế cơ chế chống bán vượt ghế khi hàng trăm request đồng thời kèm `FakePaymentGateway` (80 ms, dễ lỗi > 1 triệu) | Gợi ý giữ khoá bi quan `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) trong `TransactionTemplate` kết hợp `ReentrantLock` phân mảnh theo `showtimeId` để tránh cạn HikariCP pool và tránh lỗi từ chối nhầm khi giao dịch khác bị lỗi thanh toán | Giữ cả 2 lớp khoá + thêm ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql`. Đã kiểm chứng bằng `BookingConcurrencyTest` (kịch bản 25 luồng 1 suất, 2 suất song song, và 15 luồng lẫn lỗi thanh toán: ban đầu test hỗn hợp cho thấy `qty=5` bị `409` nếu 6 vé `qty=1` chạy trước làm còn < 5 ghế — điều chỉnh test đặt `initialSeats=15` để mọi `qty=5` đều vào tới cổng thanh toán và trả đúng `402`) |
| 3 | Cách kiểm chứng tự động toàn bộ 6 tệp SQL trên H2 chế độ MySQL và API đặt/huỷ vé | Tạo `SqlVerificationTest` thực thi trực tiếp các tệp SQL trên `JdbcTemplate` (kèm test dữ liệu sai cho `f1_promotions.sql`) và bộ test tích hợp/đồng thời bằng `MockMvc` + `TestRestTemplate` | Giữ và chạy `./gradlew.bat test` xác nhận toàn bộ test đều xanh |
