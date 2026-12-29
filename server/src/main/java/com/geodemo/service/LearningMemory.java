package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.AgentExperiment;
import com.geodemo.repo.AgentExperimentRepository;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.geodemo.service.OptimizationPlanner.Tool;
import static com.geodemo.service.StrategyEvaluator.*;
import static com.geodemo.service.StrategyBuilder.require;

/** Recompute a deterministic policy from immutable, completed holdouts, scoped to one workspace and corpus. */
@Service
public record LearningMemory(AgentExperimentRepository experiments,ObjectMapper json) {
    public record Feedback(long id,List<Tool> tools,String action,double reward,String layout) {
        Feedback(long id,List<Tool> tools,String action,double reward){this(id,tools,action,reward,EvidenceIndex.SINGLE);}
    }
    public record Weight(Tool tool,int uses,double weight) {}
    public record Round(int roundNo,long parentId,long id,String question,List<Tool> tools,String model,
                        boolean before,boolean after,Integer beforeRank,Integer afterRank,String action,
                        boolean supportedBefore,boolean supportedAfter,boolean brandBefore,boolean brandAfter,
                        Integer brandRankBefore,Integer brandRankAfter,boolean retained,String layout,
                        int beforePosition,int afterPosition,boolean retired) {}
    public record Series(String digest,Long readyId,List<Round> rounds) {}
    public record Diagnosis(int window,int misses,int uncited,int failedAudit) {
        boolean needsContext(){return misses>=2 || uncited>=2 || failedAudit>0;}
    }
    public record History(Series series,List<Feedback> history,List<String> probes,int dropouts,Diagnosis diagnosis) {}
    enum Outcome { MISS, UNCITED, AUDIT, OTHER }
    static Outcome outcome(Pair pair,int k) {
        if(pair.after().position()>k)return Outcome.MISS;
        if(pair.audit()!=null && !pair.audit().pass())return Outcome.AUDIT;
        if(!pair.reused() && !pair.after().result().supported())return Outcome.UNCITED;
        return Outcome.OTHER;
    }
    static Diagnosis diagnose(List<Outcome> all){
        var window=all.subList(Math.max(0,all.size()-12),all.size());
        return new Diagnosis(window.size(),Collections.frequency(window,Outcome.MISS),
                Collections.frequency(window,Outcome.UNCITED),Collections.frequency(window,Outcome.AUDIT));
    }
    record BrandReading(boolean mentioned,Integer rank) {}

    // The arm already carries the brand reading under the frozen workspace aliases.
    static BrandReading brand(Side side) {
        var arm=side.answer();
        return new BrandReading(arm.mentioned(),arm.rank());
    }
    static double rr(Integer rank){return rank==null||rank<=0?0:1d/rank;}
    static double reward(String action,Pair pair) {
        if("REVERT".equals(action))return -1;
        if(pair.reused())return 0;
        var a=pair.before().result();var b=pair.after().result();
        if(!"ACCEPT".equals(action)||pair.audit()==null||!pair.audit().pass())
            return a.vehicle()&&!b.vehicle()?-0.5:0;
        return Math.min(1,0.4+(!a.vehicle()&&b.vehicle()?0.3:0)+0.3*Math.max(0,rr(b.rank())-rr(a.rank())));
    }
    // A neutral prior of two observations limits the influence of a single successful question.
    static double estimate(List<Feedback> records) {
        return 0.5+records.stream().mapToDouble(Feedback::reward).sum()/(2*(2+records.size()));
    }
    static List<Weight> weights(List<Feedback> records) {
        return Arrays.stream(Tool.values()).map(tool->{
            var subset=records.stream().filter(r->r.tools().contains(tool)).toList();
            return new Weight(tool,subset.size(),estimate(subset));
        }).toList();
    }
    static List<Tool> tools(AutonomousExperiment.Report r){
        return r.policy==null?List.of(r.draft.tool()):r.policy.tools();
    }
    static boolean eligible(AgentExperiment row,Long brand,String digest){
        return brand.equals(row.brandId)&&digest.equals(row.digest)&&row.live&&row.independent&&row.parentId!=null
                &&row.finishedAt!=null&&"完成".equals(row.status)&&row.action!=null&&Set.of("ACCEPT","REVERT","KEEP").contains(row.action);
    }
    History read(Long brand,String digest,Set<String> retired) throws Exception {
        var history=new ArrayList<Feedback>();
        var outcomes=new ArrayList<Outcome>();
        var rounds=new ArrayList<Round>();
        var probes=new LinkedHashSet<String>();
        Long ready=null;
        String waitingHash=null;
        int dropouts=0;
        for(var row:experiments.feedback(brand,digest)){
            if(row.learning&&row.parentId==null&&"FROZEN".equals(row.action)&&"WAITING".equals(row.stageState)){
                ready=row.id;waitingHash=row.draftHash;continue;
            }
            if(!eligible(row,brand,digest))continue;
            var r=json.readValue(row.snapshot,AutonomousExperiment.Report.class);
            require(row.digest.equals(r.source.digest())&&r.draft!=null&&r.result!=null,"历史验证记录不完整，已停止学习");
            var tools=tools(r);
            if(r.result.before().position()<=r.source.k()&&r.result.after().position()>r.source.k())dropouts++;
            String layout=r.policy==null || r.policy.layout()==null ? EvidenceIndex.SINGLE : r.policy.layout();
            history.add(new Feedback(row.id,tools,row.action,reward(row.action,r.result),layout));
            outcomes.add(outcome(r.result,r.source.k()));
            probes.add(row.question);
            if(!row.learning)continue;
            var a=r.result.before().result();var b=r.result.after().result();
            var x=brand(r.result.before());var y=brand(r.result.after());
            rounds.add(new Round(row.roundNo,row.parentId,row.id,row.question,tools,row.model,a.vehicle(),b.vehicle(),
                    a.rank(),b.rank(),row.action,a.supported(),b.supported(),x.mentioned,y.mentioned,x.rank,y.rank,
                    r.draft.passages().containsAll(r.original),layout,r.result.before().position(),r.result.after().position(),
                    row.draftHash!=null && retired.contains(row.draftHash)));
        }
        if(ready!=null&&retired.contains(waitingHash))ready=null;
        return new History(new Series(digest,ready,List.copyOf(rounds)),List.copyOf(history),
                probes.stream().skip(Math.max(0,probes.size()-12)).toList(),dropouts,diagnose(outcomes));
    }
}
