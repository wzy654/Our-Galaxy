package com.ourgalaxy.ai.client;

import java.util.List;

public interface CompanionModelClient {

    ModelCompletion complete(List<LlmMessage> messages);
}
