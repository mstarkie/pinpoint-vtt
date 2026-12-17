package com.pinpoint.vtt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TranscriptionController.class)
@Import(TranscriptionControllerTest.ProviderConfiguration.class)
class TranscriptionControllerTest {
    @Autowired MockMvc mvc;
    @Autowired StubProvider provider;

    @TestConfiguration
    static class ProviderConfiguration {
        @Bean
        StubProvider provider() {
            return new StubProvider();
        }
    }

    static class StubProvider implements TranscriptionProvider {
        Path audio;
        byte[] received;
        TranscriptionException failure;

        @Override
        public String transcribe(Path audio) {
            this.audio = audio;
            try {
                received = Files.readAllBytes(audio);
            } catch (java.io.IOException exception) {
                throw new java.io.UncheckedIOException(exception);
            }
            if (failure != null) {
                throw failure;
            }
            return "Inspect the bracket.";
        }
    }

    @BeforeEach
    void resetProvider() {
        provider.audio = null;
        provider.received = null;
        provider.failure = null;
    }

    @Test
    void returnsProviderTextAndDeletesTemporaryAudio() throws Exception {
        mvc.perform(multipart("/api/v1/transcriptions").file(
                new MockMultipartFile("audio", "../../note.wav", "audio/wav", new byte[]{1, 2, 3})))
                .andExpect(status().isOk()).andExpect(header().exists("X-Request-ID"))
                .andExpect(jsonPath("$.text").value("Inspect the bracket."));
        assertThat(provider.received).containsExactly(new byte[]{1, 2, 3});
        assertThat(provider.audio).doesNotExist();
    }

    @Test
    void rejectsEmptyAndMissingAudio() throws Exception {
        mvc.perform(multipart("/api/v1/transcriptions").file(
                new MockMultipartFile("audio", new byte[0]))).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/v1/transcriptions")).andExpect(status().isBadRequest());
        assertThat(provider.audio).isNull();
    }

    @Test
    void reportsProviderFailureAndDeletesTemporaryAudio() throws Exception {
        provider.failure = new TranscriptionException(HttpStatus.GATEWAY_TIMEOUT, "Transcription timed out.");
        mvc.perform(multipart("/api/v1/transcriptions").file(
                new MockMultipartFile("audio", new byte[]{1})))
                .andExpect(status().isGatewayTimeout())
                .andExpect(header().exists("X-Request-ID"))
                .andExpect(jsonPath("$.detail").value("Transcription timed out."));
        assertThat(provider.audio).doesNotExist();
    }
}
