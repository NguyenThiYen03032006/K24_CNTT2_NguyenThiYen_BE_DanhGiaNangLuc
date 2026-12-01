package vn.rikkei.cinemabox;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Kiểm thử API khách hàng (tạo mới, xem chi tiết, phân trang, validation và xử lý lỗi). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CustomerApiTest {

    @Autowired
    private MockMvc mvc;

    /** Tạo khách hàng không gửi memberLevel -> mặc định STANDARD, trả 201 và đủ trường. */
    @Test
    void createCustomer_validWithDefaults_returns201AndReadable() throws Exception {
        String body = """
                {
                  "fullName": "Trần Thị Thu",
                  "email": "thu.tran.test@example.com",
                  "phone": "0912345678"
                }
                """;
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.fullName").value("Trần Thị Thu"))
                .andExpect(jsonPath("$.email").value("thu.tran.test@example.com"))
                .andExpect(jsonPath("$.phone").value("0912345678"))
                .andExpect(jsonPath("$.memberLevel").value("STANDARD"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());
    }

    /** Tạo khách hàng hạng GOLD và bỏ qua phone (NULL hợp lệ). */
    @Test
    void createCustomer_goldWithoutPhone_returns201() throws Exception {
        String body = """
                {
                  "fullName": "Lê Minh",
                  "email": "minh.le.gold@example.com",
                  "memberLevel": "GOLD"
                }
                """;
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.memberLevel").value("GOLD"))
                .andExpect(jsonPath("$.phone").isEmpty());
    }

    /** Dữ liệu vi phạm Bean Validation -> trả 400 VALIDATION_FAILED kèm cả 4 lỗi trong details. */
    @Test
    void createCustomer_validationErrors_returns400WithDetails() throws Exception {
        String body = """
                {
                  "fullName": "   ",
                  "email": "khong-hop-le",
                  "phone": "12345",
                  "memberLevel": "VIP"
                }
                """;
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details.length()").value(4));
    }

    /** Trùng email đã có trong hệ thống -> trả 409 CONFLICT. */
    @Test
    void createCustomer_duplicateEmail_returns409Conflict() throws Exception {
        String body = """
                {
                  "fullName": "Trùng Email",
                  "email": "an.nguyen@example.com"
                }
                """;
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("CONFLICT"));
    }

    /** Body JSON sai cú pháp -> trả 400 BAD_REQUEST, không rơi vào 500. */
    @Test
    void createCustomer_malformedJson_returns400BadRequest() throws Exception {
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ bad json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }

    /** Xem chi tiết khách hàng tồn tại (200) và không tồn tại (404 NOT_FOUND). */
    @Test
    void getCustomer_existingAndMissing() throws Exception {
        mvc.perform(get("/api/customers/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.fullName").value("Nguyễn Văn An"));

        mvc.perform(get("/api/customers/99999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    /** Kiểm tra phân trang mặc định, thứ tự createdAt giảm dần, trang vượt quá và tham số sai. */
    @Test
    void listCustomers_paginationAndBadParams() throws Exception {
        // Mặc định page=0, size=5, sắp xếp createdAt giảm dần (id=8 mới nhất đứng đầu)
        mvc.perform(get("/api/customers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.totalElements").value(8))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].id").value(8));

        // Trang vượt quá số trang hiện có -> content rỗng, totalElements giữ nguyên
        mvc.perform(get("/api/customers?page=5&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(8));

        // Tham số page âm, size > 20 hoặc không phải số -> 400 BAD_REQUEST
        mvc.perform(get("/api/customers?page=-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/customers?size=21"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/customers?page=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }
}
