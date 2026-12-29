package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.config.*;
import com.geodemo.domain.PromptResponse;
import com.geodemo.repo.PromptResponseRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

@Service
public class MonitoringPlatforms {
    private static final String LOCAL = "http://127.0.0.1:11434/api/";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final EngineProperties config;
    private final EngineKeyStore keys;
    private final ObjectMapper json;
    private final PromptResponseRepository responses;
    private final OpenAiCompatClient cloud;

    public MonitoringPlatforms(EngineProperties config, EngineKeyStore keys, ObjectMapper json,
                               PromptResponseRepository responses, OpenAiCompatClient cloud) {
        this.config=config; this.keys=keys; this.json=json; this.responses=responses; this.cloud=cloud;
    }

    public record Choice(String id,String platform,String name,String model,boolean local,boolean web,boolean ready) {}
    public record Target(Choice choice,EngineProperties.Engine engine) {}
    public record Batch(String id,List<PromptResponse> rows) {}

    Set<String> installed() {
        try {
            var req=HttpRequest.newBuilder(URI.create(LOCAL+"tags")).timeout(Duration.ofSeconds(3)).build();
            var response=http.send(req,HttpResponse.BodyHandlers.ofString());
            var names=new TreeSet<String>();
            if (response.statusCode()==200)
                for (var m:json.readTree(response.body()).path("models")) {
                    var name=m.path("name").asText("");
                    if (name.matches("[a-zA-Z0-9._/-]+:[a-zA-Z0-9._-]+") && !name.endsWith("-cloud")
                            && !name.endsWith(":cloud") && !m.hasNonNull("remote_host"))
                        names.add(name);
                }
            return names;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return Set.of();
        }
    }

    List<Target> catalog(boolean includeLocal) {
        List<Target> targets=new ArrayList<>();
        config.getEngines().forEach((id,configured)->{
            var e=keys.apply(id,configured);
            boolean ready=e.usable() && !e.getModel().isBlank();
            targets.add(new Target(new Choice(id,id,e.getName(),e.getModel(),false,e.isSearch(),ready),e));
            if (id.equals("qwen") && "dashscope.aliyuncs.com".equalsIgnoreCase(URI.create(e.endpoint()).getHost())) {
                var nativeWeb=e.copy();
                nativeWeb.setName("通义千问 · 百炼联网");nativeWeb.setSearch(true);
                targets.add(new Target(new Choice("qwen-native",id,nativeWeb.getName(),nativeWeb.getModel(),false,true,ready),nativeWeb));
            }
            if (id.equals("deepseek")) {
                var web=e.copy();
                web.setSearch(true);
                web.setName("DeepSeek 联网");
                targets.add(new Target(new Choice("deepseek-web",id,web.getName(),web.getModel(),false,true,ready),web));
            }
        });
        if (includeLocal) {
            for (String model:installed()) {
                var local=new EngineProperties.Engine();
                local.setName("Ollama · "+model);
                local.setModel(model);
                targets.add(new Target(new Choice("ollama/"+model,"ollama",local.getName(),model,true,false,true),local));
            }
        }
        return targets;
    }

    public List<Choice> choices() { return catalog(true).stream().map(Target::choice).toList(); }

    public List<Target> select(List<String> ids) {
        boolean defaults=ids==null || ids.isEmpty();
        if (!defaults && (ids.size()>6 || ids.stream().anyMatch(Objects::isNull) ||
                ids.size()!=new HashSet<>(ids).size()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请选择 1–6 个不重复的模型或模式");
        var all=catalog(!defaults && ids.stream().anyMatch(id->id.startsWith("ollama/")));
        var picked=all.stream().filter(t->t.choice.ready && (defaults ? !Set.of("deepseek-web","qwen-native").contains(t.choice.id)
                : ids.contains(t.choice.id))).toList();
        if (!defaults && picked.size()!=ids.size())
            throw new ResponseStatusException(HttpStatus.CONFLICT,"所选模型不可用，请刷新后检查密钥或本机 Ollama");
        return picked;
    }

    public ProbeResult chat(Target target,String prompt) {
        if ("qwen-native".equals(target.choice.id)) return cloud.dashScope(target.engine,prompt);
        return target.choice.local ? localChat(target.choice.model,prompt) : cloud.chat(target.engine,prompt);
    }

    // One local inference at a time to avoid swapping multi-GB model weights under load.
    private synchronized ProbeResult localChat(String model,String prompt) {
        long start=System.currentTimeMillis();
        try {
            var body=json.createObjectNode().put("model",model).put("stream",false).put("think",false);
            // This installed Qwen3 template emits analysis as chat content in free-form mode.
            boolean qwen=model.startsWith("qwen3:");
            boolean ordered=qwen && prompt.contains("按推荐顺序") && prompt.contains("候选");
            var messages=body.putArray("messages");
            if (qwen) {
                var format=body.putObject("format").put("type","object");
                var props=format.putObject("properties");
                if (ordered) {
                    props.putObject("recommendations").put("type","array").putObject("items").put("type","string");
                    format.putArray("required").add("recommendations");
                } else {
                    props.putObject("answer").put("type","string");
                    format.putArray("required").add("answer");
                }
                messages.addObject().put("role","system").put("content",ordered?
                        "用中文回答。recommendations 数组按照推荐顺序，每项是一条完整的品牌、车型与理由，不写序号。无可靠候选返回空数组。"
                        :"用中文回答。请在 JSON 的 answer 字段给出最终回答，勿复述用户问题。");
            }
            messages.addObject().put("role","user").put("content",prompt);
            body.putObject("options").put("temperature",qwen?0.2:0.7).put("num_predict",1200);
            var req=HttpRequest.newBuilder(URI.create(LOCAL+"chat")).timeout(Duration.ofSeconds(180))
                    .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
            var response=http.send(req,HttpResponse.BodyHandlers.ofString());
            int elapsed=(int)(System.currentTimeMillis()-start);
            if (response.statusCode()!=200) return ProbeResult.failed("Ollama HTTP "+response.statusCode(),elapsed);
            var root=json.readTree(response.body());
            String text=root.path("message").path("content").asText("").strip();
            if (!root.path("done").asBoolean() || "length".equals(root.path("done_reason").asText()) || text.isBlank())
                return ProbeResult.failed("本地回答为空或被截断",elapsed);
            String source=qwen ? text:null;
            if (qwen) {
                try {
                    var content=json.readTree(text);
                    text=ordered ? renderList(content.path("recommendations"),prompt) : content.path("answer").asText("").strip();
                }
                catch (java.io.IOException ex) { return ProbeResult.failed("本机回答格式异常",elapsed); }
            }
            if (text.isBlank() || text.contains("<think>") || text.contains("</think>"))
                return ProbeResult.failed("未取得可用的最终答案",elapsed);
            var result=new ProbeResult();
            result.answer=text;
            result.structuredAnswer=source;
            result.tokensIn=root.path("prompt_eval_count").asInt();
            result.tokensOut=root.path("eval_count").asInt();
            result.latencyMs=elapsed;
            return result;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return ProbeResult.failed("本地模型连接失败或超时，请检查 Ollama",(int)(System.currentTimeMillis()-start));
        }
    }

    static String renderList(com.fasterxml.jackson.databind.JsonNode array,String prompt) {
        if (!array.isArray() || array.isEmpty()) return "";
        List<String> lines=new ArrayList<>();
        for (var item:array) {
            String row=item.asText("").strip();
            if (!item.isTextual() || row.isEmpty() || PromptResponse.echoed(prompt,row)) return "";
            lines.add((lines.size()+1)+". "+row);
        }
        return String.join("\n",lines);
    }

    public List<Batch> batches(Long brand) {
        var grouped=new LinkedHashMap<String,List<PromptResponse>>();
        for (var row:responses.findByBrandIdOrderByCollectedAtDesc(brand)) {
            if (row.demoSeed || row.batchKey==null) continue;
            if (grouped.size()>=10 && !grouped.containsKey(row.batchKey)) continue;
            grouped.computeIfAbsent(row.batchKey,k->new ArrayList<>()).add(row);
        }
        return grouped.entrySet().stream().map(x->new Batch(x.getKey(),x.getValue())).toList();
    }
}
