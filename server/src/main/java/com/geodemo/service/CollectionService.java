package com.geodemo.service;

import com.geodemo.config.EngineProperties;
import com.geodemo.domain.Brand;
import com.geodemo.domain.Citation;
import com.geodemo.domain.MonitorQuestion;
import com.geodemo.domain.PromptResponse;
import com.geodemo.repo.BrandRepository;
import com.geodemo.repo.CitationRepository;
import com.geodemo.repo.PromptResponseRepository;
import com.geodemo.repo.QuestionRepository;
import jakarta.annotation.PreDestroy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 采集编排：把「问题集 × 可用引擎」逐个送去真实调用，落库原始回答与引用。
 * 单条失败不会中断整批，失败原因会写进 PromptResponse.errorMessage。
 */
@Service
public class CollectionService {

    private final BrandRepository brands;
    private final QuestionRepository questions;
    private final PromptResponseRepository responses;
    private final CitationRepository citations;
    private final MonitoringPlatforms platforms;
    private final CreditService credits;

    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    public CollectionService(BrandRepository brands, QuestionRepository questions,
                             PromptResponseRepository responses, CitationRepository citations,
                             MonitoringPlatforms platforms, CreditService credits) {
        this.brands = brands;
        this.questions = questions;
        this.responses = responses;
        this.citations = citations;
        this.platforms=platforms;
        this.credits = credits;
    }

    @PreDestroy
    void shutdown() {
        pool.shutdownNow();
    }

    public Map<String, Object> collect(Long brandId, Long accountId, List<Long> questionIds,
                                       List<String> engineIds, Integer limit) {
        Brand brand = brands.findById(brandId)
                .orElseThrow(() -> new IllegalArgumentException("品牌不存在：" + brandId));

        List<MonitorQuestion> targets = resolveQuestions(brandId, questionIds, limit);
        if (targets.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该品牌下没有可采集的问题，请先添加监测问题");
        }

        var engines = platforms.select(engineIds);
        String batch = java.util.UUID.randomUUID().toString();
        if (engines.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "没有可用的引擎：请先在 application.yml 的 geodemo.ai.engines 下为至少一个引擎填写 api-key");
        }
        List<String> aliases = aliasesOf(brand);

        // 按「问题 × 引擎」预扣积分：先付费再调用，避免调用完才发现余额不够。
        // 失败的调用单元在结果统计后退回，所以只为自己真正拿到的数据付费。
        int cloudCount=(int)engines.stream().filter(t->!t.choice().local()).count();
        int plannedCalls = targets.size() * cloudCount;
        int charged = plannedCalls * CreditService.UNIT_COST;
        if (charged>0) credits.charge(accountId, charged, "真实采集",
                String.format("%s：%d 条问题 × %d 个引擎 = %d 次调用",
                        brand.name, targets.size(), cloudCount, plannedCalls));

        List<CompletableFuture<Map<String, Object>>> futures = new ArrayList<>();
        for (var engine : engines) {
            for (MonitorQuestion question : targets) {
                futures.add(CompletableFuture.supplyAsync(
                        () -> probeOne(brand, question, engine, aliases, batch), pool));
            }
        }

        List<Map<String, Object>> details = new ArrayList<>();
        int success = 0;
        int failed = 0;
        for (CompletableFuture<Map<String, Object>> future : futures) {
            Map<String, Object> detail = future.join();
            details.add(detail);
            if (Boolean.TRUE.equals(detail.get("ok"))) {
                success++;
            } else {
                failed++;
            }
        }

        int paidFailures=(int)details.stream().filter(d->Boolean.FALSE.equals(d.get("ok"))
                && Boolean.FALSE.equals(d.get("local"))).count();
        int refunded = paidFailures * CreditService.UNIT_COST;
        if (refunded > 0) {
            credits.refund(accountId, refunded, "采集失败退回",
                    String.format("%s：%d 次调用失败", brand.name, paidFailures));
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("brandId", brandId);
        report.put("batchKey",batch);
        report.put("cloudCalls",plannedCalls);
        report.put("charged", charged - refunded);
        report.put("refunded", refunded);
        report.put("unitCost", CreditService.UNIT_COST);
        report.put("questionCount", targets.size());
        report.put("engineCount", engines.size());
        report.put("success", success);
        report.put("failed", failed);
        report.put("details", details);
        return report;
    }

    private Map<String, Object> probeOne(Brand brand, MonitorQuestion question,
                                         MonitoringPlatforms.Target target, List<String> aliases, String batch) {
        var engine=target.engine();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("questionId", question.id);
        detail.put("question", question.text);
        detail.put("engine", engine.getName());
        detail.put("local",target.choice().local());

        ProbeResult result;
        try {
            result = platforms.chat(target, question.text);
        } catch (Exception e) {
            result = ProbeResult.failed(e.getClass().getSimpleName() + ": " + e.getMessage(), 0);
        }

        PromptResponse record = new PromptResponse();
        record.questionId = question.id;
        record.brandId = brand.id;
        record.engine = engine.getName();
        record.platformKey=target.choice().platform();
        record.modeKey=target.choice().id();
        record.structuredAnswer=result.structuredAnswer;
        record.batchKey=batch;
        record.model = engine.getModel();
        record.promptText = truncate(question.text, 480);
        record.latencyMs = result.latencyMs;
        record.tokensIn = result.tokensIn;
        record.tokensOut = result.tokensOut;
        record.collectedAt = Instant.now();

        if (!result.ok() || PromptResponse.echoed(question.text,result.answer)) {
            record.errorMessage = result.ok() ? "仅复述问题，已排除" : truncate(result.error, 480);
            record.rawAnswer = result.answer;
            PromptResponse saved = responses.save(record);
            detail.put("ok", false);
            detail.put("error", record.errorMessage);
            detail.put("responseId", saved.id);
            return detail;
        }

        record.rawAnswer = result.answer;
        AnswerAnalyzer.Mention mention = AnswerAnalyzer.analyze(result.answer, aliases);
        record.brandMentioned = mention.mentioned;
        record.mentionRank = mention.rank;
        record.mentionPosition = mention.position;
        record.sentiment = mention.sentiment;
        record.evidence = truncate(mention.evidence, 1000);

        PromptResponse saved = responses.save(record);

        int citationCount = persistCitations(brand, engine, saved, result);
        saved.markedCitations=citationCount;
        responses.save(saved);

        detail.put("ok", true);
        detail.put("responseId", saved.id);
        detail.put("mentioned", mention.mentioned);
        detail.put("rank", mention.rank);
        detail.put("sentiment", mention.sentiment);
        detail.put("citations", citationCount);
        detail.put("answerPreview", truncate(result.answer, 120));
        return detail;
    }

    private int persistCitations(Brand brand, EngineProperties.Engine engine,
                                 PromptResponse response, ProbeResult result) {
        Map<String, ProbeResult.Draft> unique = new LinkedHashMap<>();

        for (ProbeResult.Draft draft : result.builtinCitations) {
            merge(unique, draft);
        }
        for (ProbeResult.Draft draft : AnswerAnalyzer.extractCitations(result.answer)) {
            merge(unique, draft);
        }

        int index = 1;
        for (ProbeResult.Draft draft : unique.values()) {
            Citation citation = new Citation();
            citation.responseId = response.id;
            citation.brandId = brand.id;
            citation.engine = engine.getName();
            citation.origin = draft.origin;
            citation.url = truncate(draft.url, 1800);
            citation.domain = draft.domain;
            citation.channelType = draft.channelType;
            citation.title = truncate(draft.title, 480);
            citation.snippet = draft.snippet;
            citation.position = index++;
            citation.collectedAt = response.collectedAt;
            citations.save(citation);
        }
        return (int) unique.values().stream().filter(d->"CITED".equals(d.origin)).count();
    }

    private void merge(Map<String, ProbeResult.Draft> unique, ProbeResult.Draft draft) {
        if (draft == null || draft.url == null || draft.url.isBlank()) {
            return;
        }
        if (!draft.url.matches("(?i)https?://[^\\s]+") || draft.url.length() > 1800) return;
        if (unique.containsKey(draft.url)) {
            // 引擎给的回溯信息更完整，优先保留它的标题和摘要
            ProbeResult.Draft exist = unique.get(draft.url);
            if ((exist.title == null || exist.title.isBlank()) && draft.title != null) {
                exist.title = draft.title;
            }
            if ((exist.snippet == null || exist.snippet.isBlank()) && draft.snippet != null) {
                exist.snippet = draft.snippet;
            }
            return;
        }
        if (draft.domain == null || draft.domain.isBlank()) {
            draft.domain = AnswerAnalyzer.hostOf(draft.url);
        }
        if (draft.channelType == null || "其他".equals(draft.channelType)) {
            draft.channelType = AnswerAnalyzer.classifyChannel(draft.domain);
        }
        unique.put(draft.url, draft);
    }

    private List<MonitorQuestion> resolveQuestions(Long brandId, List<Long> questionIds, Integer limit) {
        int max = (limit == null || limit <= 0) ? 3 : Math.min(limit, 20);
        if (questionIds != null && !questionIds.isEmpty()) {
            if (questionIds.size() > 20 || questionIds.stream().anyMatch(java.util.Objects::isNull)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "每次可选择 1–20 条监控问题");
            }
            var ids = new LinkedHashSet<>(questionIds);
            var picked = questions.findAllById(ids);
            if (picked.size() != ids.size() || picked.stream().anyMatch(question -> !brandId.equals(question.brandId))) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "监控问题不存在于当前品牌");
            }
            return picked;
        }
        // 待采集的问题正是要采的对象，不能排除；按 id 顺序取前 max 条
        return questions.findByBrandIdOrderByIdAsc(brandId).stream()
                .limit(max)
                .toList();
    }

    /** 品牌名 + 配置的别名 + 去掉行业后缀的简称 */
    static List<String> aliasesOf(Brand brand) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (brand.aliases != null && !brand.aliases.isBlank()) {
            for (String alias : brand.aliases.split("[,，;；/]")) {
                if (!alias.isBlank()) {
                    set.add(alias.trim());
                }
            }
        }
        if (brand.name != null && !brand.name.isBlank()) {
            set.add(brand.name.trim());
            if ("小米汽车".equals(brand.name.trim())) {
                set.add("小米澎程");set.add("小米 澎程");
                set.add("小米N70");set.add("小米 N70");set.add("小米N90");set.add("小米 N90");
            }
            for (String suffix : new String[]{"生物科技", "科技有限公司", "股份有限公司", "有限公司", "集团", "股份", "科技"}) {
                String name = brand.name.trim();
                if (name.length() > suffix.length() + 1 && name.endsWith(suffix)) {
                    set.add(name.substring(0, name.length() - suffix.length()));
                }
            }
        }
        return new ArrayList<>(set);
    }

    /**
     * 用当前解析规则重新分析库里已有的原始回答，刷新提及、位次、情感与证据句。
     *
     * 用途：解析算法修正后（例如位次在编号项嵌套子项时被误判），
     * 不必重新调用引擎，也能让历史数据对齐新口径。只动派生字段，原文与调用痕迹不变。
     */
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> reindex(Long brandId) {
        var brand = brands.findById(brandId).orElseThrow();
        List<String> aliases = aliasesOf(brand);
        List<PromptResponse> all = responses.findByBrandIdOrderByCollectedAtDesc(brandId);
        int changed = 0;
        int scanned = 0;
        for (PromptResponse record : all) {
            if (!record.succeeded() || record.rawAnswer == null || record.rawAnswer.isBlank()) {
                continue;
            }
            scanned++;
            AnswerAnalyzer.Mention mention = AnswerAnalyzer.analyze(record.rawAnswer, aliases);
            boolean same = java.util.Objects.equals(record.brandMentioned, mention.mentioned)
                    && java.util.Objects.equals(record.mentionRank, mention.rank)
                    && java.util.Objects.equals(record.sentiment, mention.sentiment);
            if (!same) {
                changed++;
            }
            record.brandMentioned = mention.mentioned;
            record.mentionRank = mention.rank;
            record.mentionPosition = mention.position;
            record.sentiment = mention.sentiment;
            record.evidence = truncate(mention.evidence, 1000);
        }
        if (changed > 0) {
            responses.saveAll(all);
        }
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("brand", brand.name);
        body.put("scanned", scanned);
        body.put("changed", changed);
        return body;
    }

    private static String truncate(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}
