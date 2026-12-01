package vn.rikkei.cinemabox.customer;

import org.springframework.data.jpa.repository.JpaRepository;

/** Repository truy cập dữ liệu khách hàng. */
public interface CustomerRepository extends JpaRepository<Customer, Long> {

    /** Kiểm tra email đã tồn tại hay chưa để trả về 409 CONFLICT trước khi lưu. */
    boolean existsByEmail(String email);
}
