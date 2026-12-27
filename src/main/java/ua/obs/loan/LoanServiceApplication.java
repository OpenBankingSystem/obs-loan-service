package ua.obs.loan;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import ua.obs.tls.HybridTls;

@SpringBootApplication
@EnableScheduling
public class LoanServiceApplication {
    public static void main(String[] args) {
        HybridTls.require();
        SpringApplication.run(LoanServiceApplication.class, args);
    }
    @Bean Clock clock() { return Clock.systemUTC(); }
}
