package com.geodemo.service;

import com.geodemo.domain.*;
import com.geodemo.repo.*;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.stream.Collectors;

@Service
public record DecisionSupport(ResearchTools tools, PublicationRepository publications, TaskRepository tasks,
                              QuestionRepository questions, OptimizationRepository studies) {
    public record Observation(Long responseId,String platform,String mode,String model,boolean mentioned,Integer rank) {}
    public record Advice(Long questionId,String question,String batch,List<Observation> samples,
                         int platforms,boolean split,String action,String reason,Long publicationId,Long lastStudy) {}
    public record Plan(List<Advice> options,Long priority,String rationale) {}

    static List<PromptResponse> cohort(List<PromptResponse> rows) {
        // Never splice two collection times together to manufacture a comparison.
        var batches=rows.stream().filter(r->r.batchKey!=null && r.succeeded() && !r.demoSeed)
                .collect(Collectors.groupingBy(r->r.batchKey,LinkedHashMap::new,Collectors.toList()));
        for (var set:batches.values()) if (set.stream().map(r->r.platformKey).distinct().count()>=2)
            return set;
        return batches.isEmpty() ? List.of() : batches.values().iterator().next();
    }

    public List<Object> iterations(Long brand) {
        var rows=new ArrayList<Object>();
        for (var study:studies.findTop12ByBrandIdOrderByIdDesc(brand).stream().limit(3).toList()) {
            if (study.snapshot==null) continue;
            try {
                var data=tools.json().readValue(study.snapshot,OptimizationService.Frozen.class);
                var measures=data.rounds().stream().map(round->Map.of("version",round.version(),
                        "action",round.action(),"outcome",round.conclusion(),
                        "control",round.control()==null?"未设置":OptimizationService.metrics(round.control().answer()))).toList();
                rows.add(Map.of("study",study.id,"repeatOf",Objects.toString(study.repeatOf,"首次实验"),"question",data.main(),"article",data.target(),
                        "baseline",OptimizationService.metrics(data.base()),"rounds",measures,
                        "status",study.status,"stopReason",Objects.toString(study.stopReason,"")));
            } catch (java.io.IOException e) { throw new IllegalStateException("实验记录格式错误"); }
        }
        return rows;
    }

    public Plan plan(Long brand) {
        var data=tools.recent(brand);
        var pages=publications.findByBrandIdOrderByIdDesc(brand);
        var queue=tasks.findByBrandIdOrderByIdDesc(brand);
        var history=studies.findTop12ByBrandIdOrderByIdDesc(brand);
        var options=new ArrayList<Advice>();
        for (var q:questions.findByBrandIdOrderByIdAsc(brand)) {
            var all=data.stream().filter(r->q.id.equals(r.questionId)).toList();
            var matched=cohort(all);
            int n=(int)matched.stream().map(r->r.platformKey).distinct().count();
            boolean split=matched.stream().anyMatch(PromptResponse::mentioned)
                    && matched.stream().anyMatch(r->!r.mentioned());
            var observations=matched.stream().map(r->new Observation(r.id,r.platformKey,r.engine,r.model,
                    r.mentioned(),r.mentionRank)).toList();
            var linked=queue.stream().filter(t->q.id.equals(t.questionId)).toList();
            var page=pages.stream().filter(p->linked.stream().anyMatch(t->p.articleId.equals(t.articleId))).findFirst();
            var last=history.stream().filter(r->q.id.equals(r.questionId) && page.isPresent()
                    && page.get().id.equals(r.publicationId)).findFirst();
            String action, reason;
            if (all.isEmpty()) {
                action="COLLECT"; reason="近 30 天没有有效回答，先建立基线。";
            } else if (n<2) {
                action="COLLECT"; reason="缺少同批、不同平台的成功回答，先补齐可比较的样本。";
            } else if (page.isPresent() && last.isPresent()) {
                action="REVIEW"; reason="已有多轮实验记录，先检查版本差异和停止原因，避免重复调用。";
            } else if (page.isPresent()) {
                action="OPTIMIZE"; reason="已有同题发布稿，可先固定语料，测试文章结构调整。";
            } else if (!linked.isEmpty()) {
                action="FOLLOW"; reason="已有内容任务，核对稿件状态和证据后再决定发布。";
            } else if (split || matched.stream().noneMatch(PromptResponse::mentioned)) {
                action="DRAFT"; reason=split?"同题出现提及分歧，核对原文后再选题。":"同批均未提及，先补充可验证的产品资料。";
            } else {
                action="OBSERVE"; reason="本批均有提及，保留原始样本，后续观察稳定性。";
            }
            options.add(new Advice(q.id,q.text,matched.isEmpty()?null:matched.getFirst().batchKey,observations,n,split,
                    action,reason,page.map(p->p.id).orElse(null),last.map(r->r.id).orElse(null)));
        }
        var priority=List.of("OPTIMIZE","COLLECT","DRAFT","FOLLOW","REVIEW","OBSERVE");
        options.sort(Comparator.comparingInt((Advice a)->priority.indexOf(a.action))
                .thenComparing(a-> !a.split).thenComparing(Advice::questionId));
        return new Plan(options.stream().limit(20).toList(),options.isEmpty()?null:options.getFirst().questionId,
                "优先验证已有同题文章，其次补齐跨平台样本、处理缺口和跟进任务。同类优先检查提及分歧。");
    }
}
