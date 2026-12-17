# Pinpoint Voice to Text

Spring Boot REST service for uploading a dictated note and receiving its transcription.
The controller depends on `TranscriptionProvider`. The configured `whisper` provider runs
the existing local Python Whisper installation, which uses FFmpeg to decode audio.

## Run in Spring Tools for Eclipse

1. Choose **File > Import > Gradle > Existing Gradle Project**.
2. Select this project's folder and finish the import.
3. Select the Gradle wrapper and use a Java 17 JDK for the Gradle JVM.
4. Right-click `PinpointVttApplication` and choose **Run As > Spring Boot App**.
5. Open `http://127.0.0.1:8080/actuator/health` to check that the web service is running.

The health endpoint checks the web application. A successful audio request verifies Whisper and FFmpeg.

From PowerShell in the project folder, use `.\gradlew.bat test` and `.\gradlew.bat bootRun`.
The first Gradle build downloads Gradle and dependencies.

## API

Send `POST /api/v1/transcriptions` with `multipart/form-data` and one file part named `audio`.
WAV, M4A, and other audio formats that the configured provider can decode are accepted.
An empty transcription returns an empty text string.

```powershell
curl.exe --fail-with-body -F "audio=@C:/Users/hikem/OneDrive/Documents/Sound Recordings/Recording.m4a" http://127.0.0.1:8080/api/v1/transcriptions
```

```json
{"text":"There is a loose bracket behind the control panel."}
```

Errors use HTTP status codes and Problem Detail JSON. Missing or empty audio returns 400,
oversized uploads return 413, a busy provider returns 429, provider failures return 502 or 503,
and a transcription timeout returns 504. Each request uses temporary files that are removed afterward.

## Configuration

Defaults in `src/main/resources/application.properties` match the local installation.
Set environment variables in the Eclipse run configuration to override them.

| Variable | Default |
| --- | --- |
| `WHISPER_PYTHON` | `C:/dev/Pinpoint-Backend/whisper/.venv/Scripts/python.exe` |
| `FFMPEG_DIRECTORY` | `C:/tools/ffmpeg/ffmpeg-9.1-essentials_build/bin` |
| `WHISPER_MODEL` | `base.en` |
| `WHISPER_LANGUAGE` | `en` |
| `WHISPER_DEVICE` | `cpu` |
| `WHISPER_TIMEOUT` | `120s` |
| `VTT_BIND_ADDRESS` | `127.0.0.1` |
| `VTT_PORT` | `8080` |
| `VTT_PROVIDER` | `whisper` |

Model weights are cached under the account running the server. The first use of a model can
download its weights and take longer. This initial adapter starts Python and loads the model
for each request. It accepts one transcription at a time to bound CPU and memory usage.

## Call from Magic Leap 2

Set `VTT_BIND_ADDRESS=0.0.0.0` in the Eclipse run configuration and restart the service.
Allow inbound TCP 8080 on the Windows private network firewall when prompted.
Use the PC's LAN address in Unity, for example `http://192.168.1.50:8080/api/v1/transcriptions`.
The PC and headset need a network route to one another. Android HTTP requests require an
appropriate cleartext network policy. This local prototype has no authentication and is intended
for a trusted development network. Use TLS and authentication before wider deployment.

## Replace the transcription engine

Implement `TranscriptionProvider.transcribe(Path audio)` and register it as a Spring bean selected
by a different `pinpoint.transcription.provider` value. Return the recognized text or throw a
`TranscriptionException` for an expected provider failure. Set `VTT_PROVIDER` to select that bean.
The endpoint, multipart field, and JSON response remain the same. This also supports an adapter
that calls a continuously running model service.

## Transcription diagnostics

Each accepted upload receives an `X-Request-ID` response header. Console messages use that same ID to show upload size, PCM WAV duration/sample rate when available, Whisper process ID/model/device, elapsed processing time, and the final HTTP status. Whisper failures log the last 4096 bytes of process diagnostics before the temporary output is cleaned up. Audio and temporary process logs are still deleted after each request.

The default server processing timeout remains **120 seconds**, and the Magic Leap client waits **150 seconds**. A server timeout returns HTTP **504**; it does not require an unhandled Java exception. Other useful statuses are **429** (provider busy), **502** (Whisper process failed), and **503** (provider unavailable). The headset distinguishes these errors and logs the server detail and request ID. HTTP **0** in the headset log means no HTTP response was received, which can indicate a client timeout or connection failure.

For a failed request, locate its request ID and look for `Whisper ... starting`, `process started`, `completed` or `timed out`, and `returning HTTP ...`. This distinguishes an engine timeout from a completed response that did not reach the headset. A long timeout should be investigated before increasing `WHISPER_TIMEOUT`; the client timeout must remain longer than the server limit if that limit is changed.
