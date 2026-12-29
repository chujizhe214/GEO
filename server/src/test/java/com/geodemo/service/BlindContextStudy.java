package com.geodemo.service;

import com.fasterxml.jackson.databind.*;
import com.geodemo.config.EngineKeyStore;
import com.geodemo.config.EngineProperties.Engine;
import java.nio.file.*;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in research only. Outside the default Maven test patterns. No database or activation rights. */
@EnabledIfSystemProperty(named="geo.study",matches="draw|reference")
class BlindContextStudy {
    final Path dir=Path.of(System.getProperty("geo.data"));
    final boolean extended="2".equals(System.getProperty("geo.batch"));
    final String prefix=extended?"回查组":"";
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    final OpenAiCompatClient client=new OpenAiCompatClient();
    final EngineKeyStore keys=new EngineKeyStore("");
    JsonNode read(String name) throws Exception {return json.readTree(dir.resolve(name).toFile());}
    void save(String name,Object value) throws Exception {
        Files.write(dir.resolve(name),json.writerWithDefaultPrettyPrinter().writeValueAsBytes(value),StandardOpenOption.CREATE_NEW);
    }
    Engine engine(String id,String base,String model){
        var e=new Engine();
        e.setBaseUrl(base);
        e.setModel(model);
        assertTrue(keys.has(id),"Missing local engine configuration");
        return keys.apply(id,e);
    }
    @Test @EnabledIfSystemProperty(named="geo.study",matches="draw")
    void draw() throws Exception {
        var current=read(prefix+"开放题首版.json");
        assertEquals("WAITING",current.path("stageState").asText());
        assertFalse(Files.exists(dir.resolve(prefix+"外部出题.json")));
        var e=engine("qwen","https://dashscope.aliyuncs.com/compatible-mode/v1","qwen-plus");
        String instruction="""
                请围绕「无线办公鼠标」独立拟定六道自然的中文消费者选购问题，用于测试一个通用问答助手。
                每题像真人提问，有不同的需求与约束，请求按顺序推荐几款并讲依据。题目中不出现品牌或型号。
                不给答案。只输出一个 JSON 对象，唯一字段 questions 是包含六个问题字符串的数组。
                """;
        if(extended)instruction+="请覆盖不同生活和工作场合。为避免重复，以下仅提供已出过的题目，请避免重复其需求组合。"
                +json.readTree(read("外部出题.json").at("/response/choices/0/message/content").asText()).path("questions");
        var body=json.createObjectNode().put("model",e.getModel()).put("temperature",.8).put("max_tokens",1600).put("enable_thinking",false);
        body.putObject("response_format").put("type","json_object");
        body.putArray("messages").addObject().put("role","user").put("content",instruction);
        var result=client.complete(e,body);
        var log=json.createObjectNode().put("createdAt",Instant.now().toString()).put("parent",current.path("id").asLong());
        log.set("request",body);
        log.set("response",result);
        save(prefix+"外部出题.json",log);
        assertEquals(6,questions().size());
    }
    JsonNode questions() throws Exception {
        var raw=read(prefix+"外部出题.json").at("/response/choices/0/message/content").asText();
        return json.readTree(raw).path("questions");
    }
    private static java.util.List<LocalIndex.Passage> docs(StrategyEvaluator.Side side){
        return side.hits().stream().map(h->h.passage().document()).toList();
    }
    // A retired candidate can only be replayed here. This opt-in comparison has no application,
    // database or learning service, and cannot write an experiment or change a draft.
    @Test @EnabledIfSystemProperty(named="geo.study",matches="reference")
    void pairedReference() throws Exception {
        var prompts=questions();
        assertEquals(6,prompts.size());
        var planRow=read("资料快照.json");
        var old=read(extended?"开放题首版.json":"锁定旧方案69.json");
        String digest=StrategyService.hash(planRow.path("snapshot").asText());
        assertEquals(digest,old.path("digest").asText());
        var plan=json.readValue(planRow.path("snapshot").asText(),StrategyBuilder.Plan.class);
        var draft=json.readValue(old.path("snapshot").asText(),AutonomousExperiment.Report.class).draft;
        assertEquals(old.path("draftHash").asText(),StrategyService.hash(digest+"\n"+json.writeValueAsString(draft)));
        var original=OptimizationTools.variant(plan,draft);
        var deepseek=engine("deepseek","https://api.deepseek.com","deepseek-flash");
        var model=new StudioModel(new com.geodemo.config.EngineProperties(),keys,client,json);
        var lab=new LabService(model,json,new LocalIndex(null,null,json),null,null,null,null);
        var evaluator=new StrategyEvaluator(lab,json);
        for(int i=0;i<prompts.size();i++){
            String file="题"+(i+(extended?19:13));
            String output=file+"旧版复核.json";
            if(Files.exists(dir.resolve(output)))continue;
            var child=read(file+"结果.json");
            if(!child.path("independent").asBoolean() || !"完成".equals(child.path("status").asText()))continue;
            String question=prompts.get(i).asText();
            assertEquals(question,child.path("question").asText());
            assertEquals(digest,child.path("digest").asText());
            assertEquals(deepseek.getModel(),child.path("model").asText());
            var trial=json.readValue(child.path("snapshot").asText(),AutonomousExperiment.Report.class);
            assertEquals(plan.instruction(),trial.instruction);
            var live=trial.result;
            var shadow=evaluator.retrieve(original,question);
            assertEquals(docs(shadow.before()),docs(live.before()));
            var side=shadow.after();
            int calls=0;
            String source;
            StrategyEvaluator.Audit review=null;
            if(shadow.reused()){
                source="与原稿资料相同";
                side=new StrategyEvaluator.Side(side.position(),side.score(),side.hits(),live.before().answer(),live.before().result());
            }else if(docs(side).equals(docs(live.after()))){
                source="与新稿资料相同";
                side=new StrategyEvaluator.Side(side.position(),side.score(),side.hits(),live.after().answer(),live.after().result());
                review=live.audit();
            }else{
                source="旧稿独立请求";
                calls++;
                side=evaluator.request(original,deepseek,question,side);
                if(side.result().supported()){
                    var facts=AutonomousExperiment.visibleFacts(plan,draft,side.hits());
                    var scoped=new OptimizationTools.Draft(draft.tool(),draft.title(),draft.explanation(),facts,draft.passages());
                    calls++;
                    review=evaluator.audit(OptimizationTools.variant(plan,scoped),deepseek,question,side);
                }
            }
            var pair=new StrategyEvaluator.Pair(live.before(),side,shadow.titles(),shadow.full(),shadow.control(),
                    shadow.reused(),source,review,shadow.trace());
            var decision=AutonomousExperiment.judge(pair,true,plan.k());
            save(output,java.util.Map.of("id",child.path("id"),"question",question,"reference",old.path("id"),
                    "calls",calls,"model",deepseek.getModel(),"at",Instant.now(),"pair",pair,"decision",decision));
            System.out.println(file+" "+decision.action()+" calls="+calls);
        }
    }
}
