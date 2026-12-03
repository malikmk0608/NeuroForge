package com.neuroforge.provisioning;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.neuroforge.NeuroForgeApplication;
import java.net.URI;
import org.springframework.boot.SpringApplication;
import org.springframework.context.annotation.Bean;

public class LocalGitHubTestApplication {
    public static void main(String[] args) {
        new SpringApplication(NeuroForgeApplication.class, LocalGitHubTestApplication.class).run(args);
    }

    @Bean
    ApplicationConnector localGitHub(ObjectMapper json) {
        int port = Integer.parseInt(System.getenv("NEUROFORGE_TEST_GITHUB_PORT"));
        return new GitHubConnector(json, "synthetic-test-token", URI.create("http://127.0.0.1:" + port));
    }
}
