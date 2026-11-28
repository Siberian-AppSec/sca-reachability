package org.cvepath.experiment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class Application {

    static final String STARTUP_MESSAGE = "CVE-Path experiment application started successfully.";

    public static void main(String[] args) {
        System.out.println(STARTUP_MESSAGE);
        System.out.println("Base structure is ready. Functional modules are not implemented yet.");
        SpringApplication.run(Application.class, args);
    }
}
