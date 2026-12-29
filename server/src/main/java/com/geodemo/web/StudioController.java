package com.geodemo.web;

import com.fasterxml.jackson.core.type.TypeReference;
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
@RequestMapping("/api/studio")
public class StudioController {
    private final ResearchAgent agent;
    private final AgentRunRepository runs;
    private final AgentLogRepository logs;
    private final ArticleRepository articles;
    private final WorkspaceAccess access;
    private final ObjectMapper json;
    private final TaskRepository tasks;

    public StudioController(ResearchAgent agent,AgentRunRepository runs,AgentLogRepository logs,ArticleRepository articles,
                            WorkspaceAccess access,ObjectMapper json,TaskRepository tasks) {
        this.agent=agent; this.runs=runs; this.logs=logs; this.articles=articles;
        this.access=access; this.json=json; this.tasks=tasks;
    }
    public record Ask(Long brandId,Long parentId,String prompt,boolean writing,boolean autonomy) {}
    public record Save(Long brandId,Long taskId) {}

    @GetMapping
    public List<AgentRun> history(@RequestParam Long brandId) {
        var user=access.requireBrand(brandId);
        return runs.findTop16ByBrandIdAndAccountIdOrderByIdDesc(brandId,user.id);
    }

    @PostMapping
    public AgentRun ask(@RequestBody Ask request) {
        var user=access.requireBrand(request.brandId);
        return agent.execute(request.brandId,user.id,request.prompt,request.parentId,request.writing,request.autonomy);
    }

    @Transactional(rollbackFor=Exception.class)
    @PostMapping("/{id}/draft")
    public Article save(@PathVariable Long id,@RequestBody Save request) throws Exception {
        var user=access.requireBrand(request.brandId);
        var run=runs.lock(id,request.brandId,user.id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (run.articleId!=null) return articles.findByIdAndBrandId(run.articleId,request.brandId).orElseThrow();
        if (!run.verified || run.draft==null || !"已完成".equals(run.status))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"请先完成写稿并通过证据核查");
        var draft=json.readTree(run.draft);
        var evidence=json.readValue(run.evidence,new TypeReference<Map<String,AgentService.Evidence>>(){});
        var used=new ArrayList<AgentService.Evidence>();
        var footnotes=new StringBuilder("\n\n资料说明");
        for (var key:draft.path("refs")) {
            var e=evidence.get(key.asText());
            used.add(e);
            footnotes.append("\n[").append(key.asText()).append("] ").append(e.source()).append(" · ").append(e.title());
            if (e.url()!=null && e.url().matches("https?://.+")) footnotes.append(" ").append(e.url());
        }
        var text=draft.path("body").asText()+footnotes;
        if (text.length()>8000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"正文和注释超过 8000 字");
        var log=new AgentLog();
        log.prompt=run.prompt; log.accountId=user.id; log.brandId=run.brandId; log.outcome="已回答";
        log.task="研究工作台 #"+run.id; log.reply=run.reply; log.evidenceJson=json.writeValueAsString(used);
        var article=new Article(run.brandId,draft.path("title").asText(),"草稿",Instant.now().toString(),text);
        article.createdBy=user.username;
        article.agentLogId=logs.save(log).id;
        article.contentFormat="text";
        run.articleId=articles.save(article).id;
        if (request.taskId!=null) {
            var task=tasks.findByBrandIdAndId(request.brandId,request.taskId)
                    .filter(t->t.articleId==null && t.questionId.equals(run.questionId))
                    .orElseThrow(()->new ResponseStatusException(HttpStatus.CONFLICT,"请选择相同问题且未关联稿件的任务"));
            for (var item:draft.path("refs")) {
                if (item.asText().startsWith("A") && !task.responseIds.contains(evidence.get(item.asText()).id()))
                    throw new ResponseStatusException(HttpStatus.CONFLICT,"稿件引用了本任务未锁定的回答，请核对任务或不关联任务保存");
            }
            task.articleId=article.id;
        }
        return article;
    }
}
