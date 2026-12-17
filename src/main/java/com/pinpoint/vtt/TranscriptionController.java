package com.pinpoint.vtt;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/transcriptions")
public class TranscriptionController {
    private static final Logger log = LoggerFactory.getLogger(TranscriptionController.class);
    private final TranscriptionProvider provider;

    public TranscriptionController(TranscriptionProvider provider) {
        this.provider = provider;
    }

    public record TranscriptionResponse(String text) { }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public TranscriptionResponse transcribe(@RequestParam MultipartFile audio, HttpServletResponse response) {
        String requestId = UUID.randomUUID().toString();
        response.setHeader("X-Request-ID", requestId);
        MDC.put("vttRequestId", requestId);
        long started = System.nanoTime();
        log.info("Transcription [{}] request received: {} bytes", requestId, audio.getSize());
        Path temporary = null;
        try {
            if (audio.isEmpty()) {
                throw new TranscriptionException(HttpStatus.BAD_REQUEST, "Provide a nonempty audio file in the audio field.");
            }
            // Generated filenames avoid trusting the client's filename or extension.
            temporary = Files.createTempFile("pinpoint-audio-", ".audio");
            audio.transferTo(temporary);
            logWaveMetadata(temporary, requestId);
            String transscript = provider.transcribe(temporary);
            log.info("Transription result: " + transscript);
            log.info("Transcription [{}] returning HTTP 200 after {}ms", requestId,
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
            return new TranscriptionResponse(transscript);
        } catch (TranscriptionException exception) {
            log.warn("Transcription [{}] returning HTTP {} after {}ms: {}", requestId, exception.status().value(),
                    TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started), exception.getMessage());
            throw exception;
        } catch (IOException exception) {
            log.warn("Transcription [{}] could not process uploaded audio", requestId, exception);
            throw new TranscriptionException(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to process the uploaded audio.");
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException exception) {
                    log.warn("Unable to remove temporary audio", exception);
                }
            }
            MDC.remove("vttRequestId");
        }
    }

    private void logWaveMetadata(Path audio, String requestId) {
        // Pinpoint sends a standard 44-byte PCM WAV header. Other supported formats are passed through unchanged.
        try (var stream = Files.newInputStream(audio)) {
            byte[] bytes = stream.readNBytes(44);
            if (bytes.length != 44 || !new String(bytes, 0, 4, StandardCharsets.US_ASCII).equals("RIFF") ||
                    !new String(bytes, 8, 4, StandardCharsets.US_ASCII).equals("WAVE") ||
                    !new String(bytes, 36, 4, StandardCharsets.US_ASCII).equals("data")) return;
            var header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            int byteRate = header.getInt(28);
            if (byteRate <= 0) return;
            double seconds = Math.round(Integer.toUnsignedLong(header.getInt(40)) * 100.0 / byteRate) / 100.0;
            log.info("Transcription [{}] WAV metadata: duration={}s sampleRate={} channels={} bits={}", requestId,
                    seconds, header.getInt(24), Short.toUnsignedInt(header.getShort(22)), Short.toUnsignedInt(header.getShort(34)));
        } catch (IOException exception) {
            log.debug("Transcription [{}] audio metadata unavailable", requestId);
        }
    }
}
