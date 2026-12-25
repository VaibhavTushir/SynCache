package org.vaibhav.syncache;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.vaibhav.syncache.config.SynCacheProperties;

@SpringBootApplication
@EnableConfigurationProperties(SynCacheProperties.class)
public class SynCacheApplication {

    public static void main(String[] args) {
        SpringApplication.run(SynCacheApplication.class, args);
    }

}
