package com.schmogelga.middleware;

import com.schmogelga.middleware.config.ElevenLabsProperties;
import com.schmogelga.middleware.config.MetaProperties;
import com.schmogelga.middleware.config.WhatsAppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({
  MetaProperties.class,
  WhatsAppProperties.class,
  ElevenLabsProperties.class
})
public class MiddlewareApplication {

  public static void main(String[] args) {
    SpringApplication.run(MiddlewareApplication.class, args);
  }
}
