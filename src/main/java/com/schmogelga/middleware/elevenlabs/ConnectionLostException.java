package com.schmogelga.middleware.elevenlabs;

/** The agent WebSocket closed or failed before the turn completed. */
public class ConnectionLostException extends ElevenLabsException {

  public ConnectionLostException(String message) {
    super(message);
  }
}
