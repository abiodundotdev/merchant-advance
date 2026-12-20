package io.github.abiodundotdev.advance;

import java.time.Clock;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableJpaRepositories(considerNestedRepositories = true)
public class MerchantAdvanceApplication {
    public static void main(String[] args) {
        SpringApplication.run(MerchantAdvanceApplication.class, args);
    }

    @Bean
    Clock clock() { return Clock.systemUTC(); }
}
