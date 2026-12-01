package vn.rikkei.cinemabox.customer;
import org.springframework.stereotype.Service;

@Service
public class CustomerService{
    private final CustomerRepository customerRepository;

    public CustomerService(CustomerRepository customerRepository) {
        this.customerRepository = customerRepository;
    }

    public CustomerRepository getCustomerRepository() {
        return customerRepository;
    }
}