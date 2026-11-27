package dev.toluwalase.jobapp;


import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Scope;
import org.springframework.http.HttpHeaders;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.ObjectMapper;


/**
 * Main entry point for the JobApp application.
 * Demo-data seeding lives in {@code config.DemoDataSeeder}.
 */
@SpringBootApplication
@EnableScheduling
public class JobappApplication {

        public static void main(String[] args) {
                SpringApplication.run(JobappApplication.class, args);
        }

        /**
         * Configures a default RestClient.Builder bean for web requests and API
         * scrapers.
         *
         * @return RestClient.Builder instance
         */
        @Bean
        @Scope("prototype")
        public RestClient.Builder restClientBuilder() {
                return RestClient.builder()
                                .defaultHeader(HttpHeaders.USER_AGENT,
                                                "JobApp/1.0 (Job Market Ingestion Engine; +https://github.com/A2p3kt/job-app)");
        }

        /**
         * Configures an ObjectMapper bean for JSON parsing.
         *
         * @return ObjectMapper instance
         */
        @Bean
        public ObjectMapper objectMapper() {
                return new ObjectMapper();
        }
}
