package com.geodemo.service;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.geodemo.config.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public record StudioModel(EngineProperties config, EngineKeyStore keys, OpenAiCompatClient client, ObjectMapper json) {
    public EngineProperties.Engine engine() {
        var e=keys.apply("deepseek",config.getEngines().get("deepseek"));
        if (!ProbeResult.isUsable(e)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请先配置 DeepSeek 密钥");
        return e;
    }

    public JsonNode turn(EngineProperties.Engine engine, ArrayNode messages, ArrayNode tools, boolean require) {
        var body=json.createObjectNode().put("model",engine.getModel()).put("temperature",0).put("max_tokens",2400);
        body.putObject("thinking").put("type","disabled");
        body.set("messages",messages);
        if (tools!=null) {
            body.set("tools",tools);
            if (require) body.put("tool_choice","required");
        }
        try {
            var root=client.complete(engine,body);
            var choice=root.path("choices").path(0);
            var answer=choice.path("message");
            if ("length".equals(choice.path("finish_reason").asText()) ||
                    (answer.path("content").asText("").isBlank() && answer.path("tool_calls").isEmpty()))
                throw new IllegalStateException("模型回答为空或被截断，请缩短任务");
            return answer;
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,e.getMessage());
        }
    }
}
