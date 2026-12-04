package com.pinpoint.vtt;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("pinpoint.transcription.whisper")
public record WhisperProperties(String python, Path ffmpegDirectory, String model,
                                String language, String device, Duration timeout) {
    public WhisperProperties {
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("Whisper timeout must be positive");
        }
    }
}
