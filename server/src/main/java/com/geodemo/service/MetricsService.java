package com.geodemo.service;

import com.geodemo.domain.Brand;
import com.geodemo.domain.Citation;
import com.geodemo.domain.PromptResponse;
import com.geodemo.repo.BrandRepository;
import com.geodemo.repo.CitationRepository;
import com.geodemo.repo.PromptResponseRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * 所有指标都从 prompt_response 原始回答聚合得出。
 * 换了时间窗口或引擎，结果会跟着变 —— 这是和「把比率直接存字段」最本质的区别。
 */
@Service
public class MetricsService {

    private final PromptResponseRepository responses;
    private final CitationRepository citations;
    private final BrandRepository brands;

    public MetricsService(PromptResponseRepository responses, CitationRepository citations,
                          BrandRepository brands) {
        this.responses = responses;
        this.citations = citations;
        this.brands = brands;
    }

    public Map<String, Object> snapshot(Long brandId, int days, String engine) {
        if (days < 1 || days > 365) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST,"统计天数应在 1 到 365 天内");
        Instant from = Instant.now().minus(days, ChronoUnit.DAYS);

        List<PromptResponse> raw;
        if (engine != null && !engine.isBlank()) {
            raw = responses.findByBrandIdAndEngineAndCollectedAtAfterOrderByCollectedAtAsc(brandId, engine, from);
        } else {
            raw = responses.findByBrandIdAndCollectedAtAfterOrderByCollectedAtAsc(brandId, from);
        }

        List<PromptResponse> ok = raw.stream().filter(PromptResponse::succeeded)
                .filter(r -> !r.demoSeed && r.questionId != null).toList();
        var exposure = Exposure.from(ok);
        int sample = ok.size();
        long mentioned = exposure.hits();
        double mentionRate = exposure.mentionRate();
        double top3Rate = exposure.top3Rate();

        double avgRank = ok.stream()
                .filter(PromptResponse::mentioned)
                .mapToInt(r -> r.mentionRank == null ? 0 : r.mentionRank)
                .filter(r -> r > 0)
                .average()
                .orElse(0);
        avgRank = round(avgRank);

        double visibility = round(mentionRate * 0.6 + top3Rate * 0.4);

        // 口碑健康度只在「确实提到了品牌」的回答上计算，且分子分母同口径：
        // 未被提及的回答情感天然是 neutral，若混进来会让从未出现的品牌也拿到 60 分，
        // 也会让健康度超过 100。没有露出就没有口碑可言，故 separate 统计。
        List<PromptResponse> mentionedOnly = ok.stream().filter(PromptResponse::mentioned).toList();
        long mPos = mentionedOnly.stream().filter(r -> "positive".equals(r.sentiment)).count();
        long mNeu = mentionedOnly.stream().filter(r -> r.sentiment == null || "neutral".equals(r.sentiment)).count();
        double health = mentioned == 0 ? 0 : round((mPos * 1.0 + mNeu * 0.6) * 100.0 / mentioned);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("brandId", brandId);
        body.put("days", days);
        body.put("engine", engine == null ? "" : engine);
        body.put("sampleSize", sample);
        // 演示种子与真实采集分开统计，前端据此如实标注数据来源
        long seedSample = ok.stream().filter(r -> r.demoSeed).count();
        body.put("seedSample", seedSample);
        body.put("realSample", sample - seedSample);
        body.put("failedCount", raw.stream().filter(r -> !r.succeeded()).count());
        body.put("exposure", exposure);
        body.put("mentionRate", mentionRate);
        body.put("avgRank", avgRank);
        body.put("top3Rate", top3Rate);
        body.put("visibility", visibility);
        body.put("health", health);
        body.put("sentiment", mentioned == 0 ? null : Map.of(
                "positive", round(mPos * 100.0 / mentioned),
                "neutral", round(mNeu * 100.0 / mentioned),
                "negative", round((mentioned - mPos - mNeu) * 100.0 / mentioned),
                "score", health, "sampleSize", mentioned));
        body.put("engines", byEngine(ok));
        body.put("trend", trend(ok, days));
        body.put("shareOfVoice", shareOfVoice(brandId, ok));
        body.put("channels", channelBreakdown(brandId, from, engine));

        // 与上一等长周期对比，涨跌全部由真实数据算出，没有对比数据时标记为不可用
        Instant prevFrom = from.minus(days, ChronoUnit.DAYS);
        List<PromptResponse> prevOk = responses
                .findByBrandIdAndCollectedAtAfterOrderByCollectedAtAsc(brandId, prevFrom)
                .stream()
                .filter(PromptResponse::succeeded)
                .filter(r -> !r.demoSeed && r.questionId != null && (engine == null || engine.isBlank() || engine.equals(r.engine)))
                .filter(r -> r.collectedAt.isBefore(from))
                .toList();

        double prevMention = 0;
        double prevTop3 = 0;
        double prevVisibility = 0;
        double prevHealth = 0;
        if (!prevOk.isEmpty()) {
            var previous = Exposure.from(prevOk);
            prevMention = previous.mentionRate();
            prevTop3 = previous.top3Rate();
            prevVisibility = round(prevMention * 0.6 + prevTop3 * 0.4);

            List<PromptResponse> prevMentionedOnly = prevOk.stream().filter(PromptResponse::mentioned).toList();
            long prevPos = prevMentionedOnly.stream().filter(r -> "positive".equals(r.sentiment)).count();
            long prevNeu = prevMentionedOnly.stream()
                    .filter(r -> r.sentiment == null || "neutral".equals(r.sentiment)).count();
            prevHealth = prevMentionedOnly.isEmpty() ? 0
                    : round((prevPos * 1.0 + prevNeu * 0.6) * 100.0 / prevMentionedOnly.size());
        }

        body.put("previousSampleSize", prevOk.size());
        body.put("hasComparison", !prevOk.isEmpty());
        body.put("visibilityDelta", round(visibility - prevVisibility));
        body.put("mentionDelta", round(mentionRate - prevMention));
        body.put("top3Delta", round(top3Rate - prevTop3));
        body.put("healthDelta", round(health - prevHealth));

        return body;
    }

    /** 分引擎统计，直接来自真实采集，不再用 visibility ± 偏移量编造 */
    private List<Map<String, Object>> byEngine(List<PromptResponse> ok) {
        Map<String, List<PromptResponse>> grouped = ok.stream()
                .collect(Collectors.groupingBy(r -> r.engine == null ? "未知" : r.engine,
                        LinkedHashMap::new, Collectors.toList()));

        List<Map<String, Object>> list = new ArrayList<>();
        grouped.forEach((engine, items) -> {
            int sample = items.size();
            var values = Exposure.from(items);
            double mention = values.mentionRate();
            double top3Rate = values.top3Rate();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", engine);
            m.put("sampleSize", sample);
            m.put("mentionRate", mention);
            m.put("top3Rate", top3Rate);
            m.put("visibility", round(mention * 0.6 + top3Rate * 0.4));
            list.add(m);
        });
        list.sort(Comparator.comparingDouble((Map<String, Object> m) -> (double) m.get("visibility")).reversed());
        return list;
    }

    /** 按自然日聚合提及率；采集天数不足时只有一个点，这是真实的采样密度 */
    private List<Map<String, Object>> trend(List<PromptResponse> ok, int days) {
        Map<LocalDate, List<PromptResponse>> byDay = ok.stream()
                .collect(Collectors.groupingBy(
                        r -> r.collectedAt.atZone(ZoneId.systemDefault()).toLocalDate(),
                        TreeMap::new, Collectors.toList()));

        List<Map<String, Object>> points = new ArrayList<>();
        byDay.forEach((day, items) -> {
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("date", day.toString());
            point.put("mentionRate", Exposure.from(items).mentionRate());
            point.put("sampleSize", items.size());
            points.add(point);
        });
        return points;
    }

    /** Only explicitly configured competitors share this workspace's answer set. */
    private Map<String,Object> shareOfVoice(Long brandId, List<PromptResponse> rows) {
        if (rows.isEmpty()) return Map.of("totalMentions",0,"items",List.of());
        List<Brand> group = new ArrayList<>();
        brands.findById(brandId).ifPresent(group::add);
        group.addAll(brands.findByCompetitorOf(brandId));
        long questions = rows.stream().map(r -> r.questionId).distinct().count();
        List<Map<String,Object>> items = new ArrayList<>();
        int total = 0;
        for (var brand : group) {
            var aliases = CollectionService.aliasesOf(brand);
            boolean self = brandId.equals(brand.id);
            var top = new java.util.HashSet<Long>();
            var seen = new java.util.HashSet<Long>();
            int mentions = 0;
            for (var row : rows) {
                var match = self ? null : AnswerAnalyzer.analyze(row.rawAnswer, aliases);
                if (!(self ? row.mentioned() : match.mentioned)) continue;
                mentions++;
                seen.add(row.questionId);
                int rank = self ? java.util.Objects.requireNonNullElse(row.mentionRank, 0) : match.rank;
                if (rank > 0 && rank <= 3) top.add(row.questionId);
            }
            Map<String,Object> item = new LinkedHashMap<>();
            item.put("self",self);
            item.put("name",brand.name);
            item.put("mentions",mentions);
            item.put("questionRate",round(seen.size()*100.0/questions));
            item.put("top3",round(top.size()*100.0/questions));
            total += mentions;
            items.add(item);
        }
        for (var item : items) item.put("share",total==0 ? 0 : round((int)item.get("mentions")*100.0/total));
        items.sort(Comparator.comparingInt((Map<String,Object> m)->(int)m.get("mentions")).reversed());
        return Map.of("totalMentions",total,"items",items);
    }

    private List<Map<String, Object>> channelBreakdown(Long brandId, Instant from, String engine) {
        List<Citation> list = citations.findByBrandIdAndCollectedAtAfter(brandId, from).stream()
                .filter(c -> "CITED".equals(c.origin)).toList();
        if (engine != null && !engine.isBlank()) {
            list = list.stream().filter(c -> engine.equals(c.engine)).toList();
        }

        Map<String, Long> byType = list.stream()
                .collect(Collectors.groupingBy(c -> c.channelType == null ? "其他" : c.channelType,
                        Collectors.counting()));
        int total = list.size();

        List<Map<String, Object>> out = new ArrayList<>();
        byType.forEach((type, count) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", type);
            m.put("count", count);
            m.put("share", total == 0 ? 0 : round(count * 100.0 / total));
            out.add(m);
        });
        out.sort(Comparator.comparingLong((Map<String, Object> m) -> (long) m.get("count")).reversed());
        return out;
    }

    private double round(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }
}
