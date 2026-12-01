package vn.rikkei.cinemabox.customer;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Body tạo mới khách hàng cho POST /api/customers. */
public record CustomerRequest(
        @NotBlank(message = "Họ tên không được để trống")
        @Size(max = 100, message = "Họ tên tối đa 100 ký tự")
        String fullName,

        @NotBlank(message = "Email không được để trống")
        @Email(message = "Email không đúng định dạng")
        @Size(max = 150, message = "Email tối đa 150 ký tự")
        String email,

        // null được phép (không bắt buộc); nếu truyền thì phải đủ 10 chữ số bắt đầu bằng 0
        @Pattern(regexp = "^0[0-9]{9}$", message = "Số điện thoại phải gồm đúng 10 chữ số, bắt đầu bằng 0")
        String phone,

        // null được phép (mặc định STANDARD); nếu truyền chỉ chấp nhận STANDARD hoặc GOLD
        @Pattern(regexp = "^(STANDARD|GOLD)$", message = "Hạng thành viên chỉ nhận STANDARD hoặc GOLD")
        String memberLevel) {
}
