package com.geodemo.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.*;
import com.geodemo.repo.*;
import com.geodemo.service.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/rewrite")
public class RewriteController {
    private final RewriteService service;
    private final RewriteRepository runs;
    private final AgentLogRepository logs;
    private final ArticleRepository articles;
    private final WorkspaceAccess access;
    private final ObjectMapper json;

    public RewriteController(RewriteService service,RewriteRepository runs,AgentLogRepository logs,
                             ArticleRepository articles,WorkspaceAccess access,ObjectMapper json) {
        this.service=service; this.runs=runs; this.logs=logs; this.articles=articles;
        this.access=access; this.json=json;
    }

    public record Save(Long brandId,int version) {}

    @GetMapping
    public Map<String,?> history(@RequestParam Long brandId) throws java.io.IOException {
        access.requireBrand(brandId);
        return Map.of("studies",service.history(brandId));
    }

    @PostMapping
    public Map<String,Long> start(@RequestBody RewriteService.Request request) {
        access.requireBrand(request.brandId());
        return Map.of("id",service.start(request));
    }

    @PostMapping("/{id}/stop")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void stop(@PathVariable Long id,@RequestParam Long brandId) {
        access.requireBrand(brandId);
        service.stop(brandId,id);
    }

    @Transactional(rollbackFor=Exception.class)
    @PostMapping("/{id}/draft")
    public Article draft(@PathVariable Long id,@RequestBody Save request) throws Exception {
        var user=access.requireBrand(request.brandId);
        var run=runs.lock(id,request.brandId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (run.articleId!=null) {
            if (!Objects.equals(run.articleVersion,request.version))
                throw new ResponseStatusException(HttpStatus.CONFLICT,"本次实验已选用另一版本");
            return articles.findByIdAndBrandId(run.articleId,request.brandId).orElseThrow();
        }
        if (!"已完成".equals(run.status) || request.version<1 || request.version>run.versions)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"请选择已完成实验的改写版本");
        var data=service.report(run);
        var d=data.drafts.get(request.version);
        var used=new ArrayList<AgentService.Evidence>();
        var notes=new StringBuilder("\n\n资料说明");
        for (String ref:d.refs()) {
            var quote=data.dossier.excerpts().stream().filter(q->ref.equals(q.id())).findFirst().orElseThrow();
            var source=data.dossier.sources().stream().filter(a->a.id().equals(quote.source())).findFirst().orElseThrow();
            String attribution=source.publisher()+" · "+source.title()+" · "+source.date();
            used.add(new AgentService.Evidence("原文 "+ref,run.id,attribution,quote.excerpt(),source.url()));
            notes.append("\n[").append(ref).append("] ").append(attribution).append(" ").append(source.url());
        }
        var log=new AgentLog();
        log.prompt=data.main; log.accountId=user.id; log.brandId=run.brandId; log.outcome="已回答";
        log.task="循证改写 #"+id+" V"+d.version(); log.reply=d.strategy()+"\n"+d.review()+"\n"+run.outcome;
        log.evidenceJson=json.writeValueAsString(used);
        var article=new Article(run.brandId,d.title(),"草稿",Instant.now().toString(),d.body()+notes);
        article.createdBy=user.username;
        article.agentLogId=logs.save(log).id;
        article.contentFormat="text";
        run.articleId=articles.save(article).id;
        run.articleVersion=d.version();
        return article;
    }
}
