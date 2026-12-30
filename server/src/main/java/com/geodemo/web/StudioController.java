package com.geodemo.web;

import com.geodemo.domain.*;
import com.geodemo.repo.*;
import com.geodemo.service.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/studio")
public class StudioController {
    private final ResearchAgent agent;
    private final AgentRunRepository runs;
    private final WorkspaceAccess access;
    private final StudioDrafts drafts;
    public StudioController(ResearchAgent agent,AgentRunRepository runs, WorkspaceAccess access,StudioDrafts drafts) {
        this.agent=agent;this.runs=runs;this.access=access;this.drafts=drafts;
    }
    public record Ask(Long brandId,Long parentId,String prompt,boolean writing,boolean autonomy) {}
    public record Save(Long brandId,Long taskId) {}

    @GetMapping
    public List<AgentRun> history(@RequestParam Long brandId, @RequestParam(required=false) Long runId) {
        var user=access.requireBrand(brandId);
        var list=new ArrayList<>(runs.findTop16ByBrandIdAndAccountIdOrderByIdDesc(brandId,user.id));
        // A saved article can outlive the sixteen most recent conversations.
        if(runId!=null && list.stream().noneMatch(r->runId.equals(r.id)))
            runs.findByIdAndBrandIdAndAccountId(runId,brandId,user.id).ifPresent(list::add);
        // Runs are detached. Keep the original draft and trace for audits, and project today's text.
        drafts.showArticles(brandId,list);
        return list;
    }

    @PostMapping
    public AgentRun ask(@RequestBody Ask request) {
        var user=access.requireBrand(request.brandId);
        var run=agent.execute(request.brandId,user.id,request.prompt,request.parentId,request.writing,request.autonomy);
        if(run.draft!=null && "已完成".equals(run.status)){
            try {
                var article=drafts.archive(run.id,run.brandId,user,null);
                StudioDrafts.project(run,article);
            } catch(Exception e) {
                run.saveError=e instanceof ResponseStatusException status?status.getReason():"自动保存未完成，可在原稿卡片重试，无需重新生成";
            }
        }
        return run;
    }

    @PostMapping("/{id}/draft")
    public Article save(@PathVariable Long id,@RequestBody Save request) throws Exception {
        var user=access.requireBrand(request.brandId);
        return drafts.archive(id,request.brandId,user,request.taskId);
    }
}
