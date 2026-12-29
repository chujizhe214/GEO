package com.geodemo.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.geodemo.config.EngineProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 国内主流引擎的 API 基本都提供了 OpenAI 兼容端点，因此采集侧只需要一份实现，
 * 差异全部收敛到 EngineProperties 的 base-url / model / path 上。
 */
@Component
public class OpenAiCompatClient {

    private final ObjectMapper mapper = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    public ProbeResult chat(EngineProperties.Engine engine, String prompt) {
        long start = System.currentTimeMillis();
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", engine.getModel());
            body.put("stream", false);
            body.put("temperature", 0.7);

            ArrayNode messages = body.putArray("messages");
            ObjectNode user = messages.addObject();
            user.put("role", "user");
            user.put("content", prompt);

            if (engine.isSearch()) {
                if ("api.deepseek.com".equalsIgnoreCase(URI.create(engine.endpoint()).getHost())) {
                    body.putObject("thinking").put("type", "disabled");
                    body.putArray("tools").addObject().put("type", "deepseek_web_search");
                    user.put("content", "请联网检索并标注引用来源，按问题原意作答。\n" + prompt);
                } else {
                    body.put("enable_search", true);
                    body.putObject("search_options").put("forced_search", true)
                            .put("enable_source", true).put("enable_citation", true)
                            .put("citation_format", "[ref_<number>]");
                }
            }
            JsonNode root = complete(engine, body);
            int elapsed = (int) (System.currentTimeMillis() - start);
            ProbeResult result = new ProbeResult();
            result.latencyMs = elapsed;

            JsonNode choices = root.path("choices");
            if (choices.isArray() && choices.size() > 0) {
                result.answer = choices.get(0).path("message").path("content").asText("");
            }
            if (result.answer == null || result.answer.isBlank()) {
                return ProbeResult.failed("引擎返回空回答", elapsed);
            }

            JsonNode usage = root.path("usage");
            result.tokensIn = usage.path("prompt_tokens").asInt(0);
            result.tokensOut = usage.path("completion_tokens").asInt(0);

            if (engine.isSearch() && "api.deepseek.com".equalsIgnoreCase(URI.create(engine.endpoint()).getHost())
                    && !searched(root)) {
                return ProbeResult.failed("模型未完成联网搜索，本次不计为联网样本", elapsed);
            }
            parseSources(root, result);
            return result;
        } catch (Exception e) {
            return ProbeResult.failed(e.getMessage(), (int) (System.currentTimeMillis() - start));
        }
    }

    public ProbeResult dashScope(EngineProperties.Engine engine,String prompt) {
        long start=System.currentTimeMillis();
        try {
            var body=mapper.createObjectNode().put("model",engine.getModel());
            body.putObject("input").putArray("messages").addObject().put("role","user").put("content",prompt);
            var parameters=body.putObject("parameters").put("result_format","message")
                    .put("temperature",0.7).put("enable_search",true).put("enable_thinking",false);
            parameters.putObject("search_options").put("forced_search",true).put("enable_source",true)
                    .put("enable_citation",true).put("citation_format","[ref_<number>]");
            var root=request(engine,body,URI.create("https://dashscope.aliyuncs.com/api/v1/services/aigc/text-generation/generation"));
            return parseDashScope(root,(int)(System.currentTimeMillis()-start));
        } catch (Exception e) {
            return ProbeResult.failed(e.getMessage(),(int)(System.currentTimeMillis()-start));
        }
    }

    static ProbeResult parseDashScope(JsonNode root,int millis) {
        var output=root.path("output");
        var result=new ProbeResult();
        result.latencyMs=millis;
        result.answer=output.path("choices").path(0).path("message").path("content").asText("");
        result.tokensIn=root.path("usage").path("input_tokens").asInt();
        result.tokensOut=root.path("usage").path("output_tokens").asInt();
        if (!result.ok()) return ProbeResult.failed("百炼未返回有效回答",millis);
        parseSources(output,result);
        if (result.builtinCitations.isEmpty()) return ProbeResult.failed("百炼未提供可核实的联网来源",millis);
        return result;
    }

    static boolean searched(JsonNode root) {
        var groups=root.path("choices").path(0).path("message").path("server_tool_calls");
        for (var group:groups) for (var call:group.path("calls"))
            if ("deepseek_web_search".equals(call.path("type").asText()) && "completed".equals(call.path("status").asText()))
                return true;
        return false;
    }

    static void parseSources(JsonNode root, ProbeResult result) {
        var message = root.path("choices").path(0).path("message");
        for (var mark : message.path("annotations")) {
            add(result, mark.path("url_citation"), "CITED");
        }
        for (var group : message.path("server_tool_calls")) {
            for (var call : group.path("calls")) {
                for (var source : call.path("sources")) add(result, source, "SEARCH_RESULT");
            }
        }
        for (var source : root.path("search_info").path("search_results")) {
            String index = source.path("index").asText("");
            boolean cited = !index.isEmpty() && result.answer.contains("[ref_" + index + "]");
            add(result, source, cited ? "CITED" : "SEARCH_RESULT");
        }
    }

    private static void add(ProbeResult result, JsonNode item, String origin) {
        String url = item.path("url").asText("").replaceFirst("#[0-9]+$", "");
        if (url.isEmpty()) return;
        var d = new ProbeResult.Draft(url, item.path("title").asText(""),
                item.path("snippet").asText(item.path("content").asText("")));
        d.origin = origin;
        result.builtinCitations.add(d);
    }

    public JsonNode complete(EngineProperties.Engine engine, ObjectNode body) {
        return request(engine,body,URI.create(engine.endpoint()));
    }

    private JsonNode request(EngineProperties.Engine engine,ObjectNode body,URI endpoint) {
        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(90))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Authorization", "Bearer " + engine.getApiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) throw new IllegalStateException(
                    "模型请求失败 HTTP " + response.statusCode() + "，请检查配置、工具支持及额度");
            return mapper.readTree(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("请求已中断");
        } catch (java.io.IOException e) {
            throw new IllegalStateException("模型连接失败或响应格式错误");
        }
    }
}
