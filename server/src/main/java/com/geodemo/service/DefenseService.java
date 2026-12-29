package com.geodemo.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.geodemo.domain.*;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.geodemo.service.FieldService.require;

/** Self-contained experiment export. Never serialize service configuration, sessions, or the deployment receipt. */
@Service
public record DefenseService(FieldService field, FieldArticle article) {
    static String safeJson(String json) {
        return json.replace("<","\\u003c").replace(">","\\u003e").replace("&","\\u0026");
    }

    private void addObservations(Long brand,JsonNode log,ObjectNode data,String key) {
        var ids=new ArrayList<Long>();
        var rows=data.putArray(key);
        for(var row:log.path(key)) {
            if(!Set.of("deepseek-web","qwen-native").contains(row.path("mode").asText()) || row.hasNonNull("error")) continue;
            ids.add(row.path("id").asLong());
            rows.add(row.deepCopy());
        }
        if(ids.isEmpty())return;
        Map<Long,PromptResponse> responses=new HashMap<>();
        for(var a:field.answers.findAllById(ids))
            if(brand.equals(a.brandId) && a.succeeded() && !a.demoSeed) responses.put(a.id,a);
        var links=new HashMap<Long,List<Citation>>();
        for(var ref:field.refs.findByBrandIdAndResponseIdInAndOrigin(brand,ids,"CITED"))
            links.computeIfAbsent(ref.responseId,k->new ArrayList<>()).add(ref);
        for(var item:rows) {
            long id=item.path("id").asLong();
            var a=responses.get(id);
            require(a!=null && a.questionId.equals(item.path("q").asLong()),"无法核实原始回答 A"+id);
            var row=(ObjectNode)item;
            row.put("text",a.rawAnswer);
            var sources=row.putArray("sources");
            var seen=new HashSet<String>();
            for (var c:links.getOrDefault(id,List.of())) {
                if(c.url==null || !seen.add(c.url))continue;
                sources.addObject().put("title",c.title).put("url",c.url).put("car",CarChannel.canonical(c.url)!=null);
            }
        }
    }

    // Reconstruct the archived set of source IDs, never substitute today's newest search results.
    private void addVectors(RewriteStudy study,RewriteService.Log log,ObjectNode data) {
        require(log.corpus!=null && !log.corpus.isEmpty() && log.corpus.stream().allMatch(k->k.matches("S[0-9]+")),
                "本实验语料含未冻结的本地页面，不能完整复算");
        var byKey=new HashMap<String,LocalIndex.Passage>();
        var ids=log.corpus.stream().map(k->Long.valueOf(k.substring(1))).toList();
        for(var c:field.refs.findAllById(ids)) {
            if(!study.brandId.equals(c.brandId) || c.snippet==null || c.snippet.isBlank()
                    || !Set.of("CITED","SEARCH_RESULT").contains(c.origin)) continue;
            byKey.put("S"+c.id,LocalIndex.source(c));
        }
        require(byKey.size()==ids.size(),"原始语料缺失，无法完整复算");
        var list=new ArrayList<LocalIndex.Passage>();
        for (String key:log.corpus) list.add(byKey.get(key));
        var segments=data.putArray("segments");
        for (var d:log.drafts) {
            for (var p:RewriteService.segments(log.target,study.publicationId,d)) {
                segments.add(d.version());
                list.add(p);
            }
        }
        data.set("passages",field.json.valueToTree(list));
        data.set("vectors",field.json.valueToTree(field.lab.index().vectors(log.main,list)));
    }

    public String render(Long brand,long id) throws IOException {
        var study=field.list(brand).stream().filter(o->o.path("id").asLong()==id).findFirst()
                .orElseThrow(()->new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        require(study.hasNonNull("registeredAt") && !study.path("running").asBoolean(),"请先完成公网登记并等待采集结束");
        var revision=field.versions.findByIdAndBrandId(study.path("rewriteId").asLong(),brand).orElseThrow();
        require("已完成".equals(revision.status) && revision.questionId.equals(study.path("selected").asLong())
                && Objects.equals(revision.articleId,study.path("articleId").asLong()),"缺少匹配的完整改稿实验");
        var json=field.json;
        var log=json.readTree(study.path("snapshot").asText());
        var report=field.rewrite.report(revision);
        var data=json.createObjectNode();
        for (String key:List.of("id","selected","control","rewriteId","articleId","url","registeredAt"))
            data.set(key,study.path(key));
        for (String key:List.of("topics","proof","pageVerified","controlText","carVerifiedAt","carUrl","forumTitle","forumListing"))
            if(log.has(key)) data.set(key,log.path(key));
        data.put("version",revision.versions).put("topK",revision.topK).put("model",revision.model)
                .put("calls",revision.calls).put("articleVersion",revision.articleVersion);
        addObservations(brand,log,data,"rows");
        addObservations(brand,log,data,"carRows");
        var node=(ObjectNode)json.valueToTree(report);
        node.remove(List.of("events","policy"));
        node.withObject("/dossier").remove("candidates");
        for (var term:node.path("terms")) ((ObjectNode)term).remove("examples");
        data.set("local",node);
        data.set("submission",json.valueToTree(CarChannel.submission(article.render(brand,id))));
        addVectors(revision,report,data);
        try(var in=DefenseService.class.getResourceAsStream("/defense.html")) {
            return new String(Objects.requireNonNull(in).readAllBytes(),StandardCharsets.UTF_8)
                    .replace("@@EXPERIMENT@@",safeJson(json.writeValueAsString(data)));
        }
    }
}
