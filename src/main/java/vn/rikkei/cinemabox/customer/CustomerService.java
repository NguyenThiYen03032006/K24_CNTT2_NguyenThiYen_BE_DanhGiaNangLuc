package vn.rikkei.cinemabox.customer;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.BadRequestException;
import vn.rikkei.cinemabox.common.DuplicateException;
import vn.rikkei.cinemabox.common.PageResponse;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;

/** Tầng nghiệp vụ quản lý khách hàng: tạo mới, xem chi tiết và liệt kê phân trang. */
@Service
@Transactional(readOnly = true)
public class CustomerService {

    private static final int MAX_PAGE_SIZE = 20;

    private final CustomerRepository customerRepository;

    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    /** Tạo mới khách hàng; kiểm tra trùng email và gán hạng mặc định STANDARD nếu không truyền. */
    @Transactional
    public CustomerResponse create(CustomerRequest req) {
        if (customerRepository.existsByEmail(req.email())) {
            throw new DuplicateException("Email đã tồn tại trong hệ thống: " + req.email());
        }

        Customer customer = new Customer();
        customer.setFullName(req.fullName());
        customer.setEmail(req.email());
        customer.setPhone(req.phone());
        customer.setMemberLevel(req.memberLevel() == null ? "STANDARD" : req.memberLevel());

        Customer saved = customerRepository.save(customer);
        return CustomerResponse.from(saved);
    }

    /** Lấy chi tiết khách hàng theo id, không thấy thì ném ResourceNotFoundException (404). */
    public CustomerResponse getById(Long id) {
        Customer customer = customerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng id=" + id));
        return CustomerResponse.from(customer);
    }

    /** Lấy danh sách khách hàng phân trang, sắp xếp theo createdAt giảm dần (khách mới nhất đứng đầu). */
    public PageResponse<CustomerResponse> list(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Tham số phân trang không hợp lệ: page >= 0 và size từ 1 đến " + MAX_PAGE_SIZE);
        }
        // Sắp xếp phụ theo id giảm dần để đảm bảo thứ tự ổn định khi hai bản ghi trùng createdAt
        PageRequest pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );
        Page<CustomerResponse> result = customerRepository.findAll(pageable).map(CustomerResponse::from);
        return PageResponse.from(result);
    }
}
