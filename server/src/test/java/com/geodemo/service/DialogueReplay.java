package com.geodemo.service;

import com.fasterxml.jackson.databind.*;
import com.geodemo.config.EngineKeyStore;
import com.geodemo.config.EngineProperties;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

/** Paid opt-in regression of extraction only. Reads completed receipts, never trains or writes a scored trial. */
@EnabledIfSystemProperty(named="geo.study",matches="dialogue-replay")
class DialogueReplay {
    @Test void recheckSourceSpans()throws Exception{
        var root=Path.of(System.getProperty("geo.data"));
        var json=new ObjectMapper().findAndRegisterModules();
        var engine=new EngineProperties.Engine();
        engine.setBaseUrl("https://api.deepseek.com");engine.setModel("deepseek-flash");
        var keys=new EngineKeyStore("");
        assertTrue(keys.has("deepseek"));
        engine=keys.apply("deepseek",engine);
        var svc=new DialogueAgent(new RequirementAgent(new StudioModel(new EngineProperties(),keys,new OpenAiCompatClient(),json)));
        int checked=0;
        try(var stream=Files.newDirectoryStream(root,"trial-*.json")){
            for(var path:stream){
                JsonNode row=json.readTree(path.toFile());
                boolean initial="ERROR".equals(row.path("action").asText());
                if(!initial&&!"ABSTAIN".equals(row.path("action").asText()))continue;
                String q=row.path("question").asText();
                var d=json.treeToValue(json.readTree(row.path("payload").asText()).get("dialogue"),DialogueAgent.Trace.class);
                d.effective=DialogueAgent.effective(q,d);
                var dest=root.resolve("regression-"+row.path("id").asLong()+".json");
                if(!Files.exists(dest)){
                    var events=new ArrayList<String>();
                    var result=svc.extract(engine,q,d,initial,events::add);
                    Files.write(dest,json.writerWithDefaultPrettyPrinter().writeValueAsBytes(Map.of(
                            "initial",initial,"question",q,"intent",result,"events",events,
                            "model",engine.getModel(),"source",row.path("id").asLong(),"at",java.time.Instant.now().toString(),
                            "rules",StrategyService.hash(DialogueAgent.RULES))),StandardOpenOption.CREATE_NEW);
                }
                var file=json.readTree(dest.toFile());
                assertEquals(StrategyService.hash(DialogueAgent.RULES),file.path("rules").asText());
                assertEquals(q,file.path("question").asText());
                var intent=json.treeToValue(file.get("intent"),RequirementAgent.Intent.class);
                assertFalse(intent.items().isEmpty());
                for(var n:intent.items())assertTrue(DialogueAgent.source(q,initial?new DialogueAgent.Trace():d,n.quote()));
                checked++;
            }
        }
        assertTrue(checked>0);
    }
}
