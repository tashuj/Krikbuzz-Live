package com.krikbuzz.ai;

import java.util.Optional;

/** Provider-agnostic text completion. Empty result means "unavailable": callers must have a fallback. */
public interface LlmClient {
    boolean available();

    Optional<String> complete(String system, String user, long timeoutMs);
}
