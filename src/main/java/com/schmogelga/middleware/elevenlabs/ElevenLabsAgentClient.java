package com.schmogelga.middleware.elevenlabs;

public interface ElevenLabsAgentClient {

  /**
   * Sends one user text turn to the agent in the conversation identified by {@code conversationKey}
   * (the sender's wa_id) and returns the agent's text reply. Calls for the same key must not run
   * concurrently.
   */
  String ask(String conversationKey, String userText);
}
