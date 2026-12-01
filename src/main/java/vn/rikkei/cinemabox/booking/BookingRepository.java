package vn.rikkei.cinemabox.booking;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository truy cập dữ liệu đặt vé. */
public interface BookingRepository extends JpaRepository<Booking, Long> {

    /** Khoá dòng vé đang thao tác (SELECT ... FOR UPDATE) để tránh hai request huỷ vé đồng thời cộng trả ghế hai lần. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM Booking b WHERE b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);
}
