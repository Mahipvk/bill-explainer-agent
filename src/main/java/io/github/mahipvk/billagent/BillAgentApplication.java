package io.github.mahipvk.billagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class BillAgentApplication {
    public static void main(String[] args) {
        SpringApplication.run(BillAgentApplication.class, args);
    }
}
