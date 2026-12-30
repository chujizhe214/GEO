package com.geodemo.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.*;
import com.geodemo.repo.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

import static com.geodemo.service.ResearchAgent.referenceKeys;

/** Short, idempotent save transaction. No model calls or network access while holding locks. */
@Service
public class StudioDrafts {
    private final AgentRunRepository runs;
    private final ArticleRepository articles;
    private final AgentLogRepository logs;
    private final TaskRepository tasks;
    private final ObjectMapper json;
    public StudioDrafts(AgentRunRepository runs, ArticleRepository articles, AgentLogRepository logs,
                        TaskRepository tasks, ObjectMapper json) {
        this.runs=runs; this.articles=articles; this.logs=logs; this.tasks=tasks; this.json=json;
    }
    private static final TypeReference<Map<String,AgentService.Evidence>> SOURCES = new TypeReference<>() {};
    public static final String CHECKED="已核稿", CHANGED="已修改", UNCHECKED="待核对";

    static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT,message);
    }

    /** Verbatim excerpt. Do not ask another model to reconstruct a summary from the candidate evidence. */
    public static String excerpt(String title,String body) {
        String text=body.strip();
        int end=text.indexOf('\n');
        if(end<1) end=text.length();
        end=Math.min(end,text.offsetByCodePoints(0,Math.min(150,text.codePointCount(0,text.length()))));
        return "《"+title+"》\n\n"+text.substring(0,end).strip()+(end<text.length()?"…":"");
    }

    public String context(AgentRun run) {
        if(run.articleId!=null) {
            var a=articles.findByIdAndBrandId(run.articleId,run.brandId);
            if(a.isPresent())return excerpt(a.get().title,a.get().content);
        }
        if(run.draft==null)return run.reply;
        try {
            var d=json.readTree(run.draft);
            return excerpt(d.path("title").asText(),d.path("body").asText());
        } catch(Exception e){return "未能读取原稿"; }
    }

    /** Follow-up questions need the saved paragraphs, including those beyond the card excerpt. */
    public String conversationText(AgentRun run) {
        if(run.articleId!=null) {
            return articles.findByIdAndBrandId(run.articleId,run.brandId)
                .map(a->"当前稿件（"+a.status+"）《"+a.title+"》\n"+a.content)
                .orElse("关联稿件无法读取");
        }
        if(run.draft==null)return ResearchTools.clip(run.reply,900);
        try {
            var d=json.readTree(run.draft);
            return "原稿（未存入循证写作）《"+d.path("title").asText()+"》\n"+d.path("body").asText();
        } catch(Exception e) {return "未能读取原稿";}
    }

    public static void project(AgentRun run,Article article) {
        run.articleId=article.id;
        run.article=article;
        run.reply=excerpt(article.title,article.content);
    }

    public void showArticles(Long brand,List<AgentRun> list) {
        var ids=list.stream().map(r->r.articleId).filter(Objects::nonNull).distinct().toList();
        var byId=new HashMap<Long,Article>();
        if(!ids.isEmpty())articles.findByBrandIdAndIdIn(brand,ids).forEach(a->byId.put(a.id,a));
        for(var run:list) {
            if(run.draft==null || run.finishedAt==null)continue;
            if(run.articleId==null)run.reply=context(run);
            else if(byId.containsKey(run.articleId))project(run,byId.get(run.articleId));
            else run.reply="关联稿件暂时无法读取，请刷新后重试";
        }
    }

    public Map<String,AgentService.Evidence> sources(AgentRun run) {
        try { return json.readValue(run.evidence,SOURCES); }
        catch(Exception ex) {throw conflict("无法读取原始证据，请检查研究记录");}
    }

    public static boolean mayEdit(WorkspaceAccount user,Article article) {
        return user.role==WorkspaceAccount.Role.EDITOR
                || (user.role==WorkspaceAccount.Role.OPERATOR && article.studioRunId!=null
                    && user.username.equals(article.createdBy));
    }

    public static void requireAuthor(WorkspaceAccount user,Article article) {
        if(!mayEdit(user,article))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"运营仅可编辑和送审自己创建的 Agent 稿件");
    }

    public static void validateRefs(String text,Map<String,AgentService.Evidence> evidence) {
        if(text.contains("://"))throw conflict("请使用证据编号引用来源，正文中不要直接插入链接");
        var keys=referenceKeys(text);
        if(!evidence.keySet().containsAll(keys))throw conflict("正文含有本次研究未提供的引用编号，请核对稿件依据");
        if(keys.stream().noneMatch(k->k.startsWith("A")||k.startsWith("K")))
            throw conflict("请至少保留一条回答或品牌资料的引用编号");
    }

    private void syncLog(AgentLog log,String title,String body,Map<String,AgentService.Evidence> evidence) {
        var used=new ArrayList<AgentService.Evidence>();
        for(String key:referenceKeys(body)){
            var e=evidence.get(key);
            if(e!=null)used.add(new AgentService.Evidence("["+key+"] "+e.source(),e.id(),e.title(),e.excerpt(),e.url()));
        }
        log.reply=excerpt(title,body);
        try {log.evidenceJson=json.writeValueAsString(used);}
        catch(Exception ex){throw conflict("稿件依据保存失败");}
    }

    @Transactional(rollbackFor=Exception.class)
    public Article archive(Long id,Long brand,WorkspaceAccount user,Long taskId) throws Exception {
        var run=runs.lock(id,brand,user.id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"未找到当前账号的研究任务"));
        if(run.draft==null||!"已完成".equals(run.status))throw conflict("尚无完成的稿件");
        Article article;
        if(run.articleId==null) {
            var raw=json.readTree(run.draft);
            var title=raw.path("title").asText("").strip();
            var body=raw.path("body").asText("").strip();
            if(title.isBlank()||title.length()>150||body.isBlank()||body.length()>8000)
                throw conflict("请核对标题和正文长度");
            var evidence=sources(run);
            if(run.verified)validateRefs(body,evidence);
            var log=new AgentLog();
            log.prompt=run.prompt; log.accountId=user.id; log.brandId=brand; log.outcome="已回答";
            log.task="研究工作台 #"+run.id;
            syncLog(log,title,body,evidence);
            article=new Article(brand,title,"草稿",Instant.now().toString(),body);
            article.createdBy=user.username;
            article.contentFormat="text";
            article.studioRunId=run.id;
            article.studioCheck=run.verified ? CHECKED : UNCHECKED;
            if(!run.verified) {
                for(var step:json.readTree(run.trace)){
                    if("fact_check".equals(step.path("name").asText()))
                        article.studioNote=ResearchTools.clip(step.path("result").path("note").asText(""),500);
                }
            }
            article.agentLogId=logs.save(log).id;
            article=articles.save(article);
            run.articleId=article.id;
            run.reply=log.reply;
        } else {
            article=articles.findForUpdate(run.articleId,brand).orElseThrow(()->conflict("找不到已关联的稿件"));
        }
        if(taskId!=null)linkTask(user,run,article,taskId);
        return article;
    }

    private void linkTask(WorkspaceAccount user,AgentRun run,Article article,Long taskId) {
        if(user.role!=WorkspaceAccount.Role.EDITOR)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"请由编辑关联优化任务");
        var task=tasks.findByBrandIdAndId(run.brandId,taskId).orElseThrow(()->conflict("找不到对应的任务"));
        if(article.id.equals(task.articleId))return;
        if(task.articleId!=null || !task.questionId.equals(run.questionId) || tasks.existsByBrandIdAndArticleId(run.brandId,article.id))
            throw conflict("请选择同一问题且尚未关联的稿件和任务");
        var evidence=sources(run);
        for(var key:referenceKeys(article.content)){
            if(key.startsWith("A")&&(!evidence.containsKey(key)||!task.responseIds.contains(evidence.get(key).id())))
                throw conflict("稿件引用了本任务未锁定的回答，请核对任务");
        }
        task.articleId=article.id;
    }

    public AgentRun origin(Article article) {
        return runs.findById(article.studioRunId)
            .filter(r->article.brandId.equals(r.brandId)&&article.id.equals(r.articleId))
            .orElseThrow(()->conflict("原始研究记录与稿件不一致"));
    }

    // Called from the article update transaction, while the manuscript is locked.
    public void edited(Article article) {
        if(article.studioRunId==null)return;
        var run=origin(article);
        var evidence=sources(run);
        var log=logs.findByIdAndBrandId(article.agentLogId,article.brandId).orElseThrow(()->conflict("缺少关联证据"));
        syncLog(log,article.title,article.content,evidence);
        article.studioNote=null;
        if(!UNCHECKED.equals(article.studioCheck))article.studioCheck=CHANGED;
    }

    private Article checkVersion(Article article,WorkspaceAccount user,String updatedAt) {
        requireAuthor(user,article);
        if(article.studioRunId==null || !Set.of("草稿","已退回").contains(article.status))
            throw conflict("只能操作可编辑的 Agent 稿件");
        if(updatedAt==null || !updatedAt.equals(article.updatedAt))
            throw conflict("稿件已更新，请刷新后重试");
        return article;
    }

    public Article forAssistant(Long id,Long brand,WorkspaceAccount user,String updatedAt) {
        return checkVersion(articles.findByIdAndBrandId(id,brand).orElseThrow(()->conflict("找不到对应的稿件")),user,updatedAt);
    }

    @Transactional
    public Article finishCheck(Long id,Long brand,WorkspaceAccount user,String version,ManuscriptAssistant.Check check) {
        var article=checkVersion(articles.findForUpdate(id,brand).orElseThrow(()->conflict("找不到对应的稿件")),user,version);
        article.studioCheck=check.pass()?CHECKED:UNCHECKED;
        article.studioNote=check.note();
        article.updatedAt=Instant.now().toString();
        return article;
    }

    public void requireSubmittable(Article article) {
        if(article.studioRunId==null)return;
        if(UNCHECKED.equals(article.studioCheck))throw conflict("请先完成稿件核查");
        validateRefs(article.content,sources(origin(article)));
    }
}
