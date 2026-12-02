package com.schmogelga.middleware.elevenlabs;

public interface ElevenLabsAgentClient {

  /** Sends one user text turn to the configured agent and returns the agent's text reply. */
  String ask(String userText);
}
