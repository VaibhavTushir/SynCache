package org.vaibhav.syncache;

import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.vaibhav.syncache.llm.OllamaClient;

@SpringBootApplication
public class SynCacheApplication {

    public static void main(String[] args) {
        SpringApplication.run(SynCacheApplication.class, args);
    }

}
