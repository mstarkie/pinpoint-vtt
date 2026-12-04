package com.pinpoint.vtt;

import java.nio.file.Path;

public interface TranscriptionProvider {
    String transcribe(Path audio);
}
