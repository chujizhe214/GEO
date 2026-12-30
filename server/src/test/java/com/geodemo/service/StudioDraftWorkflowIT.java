package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.*;
import com.geodemo.repo.*;
import com.geodemo.web.ArticleController;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.Rollback;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Opt in with a local, owned Agent draft. Exercise the real repositories in a single rollback-only test. */
@DataJpaTest(showSql=false, properties={"spring.jpa.hibernate.ddl-auto=none","spring.sql.init.mode=never"})
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named="GEO_STUDIO_TEST_ARTICLE", matches="[1-9][0-9]*")
class StudioDraftWorkflowIT {
    @Autowired ArticleRepository articles;
    @Autowired AgentLogRepository logs;
    @Autowired AgentRunRepository runs;
    @Autowired TaskRepository tasks;
    @Autowired AccountRepository accounts;
    @Autowired EntityManager em;

    @Test @Rollback @Transactional
    void editReloadSubmitAndBlockSelfReview() {
        var article=articles.findById(Long.valueOf(System.getenv("GEO_STUDIO_TEST_ARTICLE"))).orElseThrow();
        assertNotNull(article.studioRunId);
        assertEquals("草稿",article.status);
        assertEquals(StudioDrafts.CHECKED,article.studioCheck);
        var access=new WorkspaceAccess(accounts);
        var drafts=new StudioDrafts(runs,articles,logs,tasks,new ObjectMapper());
        var controller=new ArticleController(articles,logs,null,access,drafts,null);
        var auth=new UsernamePasswordAuthenticationToken(article.createdBy,null,List.of());
        SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            Long brand=article.brandId, id=article.id, runId=article.studioRunId;
            assertEquals(WorkspaceAccount.Role.OPERATOR,access.requireBrand(brand).role);
            assertEquals(accounts.findAll().stream().anyMatch(u -> u.role==WorkspaceAccount.Role.OPERATOR
                && !article.createdBy.equals(u.username) && u.brandIds.contains(brand)),controller.reviewers(id,brand).available());
            String original=runs.findById(runId).orElseThrow().draft;
            String body="选购核对清单\n\n"+article.content;
            var change=new ArticleController.Update(brand,id,article.title,body,article.updatedAt);
            var updated=controller.save(change);
            assertEquals(StudioDrafts.CHANGED,updated.studioCheck);
            em.flush();
            em.clear();
            assertThrows(ResponseStatusException.class,()->controller.save(change));
            var run=runs.findById(runId).orElseThrow();
            assertEquals(original,run.draft);
            assertTrue(drafts.context(run).contains("选购核对清单"));
            var saved=articles.findById(id).orElseThrow();
            assertEquals(body,saved.content);
            assertEquals(drafts.context(run),logs.findById(saved.agentLogId).orElseThrow().reply);
            var submitted=controller.submit(id,new ArticleController.Submit(brand,saved.updatedAt));
            em.flush();
            em.clear();
            assertEquals("待审核",articles.findById(id).orElseThrow().status);
            assertThrows(ResponseStatusException.class,()->controller.save(
                    new ArticleController.Update(brand,id,article.title,article.content,submitted.updatedAt)));
            var denied=assertThrows(ResponseStatusException.class,()->controller.review(id,
                    new ArticleController.Review(brand,true,"",submitted.updatedAt)));
            assertEquals("不能审核本人创建的稿件",denied.getReason());
            assertThrows(ResponseStatusException.class,()->controller.withdraw(id,
                    new ArticleController.Submit(brand,"stale")));
            var restored=controller.withdraw(id,new ArticleController.Submit(brand,submitted.updatedAt));
            em.flush();
            em.clear();
            assertNull(restored.submittedAt);
            assertEquals("草稿",articles.findById(id).orElseThrow().status);
        } finally { SecurityContextHolder.clearContext(); }
    }
}
