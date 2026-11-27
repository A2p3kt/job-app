package dev.toluwalase.jobapp.service;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import dev.toluwalase.jobapp.domain.JobCategory;
import dev.toluwalase.jobapp.domain.JobPosting;
import dev.toluwalase.jobapp.domain.JobPostingRepository;

/**
 * The daily kit-generation quota, end to end through the web and API layers.
 * Gemini is disabled explicitly so a developer's local .env key is never used.
 */
@SpringBootTest(properties = {
        "app.kits.daily-generation-limit=2",
        "gemini.api.key="
})
@AutoConfigureMockMvc
class KitQuotaIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JobPostingRepository jobRepository;
    @Autowired private ProfileService profileService;
    @Autowired private PasswordEncoder passwordEncoder;

    @MockitoBean private JobScraperService jobScraperService;

    @Test
    @DisplayName("Third new kit in 24h is refused (API 429, web flash); re-opening an existing kit is not")
    void dailyLimitIsEnforced() throws Exception {
        profileService.createUserWithProfile("quota-user", "quota@example.com",
                passwordEncoder.encode("quota-pass-1"), JobCategory.TECHNOLOGY);
        List<Long> jobIds = StreamSupport.stream(jobRepository.findAll().spliterator(), false)
                .map(JobPosting::getId).limit(3).toList();

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/kits/generate/" + jobIds.get(i)).with(user("quota-user")).with(csrf()))
                    .andExpect(status().isCreated());
        }

        mockMvc.perform(post("/api/v1/kits/generate/" + jobIds.get(2)).with(user("quota-user")).with(csrf()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.dailyLimit").value(2));

        mockMvc.perform(post("/kits/generate/" + jobIds.get(2)).with(user("quota-user")).with(csrf()))
                .andExpect(redirectedUrl("/jobs"))
                .andExpect(flash().attribute("errorMessage",
                        org.hamcrest.Matchers.containsString("limit of 2")));

        // Kits that already exist can still be opened.
        mockMvc.perform(post("/kits/generate/" + jobIds.get(0)).with(user("quota-user")).with(csrf()))
                .andExpect(redirectedUrlPattern("/kits/*/edit"));
    }
}
