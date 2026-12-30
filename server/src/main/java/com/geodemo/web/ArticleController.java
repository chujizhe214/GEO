package com.geodemo.web;

import com.geodemo.domain.Article;
import com.geodemo.repo.ArticleRepository;
import com.geodemo.repo.AgentLogRepository;
import com.geodemo.service.AgentService;
import com.geodemo.service.StudioDrafts;
import com.geodemo.service.ManuscriptAssistant;
import com.geodemo.service.WorkspaceAccess;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

@RestController
@RequestMapping("/api/articles")
public class ArticleController {
    private static final String DRAFT = "草稿";
    private static final String PENDING = "待审核";
    private static final String RETURNED = "已退回";

    private final ArticleRepository articles;
    private final AgentLogRepository agentLogs;
    private final AgentService agent;
    private final WorkspaceAccess access;
    private final StudioDrafts drafts;
    private final ManuscriptAssistant assistant;

    public ArticleController(ArticleRepository articles, AgentLogRepository agentLogs, AgentService agent,
                             WorkspaceAccess access, StudioDrafts drafts, ManuscriptAssistant assistant) {
        this.assistant = assistant;
        this.drafts = drafts;
        this.articles = articles;
        this.agentLogs = agentLogs;
        this.agent = agent;
        this.access = access;
    }

    public record Create(Long brandId, String title, Long agentLogId) { }
    public record Update(Long brandId, Long id, String title, String content, String updatedAt) { }
    public record Submit(Long brandId, String updatedAt) { }
    public record RevisionRequest(Long brandId, String updatedAt, String title, String content, String instruction) { }
    public record Review(Long brandId, Boolean approved, String note, String updatedAt) { }

    @GetMapping("/{id}/evidence")
    public List<AgentService.Evidence> evidence(@PathVariable Long id, @RequestParam Long brandId) {
        access.requireBrand(brandId);
        var article = articles.findByIdAndBrandId(id, brandId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "稿件不存在"));
        return agent.evidenceForArticle(article.agentLogId, brandId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Article create(@RequestBody Create request) {
        var user = access.requireBrand(request.brandId());
        String draftTitle = request.title();
        String text = "";
        if (request.agentLogId() != null) {
            var log = agentLogs.findByIdAndAccountIdAndBrandId(request.agentLogId(), user.id, request.brandId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "当前账号没有这条对话"));
            String heading = "\n\n循证初稿\n标题｜";
            int start = log.reply.indexOf(heading);
            if (!"已回答".equals(log.outcome) || !"优化计划".equals(log.task) || start < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "这条回答没有可保存的初稿");
            }
            text = log.reply.substring(start + heading.length());
            int firstLine = text.indexOf('\n');
            if (firstLine < 0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "初稿正文缺失");
            draftTitle = text.substring(0, firstLine);
            text = text.substring(firstLine + 1) + "\n\n监测和知识依据见智能体对话 #" + log.id + "。";
        }
        var article = new Article(request.brandId(), title(draftTitle), DRAFT, Instant.now().toString(), text);
        article.agentLogId = request.agentLogId();
        article.contentFormat = "text";
        article.createdBy = user.username;
        return articles.save(article);
    }

    @PutMapping
    @Transactional
    public Article save(@RequestBody Update request) {
        var user = access.requireBrand(request.brandId());
        var article = load(request.id(), request.brandId(), request.updatedAt());
        StudioDrafts.requireAuthor(user, article);
        requireStatus(DRAFT.equals(article.status) || RETURNED.equals(article.status), "当前稿件状态不可编辑");
        var heading = title(request.title());
        var content = request.content() == null ? "" : request.content().strip();
        if (heading.equals(article.title) && content.equals(article.content)) return article;
        article.title = heading;
        article.content = content;
        if (article.content.length() > 8000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "稿件正文最多 8000 字");
        }
        article.contentFormat = "text";
        drafts.edited(article);
        touch(article);
        return article;
    }

    @PostMapping("/{id}/revise")
    public ManuscriptAssistant.Revision revise(@PathVariable Long id, @RequestBody RevisionRequest request) {
        var user = access.requireBrand(request.brandId());
        var article = drafts.forAssistant(id, request.brandId(), user, request.updatedAt());
        return assistant.propose(article, request.title(), request.content(), request.instruction());
    }

    @PostMapping("/{id}/check")
    public Article check(@PathVariable Long id, @RequestBody Submit request) {
        var user = access.requireBrand(request.brandId());
        var article = drafts.forAssistant(id, request.brandId(), user, request.updatedAt());
        var result = assistant.check(article);
        return drafts.finishCheck(id, request.brandId(), user, request.updatedAt(), result);
    }

    public record ReviewAvailability(boolean available) { }

    @GetMapping("/{id}/reviewers")
    public ReviewAvailability reviewers(@PathVariable Long id, @RequestParam Long brandId) {
        var user = access.requireBrand(brandId);
        var article = articles.findByIdAndBrandId(id, brandId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "稿件不存在"));
        StudioDrafts.requireAuthor(user, article);
        return new ReviewAvailability(access.hasReviewer(brandId, article.createdBy));
    }

    @PostMapping("/{id}/withdraw")
    @Transactional
    public Article withdraw(@PathVariable Long id, @RequestBody Submit request) {
        var user = access.requireBrand(request.brandId());
        var article = load(id, request.brandId(), request.updatedAt());
        if (article.studioRunId == null || !user.username.equals(article.createdBy))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只可撤回自己创建的 Agent 稿件");
        requireStatus(PENDING.equals(article.status), "只能撤回尚未审核的稿件");
        article.status = DRAFT;
        article.submittedAt = null;
        touch(article);
        return article;
    }

    @PostMapping("/{id}/submit")
    @Transactional
    public Article submit(@PathVariable Long id, @RequestBody Submit request) {
        var user = access.requireBrand(request.brandId());
        var article = load(id, request.brandId(), request.updatedAt());
        StudioDrafts.requireAuthor(user, article);
        requireStatus(DRAFT.equals(article.status) || RETURNED.equals(article.status), "只有草稿或退回稿件可以送审");
        requireStatus(article.content != null && !article.content.isBlank(), "请填写并保存正文后送审");
        drafts.requireSubmittable(article);
        article.status = PENDING;
        article.submittedAt = Instant.now();
        article.reviewedAt = null;
        article.reviewedBy = null;
        article.reviewNote = null;
        touch(article);
        return article;
    }

    @PostMapping("/{id}/review")
    @Transactional
    public Article review(@PathVariable Long id, @RequestBody Review request) {
        var user = access.requireBrand(request.brandId());
        var article = load(id, request.brandId(), request.updatedAt());
        requireStatus(PENDING.equals(article.status), "只有待审核稿件可以审核");
        requireStatus(!user.username.equals(article.createdBy),"不能审核本人创建的稿件");
        String note = request.note() == null ? "" : request.note().strip();
        if (request.approved() == null || note.length() > 500 || (!request.approved() && note.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择审核结果。退回时须填写 1–500 字的说明");
        }
        article.status = request.approved() ? Article.APPROVED : RETURNED;
        article.reviewedBy = user.username;
        article.reviewedAt = Instant.now();
        article.reviewNote = note;
        touch(article);
        return article;
    }

    private Article load(Long id, Long brandId, String updatedAt) {
        var article = articles.findForUpdate(id, brandId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "稿件不存在"));
        requireStatus(updatedAt != null && Objects.equals(article.updatedAt, updatedAt), "稿件已更新，请刷新后重试");
        return article;
    }

    private String title(String value) {
        if (value == null || value.isBlank() || value.strip().length() > 150) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入 1–150 字的稿件标题");
        }
        return value.strip();
    }

    private void touch(Article article) {
        article.updatedAt = Instant.now().toString();
    }

    private void requireStatus(boolean allowed, String message) {
        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, message);
        }
    }
}
