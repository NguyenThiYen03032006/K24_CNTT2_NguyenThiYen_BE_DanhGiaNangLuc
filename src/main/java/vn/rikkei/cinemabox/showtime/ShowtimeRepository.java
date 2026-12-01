package vn.rikkei.cinemabox.showtime;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository truy cập dữ liệu suất chiếu. */
public interface ShowtimeRepository extends JpaRepository<Showtime, Long> {

    /**
     * Đọc suất chiếu kèm khoá bi quan (SELECT ... FOR UPDATE) để tránh các giao dịch đồng thời
     * đọc cùng số ghế trống rồi trừ vượt quá giới hạn.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Showtime s WHERE s.id = :id")
    Optional<Showtime> findByIdForUpdate(@Param("id") Long id);
}
