package com.geodemo.service;

import com.geodemo.config.EngineKeyStore;
import com.geodemo.config.EngineProperties;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public record ModelWriter(EngineProperties engines, EngineKeyStore keys, OpenAiCompatClient client) {
    public ProbeResult generate(String instruction) {
        var engine = keys.apply("deepseek", engines.getEngines().get("deepseek"));
        if (!ProbeResult.isUsable(engine))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请先配置 DeepSeek API Key");
        var result = client.chat(engine, instruction);
        if (!result.ok() || result.answer.length() > 5500)
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"未获得可用文本，请检查引擎状态或缩短内容");
        return result;
    }
}
