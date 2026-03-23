package com.baseline.ingest;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class AnalysisParseTest {
    @Test
    void parsesOutputTextJson() throws Exception {
        String response = """
                {
                  "output": [
                    {
                      "type": "message",
                      "content": [
                        {"type": "output_text", "text": "{\\"summary\\":\\"S1. S2.\\",\\"topics\\":[\\"t1\\",\\"t2\\"],\\"source_take\\":\\"Take.\\"}"}
                      ]
                    }
                  ]
                }
                """;
        OpenAiResponsesClient.AnalysisPayload payload = OpenAiResponsesClient.parseResponse(response);
        assertEquals("S1. S2.", payload.summary());
        assertEquals(2, payload.topics().size());
        assertEquals("Take.", payload.sourceTake());
    }
}
