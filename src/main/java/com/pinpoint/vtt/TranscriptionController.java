package com.pinpoint.vtt;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    public TranscriptionResponse transcribe(@RequestParam MultipartFile audio) {
    	log.info("Transription request received");
        if (audio.isEmpty()) {
            throw new TranscriptionException(HttpStatus.BAD_REQUEST, "Provide a nonempty audio file in the audio field.");
        }
        Path temporary = null;
        try {
            // Generated filenames avoid trusting the client's filename or extension.
            temporary = Files.createTempFile("pinpoint-audio-", ".audio");
            audio.transferTo(temporary);
            String transscript = provider.transcribe(temporary);
            log.info("Transription result: " + transscript);
            return new TranscriptionResponse(transscript);
        } catch (IOException exception) {
            throw new TranscriptionException(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to process the uploaded audio.");
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException exception) {
                    log.warn("Unable to remove temporary audio", exception);
                }
            }
        }
    }
}
