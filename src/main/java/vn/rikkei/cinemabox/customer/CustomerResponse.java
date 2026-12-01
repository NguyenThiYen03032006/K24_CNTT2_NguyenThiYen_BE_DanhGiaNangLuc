package vn.rikkei.cinemabox.customer;

public class CustomerResponse {
    private Long id;
    private String fullName;
    private String email;
    private String phone;
    private String memberLevel;

    public CustomerResponse(Long id, String fullName, String email, String phone, String memberLevel) {
        this.id = id;
        this.fullName = fullName;
        this.email = email;
        this.phone = phone;
        this.memberLevel = memberLevel;
    }

    public Long getId() { return id; }
    public String getFullName() { return fullName; }
    public String getEmail() { return email; }
    public String getPhone() { return phone; }
    public String getMemberLevel() { return memberLevel; }
}