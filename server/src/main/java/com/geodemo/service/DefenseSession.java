package com.geodemo.service;

import com.geodemo.repo.StrategyPlanRepository;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static com.geodemo.service.LocalIndex.*;
import static com.geodemo.service.StrategyBuilder.*;

/** Read a verified learning snapshot. The guard exercise never mutates the live index or learning history. */
@Service
public record DefenseSession(StrategyService strategy, StrategyPlanRepository plans, AgentSignals signals,
                             LocalIndex index) {
    public record Brief(String digest, String main, String control, int version, List<String> gaps,
                        List<Choice> choices, AgentSignals.Analysis analysis, List<Long> observations) {}
    public record Window(int position, List<String> keys, String targetTitle) {}
    public record Check(Long planId, String digest, String vehicle, String question, int version, int k,
                        Window before, Window candidate, Window verified, boolean rolledBack,
                        boolean originalRestored, Instant checkedAt) {}

    private Plan snapshot(AutonomousExperiment.Freeze key) throws Exception {
        require(key.planId()!=null,"请选择资料版本");
        var row=plans.findByBrandIdAndId(key.brandId(),key.planId()).orElseThrow(()->
                new ResponseStatusException(HttpStatus.NOT_FOUND,"本工作台没有指定资料"));
        require(row.digest.equals(key.digest()),"知识版本已变化，请刷新后再试");
        return strategy.read(row);
    }

    public Brief analyze(AutonomousExperiment.Freeze key) throws Exception {
        var p=snapshot(key);
        var analysis=signals.inspect(key.brandId(),p,p.main());
        require(analysis.observations()==p.observations().size(),"原始监测记录不完整，请重新核对快照");
        return new Brief(key.digest(),p.main(),p.control(),p.version(),p.gaps(),p.choices(),analysis,
                p.observations().stream().map(Observation::id).toList());
    }

    private Window inspect(Plan p, List<Passage> copy) {
        var results=index.search(p.control(),copy);
        var item=results.stream().filter(h->h.passage().key().equals(p.target())).findFirst().orElseThrow();
        return new Window(results.indexOf(item)+1, results.stream().limit(p.k()).map(h->h.passage().key()).toList(),
                item.passage().title());
    }

    public Check safeguard(AutonomousExperiment.Freeze key) throws Exception {
        strategy.acquire(key.brandId());
        try {
            var p=snapshot(key);
            require(p.control()!=null && !p.control().isBlank() && !p.main().equals(p.control()),"缺少独立的对照问题");
            require(!p.baseline().isEmpty() && !p.candidate().isEmpty() && p.k()>0 &&
                    p.corpus().stream().noneMatch(s->p.target().equals(s.key())) &&
                    List.of(p.baseline(),p.candidate()).stream().flatMap(List::stream).allMatch(s->p.target().equals(s.key())),
                    "待测文档编号有冲突，已取消试用");
            var copy=new ArrayList<>(p.corpus());
            copy.addAll(p.baseline());
            var original=List.copyOf(copy);
            var before=inspect(p,copy);
            // Only the target document changes. The production search deduplicates by document key.
            copy.removeIf(s->p.target().equals(s.key()));
            copy.addAll(p.candidate());
            var trial=inspect(p,copy);
            boolean rollback=OptimizationTools.intrudes(before.position(),trial.position(),p.k());
            if(rollback) {
                copy.clear();
                copy.addAll(original);
            }
            // Query the actual working set again, independently of the first two observations.
            var verified=inspect(p,copy);
            boolean restored=copy.equals(original) && before.equals(verified);
            require(rollback ? restored : trial.equals(verified),"复查时资料或检索结果不一致，已丢弃实验副本");
            return new Check(key.planId(),key.digest(),p.vehicle(),p.control(),p.version(),p.k(),
                    before,trial,verified,rollback,restored,Instant.now());
        } finally {
            strategy.release(key.brandId());
        }
    }
}
