package com.schmogelga.middleware.elevenlabs;

public class ElevenLabsException extends RuntimeException {

  public ElevenLabsException(String message) {
    super(message);
  }

  public ElevenLabsException(String message, Throwable cause) {
    super(message, cause);
  }
}
