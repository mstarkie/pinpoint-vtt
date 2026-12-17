package com.pinpoint.vtt;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;

@Component
@ConditionalOnProperty(name = "pinpoint.transcription.provider", havingValue = "whisper", matchIfMissing = true)
public class WhisperTranscriptionProvider implements TranscriptionProvider {
    private static final Logger log = LoggerFactory.getLogger(WhisperTranscriptionProvider.class);
    private final WhisperProperties properties;
    private final Semaphore capacity = new Semaphore(1);

    public WhisperTranscriptionProvider(WhisperProperties properties) {
        this.properties = properties;
    }

    @Override
    public String transcribe(Path audio) {
        if (!capacity.tryAcquire()) {
            throw new TranscriptionException(HttpStatus.TOO_MANY_REQUESTS, "Transcription is busy. Try again shortly.");
        }
        Path output = null;
        Process process = null;
        long started = System.nanoTime();
        String requestId = MDC.get("vttRequestId");
        try {
            output = Files.createTempDirectory("pinpoint-whisper-");
            var command = new ProcessBuilder(properties.python(), "-m", "whisper", audio.toString(),
                    "--model", properties.model(), "--language", properties.language(),
                    "--task", "transcribe", "--device", properties.device(), "--fp16", "False",
                    "--output_format", "txt", "--output_dir", output.toString(), "--verbose", "False");
            if (properties.ffmpegDirectory() != null) {
                var environment = command.environment();
                environment.put("PATH", properties.ffmpegDirectory() + File.pathSeparator
                        + environment.getOrDefault("PATH", ""));
            }
            // Redirect both streams so a full pipe cannot block a long transcription.
            command.redirectErrorStream(true);
            command.redirectOutput(output.resolve("process.log").toFile());
            log.info("Whisper [{}] starting: model={} device={} timeout={}s inputBytes={}",
                    requestId, properties.model(), properties.device(), properties.timeout().toSeconds(), Files.size(audio));
            process = command.start();
            log.info("Whisper [{}] process started: pid={}", requestId, process.pid());
            if (!process.waitFor(properties.timeout().toMillis(), TimeUnit.MILLISECONDS)) {
                log.warn("Whisper [{}] timed out after {}s: pid={} model={} device={}",
                        requestId, elapsedSeconds(started), process.pid(), properties.model(), properties.device());
                logFailureOutput(output, requestId);
                throw new TranscriptionException(HttpStatus.GATEWAY_TIMEOUT, "Transcription exceeded the configured time limit.");
            }
            if (process.exitValue() != 0) {
                log.warn("Whisper [{}] exited with code {} after {}s", requestId, process.exitValue(), elapsedSeconds(started));
                logFailureOutput(output, requestId);
                throw new TranscriptionException(HttpStatus.BAD_GATEWAY,
                        "Transcription failed. Check the audio file, model, Python, and FFmpeg configuration.");
            }
            String inputName = audio.getFileName().toString();
            int extension = inputName.lastIndexOf('.');
            String stem = extension > 0 ? inputName.substring(0, extension) : inputName;
            String text = Files.readString(output.resolve(stem + ".txt"), StandardCharsets.UTF_8).trim();
            log.info("Whisper [{}] completed in {}s: textCharacters={}", requestId, elapsedSeconds(started), text.length());
            return text;
        } catch (IOException exception) {
            logFailureOutput(output, requestId);
            log.warn("Unable to run transcription", exception);
            throw new TranscriptionException(HttpStatus.SERVICE_UNAVAILABLE, "The transcription provider is unavailable.");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new TranscriptionException(HttpStatus.SERVICE_UNAVAILABLE, "Transcription was interrupted.");
        } finally {
            if (process != null && process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
            removeTemporaryOutput(output);
            capacity.release();
        }
    }

    private double elapsedSeconds(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) / 1000.0;
    }

    private void logFailureOutput(Path output, String requestId) {
        if (output == null || !Files.isRegularFile(output.resolve("process.log"))) return;
        try (var channel = Files.newByteChannel(output.resolve("process.log"), StandardOpenOption.READ)) {
            var buffer = ByteBuffer.allocate(4096);
            channel.position(Math.max(0, channel.size() - buffer.capacity()));
            int count = channel.read(buffer);
            String tail = count <= 0 ? "No process output was written." :
                    new String(buffer.array(), 0, count, StandardCharsets.UTF_8).replace('\r', '\n').strip();
            log.warn("Whisper [{}] diagnostic output (last 4096 bytes): {}", requestId, tail);
        } catch (IOException exception) {
            log.warn("Whisper [{}] diagnostic output could not be read: {}", requestId, exception.getMessage());
        }
    }

    private void removeTemporaryOutput(Path output) {
        if (output == null) {
            return;
        }
        try {
            FileSystemUtils.deleteRecursively(output);
        } catch (IOException exception) {
            log.warn("Unable to remove temporary transcription output", exception);
        }
    }
}
