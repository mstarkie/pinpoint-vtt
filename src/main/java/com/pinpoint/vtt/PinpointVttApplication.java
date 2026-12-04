package com.pinpoint.vtt;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class PinpointVttApplication {
    public static void main(String[] args) {
        SpringApplication.run(PinpointVttApplication.class, args);
    }
}
