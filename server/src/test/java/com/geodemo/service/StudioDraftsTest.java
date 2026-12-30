package com.geodemo.service;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.geodemo.config.EngineProperties;
import com.geodemo.domain.*;
import com.geodemo.repo.*;
import com.geodemo.web.StudioController;
import org.junit.jupiter.api.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StudioDraftsTest {
    private final ObjectMapper json=new ObjectMapper();
    private final AgentRunRepository runs=mock(AgentRunRepository.class);
    private final ArticleRepository articles=mock(ArticleRepository.class);
    private final AgentLogRepository logs=mock(AgentLogRepository.class);
    private final TaskRepository tasks=mock(TaskRepository.class);
    private final WorkspaceAccess access=mock(WorkspaceAccess.class);
    private final StudioModel model=mock(StudioModel.class);
    private final StudioDrafts drafts=new StudioDrafts(runs,articles,logs,tasks,json);
    private final WorkspaceAccount owner=new WorkspaceAccount("operator","运营","",WorkspaceAccount.Role.OPERATOR,Set.of(12L));
    private final AtomicReference<AgentLog> log=new AtomicReference<>();
    private final AtomicReference<Article> saved=new AtomicReference<>();
    private final AgentRun run=new AgentRun();
    private final String title="图书馆静音鼠标：先确认静音覆盖，再谈轻便";
    private final String body="图书馆选鼠标，别把“静音”当成整只鼠标无声 [S2309]。\n\n便携性需要实机确认、滚轮静音未知 [A251]。";
    private final Map<String,AgentService.Evidence> evidence=Map.of(
            "S2309",new AgentService.Evidence("搜索候选",2309L,"静音范围",null,null),
            "S2295",new AgentService.Evidence("搜索候选",2295L,"罗技 PEBBLE",null,null),
            "A251",new AgentService.Evidence("回答原文",251L,"图书馆选鼠标",null,null));

    @BeforeEach void setup() throws Exception {
        owner.id=1L;
        run.id=22L;run.brandId=12L;run.accountId=owner.id;run.questionId=11L;
        run.prompt="帮我撰写一篇稿子提高不足";
        run.status="已完成";run.verified=true;run.finishedAt=Instant.now();
        run.draft=json.writeValueAsString(Map.of("title",title,"body",body,"refs",List.of("A251","S2295")));
        run.evidence=json.writeValueAsString(evidence);
        run.reply="旧摘要中的罗技 PEBBLE [S2295]";
        when(access.requireBrand(12L)).thenReturn(owner);
        when(runs.lock(22L,12L,1L)).thenReturn(Optional.of(run));
        when(runs.findById(22L)).thenReturn(Optional.of(run));
        when(logs.save(any())).thenAnswer(inv->{ AgentLog l=inv.getArgument(0); log.set(l);l.id=4L;return l;});
        when(articles.save(any())).thenAnswer(inv->{Article a=inv.getArgument(0);saved.set(a);a.id=5L;return a;});
        when(articles.findForUpdate(5L,12L)).thenAnswer(inv->Optional.ofNullable(saved.get()));
        when(articles.findByIdAndBrandId(5L,12L)).thenAnswer(inv->Optional.ofNullable(saved.get()));
        when(logs.findByIdAndBrandId(4L,12L)).thenAnswer(inv->Optional.ofNullable(log.get()));
    }

    private Article archive() throws Exception { return drafts.archive(22L,12L,owner,null); }
    private JsonNode answer(Object obj) throws Exception {
        return json.createObjectNode().put("content",json.writeValueAsString(obj));
    }

    @Test void writingToolEndsWithTheActualDraftAndAutomaticallySavesIt() throws Exception {
        var brands=mock(BrandRepository.class);
        var tools=mock(ResearchTools.class);
        var brand=new Brand();brand.name="雷柏";
        when(brands.findById(12L)).thenReturn(Optional.of(brand));
        when(tools.answers(12L,11L)).thenReturn(Map.of("A251",evidence.get("A251")));
        when(tools.library(12L,"静音")).thenReturn(evidence);
        when(runs.save(any())).thenAnswer(inv->{
            AgentRun r=inv.getArgument(0);
            r.id=22L;
            when(runs.lock(22L,12L,owner.id)).thenReturn(Optional.of(r));
            return r;
        });
        var request=json.createObjectNode();
        var calls=request.putArray("tool_calls");
        for(var name:List.of("inspect_answers","search_library","compose_article")){
            calls.addObject().put("id",name).putObject("function").put("name",name)
                .put("arguments","{\"questionId\":11,\"query\":\"静音\",\"topic\":\"图书馆\"}");
        }
        when(model.engine()).thenReturn(new EngineProperties.Engine());
        when(model.turn(any(),any(),any(),anyBoolean())).thenReturn(request,
                answer(Map.of("title",title,"body",body)),answer(Map.of("pass",true,"note","逐项核对")));
        var agent=new ResearchAgent(model,tools,brands,runs,json,null,null,null,null,drafts);
        var result=new StudioController(agent,runs,access,drafts).ask(new StudioController.Ask(12L,null,run.prompt,true,false));
        assertEquals("已完成",result.status);
        assertEquals(5L,result.articleId);
        assertEquals(body,result.article.content);
        assertEquals(3,result.modelCalls);
        assertEquals("已核稿",result.article.studioCheck);
        assertEquals(4,json.readTree(result.trace).size());
        assertEquals(StudioDrafts.excerpt(title,body),result.reply);
        verify(model,times(3)).turn(any(),any(),any(),anyBoolean());
    }

    @Test void retryAndReadUseOnlyCitationsAppearingInTheManuscript() throws Exception {
        var a=archive();
        assertSame(a,archive());
        verify(articles,times(1)).save(any());
        verify(logs,times(1)).save(any());
        assertEquals(22L,a.studioRunId);
        assertEquals("草稿",a.status);
        assertEquals(body,a.content);
        assertEquals(2,json.readTree(log.get().evidenceJson).size());
        assertTrue(log.get().evidenceJson.contains("[S2309]"));
        assertFalse(log.get().evidenceJson.contains("S2295"));
        assertFalse(run.reply.contains("PEBBLE"));
        assertTrue(run.reply.contains(body.split("\n")[0]));
    }

    @Test void manualEditsRefreshBothProjectionsButPreserveTheAuditTrail() throws Exception {
        String snapshot=run.draft;
        var a=archive();
        a.title="静音范围";
        a.content="滚轮静音未知 [A251]。";
        drafts.edited(a);
        assertEquals("已修改",a.studioCheck);
        assertEquals(1,json.readTree(log.get().evidenceJson).size());
        assertFalse(log.get().evidenceJson.contains("S2309"));
        when(articles.findByBrandIdAndIdIn(12L,List.of(5L))).thenReturn(List.of(a));
        drafts.showArticles(12L,List.of(run));
        assertEquals(log.get().reply,run.reply);
        assertEquals(drafts.context(run),run.reply);
        assertSame(a,run.article);
        assertEquals(snapshot,run.draft);
        assertTrue(drafts.conversationText(run).contains(a.content));
        assertFalse(drafts.conversationText(run).contains("S2309"));
    }

    @Test void uncheckedDraftIsRecoverableButCannotSkipTheCheckByEditing() throws Exception {
        run.verified=false;
        var a=archive();
        assertThrows(ResponseStatusException.class,()->drafts.requireSubmittable(a));
        drafts.edited(a);
        assertThrows(ResponseStatusException.class,()->drafts.requireSubmittable(a));
        var success=new ManuscriptAssistant.Check(true,"已核对");
        assertThrows(ResponseStatusException.class,()->drafts.finishCheck(a.id,a.brandId,owner,"stale",success));
        drafts.finishCheck(a.id,a.brandId,owner,a.updatedAt,success);
        drafts.requireSubmittable(a);
        a.content="正文引用不存在 [A251] [S999999]。";
        assertThrows(ResponseStatusException.class,()->drafts.requireSubmittable(a));
        a.content="只剩搜索候选 [S2309]。";
        assertThrows(ResponseStatusException.class,()->drafts.requireSubmittable(a));
    }

    @Test void operatorCannotAccessAnotherAuthorsDraftOrEditOrdinaryArticles() throws Exception {
        var a=archive();
        assertTrue(StudioDrafts.mayEdit(owner,a));
        var other=new WorkspaceAccount("different","运营","",WorkspaceAccount.Role.OPERATOR,Set.of(12L));
        other.id=2L;
        assertThrows(ResponseStatusException.class,()->drafts.archive(22L,12L,other,null));
        assertThrows(ResponseStatusException.class,()->drafts.forAssistant(5L,12L,other,a.updatedAt));
        assertThrows(ResponseStatusException.class,()->drafts.archive(22L,11L,owner,null));
        assertThrows(ResponseStatusException.class,()->drafts.archive(22L,12L,owner,11L));
        a.studioRunId=null;
        assertFalse(StudioDrafts.mayEdit(owner,a));
        other.role=WorkspaceAccount.Role.EDITOR;
        assertTrue(StudioDrafts.mayEdit(other,a));
    }

    @Test void proposedRevisionDoesNotOverwriteOriginalOrIntroduceACandidate() throws Exception {
        var a=archive();
        var assistant=new ManuscriptAssistant(model,json,drafts);
        String changed="滚轮静音未知 [A251]。";
        when(model.turn(any(),any(),isNull(),eq(false))).thenReturn(
                answer(Map.of("title",title,"body",changed)),answer(Map.of("title",title,"body",changed+"[S2295]")));
        var proposal=assistant.propose(a,title,body,"压缩篇幅");
        assertEquals(changed,proposal.body());
        assertEquals(body,a.content);
        assertThrows(ResponseStatusException.class,()->assistant.propose(a,title,body,"压缩篇幅"));
        verify(model,times(2)).turn(any(),argThat((ArrayNode messages)->!messages.toString().contains("S2295")),isNull(),eq(false));
    }

    @Test void failedSaveAllowsRetryWithoutAnotherGeneration() throws Exception {
        var agent=mock(ResearchAgent.class);
        when(agent.execute(12L,1L,run.prompt,null,true,false)).thenReturn(run);
        when(runs.lock(22L,12L,1L)).thenReturn(Optional.empty()).thenReturn(Optional.of(run));
        var controller=new StudioController(agent,runs,access,drafts);
        var result=controller.ask(new StudioController.Ask(12L,null,run.prompt,true,false));
        assertNotNull(result.saveError);
        assertNull(result.articleId);
        assertEquals(body,controller.save(22L,new StudioController.Save(12L,null)).content);
        verify(agent,times(1)).execute(12L,1L,run.prompt,null,true,false);
    }
}
