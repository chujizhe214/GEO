package com.geodemo.service;

import com.geodemo.repo.*;
import com.geodemo.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.StrategyPolicy.*;

@Service
public class StrategyStore {
    private final StrategyRevisionRepository archives;
    private final KnowledgeRepository knowledge;
    private final StrategyPlanRepository plans;
    private final StrategyTrialRepository trials;
    public StrategyStore(KnowledgeRepository knowledge,StrategyPlanRepository plans,StrategyTrialRepository trials, StrategyRevisionRepository archives) {
        this.archives=archives;
        this.knowledge=knowledge;this.plans=plans;this.trials=trials;
    }
    static String prefix(long plan){return "PRODUCT-GEO-LAB-"+plan+"-";}
    @Transactional
    public void advance(Long brand,Long planId,String digest,String next) {
        var p=plans.lock(brand,planId).orElseThrow();
        require(p.digest.equals(digest)&&"ROLLED_BACK".equals(p.state),"请先核对回退记录");
        var history=new StrategyRevision();
        history.brandId=brand;history.planId=p.id;history.snapshot=p.snapshot;history.digest=p.digest;
        history.createdAt=p.createdAt;history.retiredAt=p.changedAt;history.reason=p.reason;
        archives.save(history);
        p.snapshot=next; p.digest=StrategyService.hash(next);
        p.createdAt=Instant.now();p.changedAt=null;p.state="READY";
        p.reason="回退后的新版知识尚未启用，需要新的独立问题验证";
        plans.save(p);
    }
    private void apply(StrategyPlan plan,Plan frozen,Decision decision) {
        if("ACTIVATE".equals(decision.action())){
            require(plan.state.equals("READY"),"状态已改变，不能重复启用");
            require(knowledge.findByBrandIdAndCodeStartingWith(plan.brandId,prefix(plan.id)).isEmpty(),"知识条目编号冲突");
            for(var f:frozen.facts()) {
                var entry=new KnowledgeEntry(plan.brandId,prefix(plan.id)+f.id(),f.title(),f.excerpt());
                entry.keywords=String.join(" ",f.terms())+" "+frozen.vehicle();
                entry.sourceUrl=f.url();
                knowledge.save(entry);
            }
            plan.state="ACTIVE";
        } else if("ROLLBACK".equals(decision.action())){
            require(plan.state.equals("ACTIVE"),"当前没有可撤回的试用版");
            var entries=knowledge.findByBrandIdAndCodeStartingWith(plan.brandId,prefix(plan.id));
            for(var e:entries)require(frozen.facts().stream().anyMatch(f->
                    e.code.equals(prefix(plan.id)+f.id()) && e.excerpt.equals(f.excerpt()) &&
                    Objects.equals(e.sourceUrl,f.url()) && Objects.equals(e.title,f.title()) &&
                    Objects.equals(e.keywords,String.join(" ",f.terms())+" "+frozen.vehicle())),
                    "试用条目已被人工修改，为保留编辑结果，请核对后再撤回");
            knowledge.deleteAll(entries);
            plan.state="ROLLED_BACK";
        } else return;
        plan.changedAt=Instant.now();
        plan.reason=decision.reason();
        plans.save(plan);
    }
    @Transactional
    public void finish(StrategyTrial run,Plan frozen,long revision,Decision decision) {
        var plan=plans.lock(run.brandId,run.planId).orElseThrow();
        if(revision!=plan.revision||!plan.digest.equals(run.digest))
            decision=new Decision("REVIEW","版本在执行中发生改变，不覆盖新状态");
        apply(plan,frozen,decision);
        run.status="完成";run.action=decision.action();run.reason=decision.reason();
        run.finishedAt=Instant.now();trials.save(run);
    }
    @Transactional
    public void rollback(Long brand,Long id,Plan frozen) {
        var plan=plans.lock(brand,id).orElseThrow();
        var decision=new Decision("ROLLBACK","运营人员撤销试用，恢复基线");
        apply(plan,frozen,decision);
        var row=new StrategyTrial();
        row.brandId=brand;row.planId=id;row.mode="MANUAL";row.digest=plan.digest;
        row.status="完成";row.action=decision.action();row.reason=decision.reason();
        row.finishedAt=Instant.now();trials.save(row);
    }
}
