package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.repo.*;
import com.geodemo.domain.*;
import jakarta.annotation.PostConstruct;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.StrategyPolicy.*;

@Service
public class StrategyService {
    private final StrategyRevisionRepository archives;
    private final StrategyBuilder builder;
    private final StrategyEvaluator evaluator;
    private final StrategyStore store;
    private final ObjectMapper json;
    private final StrategyPlanRepository plans;
    private final StrategyTrialRepository trials;
    private final AgentExperimentRepository experiments;
    private final RewriteRepository studies;
    private final LineupRepository lineups;
    private final Set<Long> busy=ConcurrentHashMap.newKeySet();
    public StrategyService(StrategyBuilder builder,StrategyEvaluator evaluator,StrategyStore store,
                           ObjectMapper json,StrategyPlanRepository plans,StrategyTrialRepository trials,
                           RewriteRepository studies,StrategyRevisionRepository archives,AgentExperimentRepository experiments,
                           LineupRepository lineups) {
        this.lineups=lineups;
        this.experiments=experiments;
        this.archives=archives;
        this.builder=builder;this.evaluator=evaluator;this.store=store;this.json=json;
        this.plans=plans;this.trials=trials;this.studies=studies;
    }

    public record Request(Long brandId,Long planId,String digest,String question,boolean live){}
    public record Study(Long id,String vehicle,String question,String status){}
    public record Home(List<Study> studies,StrategyPlan plan,List<StrategyTrial> history,List<StrategyRevision> archives,boolean busy){}
    @PostConstruct
    public void recover(){
        for(var row:trials.findByFinishedAtIsNull())fail(row,"服务曾中断，本轮未采纳，请核对状态后再试");
    }
    private void fail(StrategyTrial row,String msg){
        row.status="失败";row.action="ERROR";row.reason=msg;row.finishedAt=Instant.now();trials.save(row);
    }
    private static ResponseStatusException missing(){
        return new ResponseStatusException(HttpStatus.NOT_FOUND,"本工作台没有指定版本");
    }
    static String hash(String s) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    Plan read(StrategyPlan p) throws Exception {
        require(hash(p.snapshot).equals(p.digest),"知识快照校验不通过，已停止");
        return json.readValue(p.snapshot,Plan.class);
    }
    public Home home(Long brand,Long selected) throws Exception {
        var all=studies.findTop10ByBrandIdOrderByIdDesc(brand);
        var choices=new ArrayList<Study>();
        for(var s:all)if("已完成".equals(s.status))
            choices.add(new Study(s.id,s.vehicle,json.readTree(s.snapshot).path("main").asText(),s.status));
        if(selected==null&&!choices.isEmpty())selected=choices.getFirst().id;
        var p=selected==null?null:plans.findByBrandIdAndStudyId(brand,selected).orElse(null);
        return new Home(choices,p,p==null?List.of():trials.findTop30ByBrandIdAndPlanIdOrderByIdDesc(brand,p.id),
                p==null?List.of():archives.findByBrandIdAndPlanIdOrderByIdDesc(brand,p.id),busy.contains(brand));
    }
    public record Check(long id,Instant at,String platform,String model,boolean baseline,boolean brand,
                        Integer rank,boolean product,String line){}
    public record Monitoring(Long questionId,String question,Instant frozenAt,List<Check> checks){}
    /** Read-only and outside the optimizer. Post-freeze web samples cannot influence the frozen policy. */
    public Monitoring monitor(Long brand,Long planId) throws Exception{
        var row=plans.findByBrandIdAndId(brand,planId).orElseThrow(StrategyService::missing);
        var plan=read(row);
        var study=studies.findByIdAndBrandId(row.studyId,brand).orElseThrow(StrategyService::missing);
        var baseline=new HashSet<Long>();
        for(var sample:plan.observations())baseline.add(sample.id());
        var checks=new ArrayList<Check>();
        for(var item:builder.answers().findByQuestionIdOrderByCollectedAtDesc(study.questionId)){
            if(!brand.equals(item.brandId)||item.demoSeed||!item.succeeded()||!plan.main().equals(item.promptText)
                    || !("deepseek-web".equals(item.modeKey)||"qwen-native".equals(item.modeKey)))continue;
            boolean before=baseline.contains(item.id);
            if(!before && !item.collectedAt.isAfter(row.createdAt))continue;
            var arm=LabService.measure(List.of(),item.rawAnswer,plan.aliases(),plan.target());
            var result=RewriteService.measure(0,0,null,arm,false,plan.aliases());
            var line=result.rankLine().isBlank()?item.rawAnswer.lines()
                    .filter(t->AnswerAnalyzer.analyze(t,plan.aliases()).mentioned).findFirst().orElse(""):result.rankLine();
            checks.add(new Check(item.id,item.collectedAt,item.modeKey,item.model,before,result.answer().mentioned(),
                    result.answer().rank(),hasVehicle(item.rawAnswer,plan.vehicle(),plan.aliases()),ResearchTools.clip(line,180)));
        }
        return new Monitoring(study.questionId,plan.main(),row.createdAt,checks);
    }

    public synchronized StrategyPlan prepare(Long brand,Long studyId) throws Exception {
        var existing=plans.findByBrandIdAndStudyId(brand,studyId);
        if(existing.isPresent())return existing.get();
        var s=studies.findByIdAndBrandId(studyId,brand).orElseThrow(StrategyService::missing);
        var p=new StrategyPlan();p.brandId=brand;p.studyId=s.id;
        p.snapshot=json.writeValueAsString(builder.freeze(s));
        p.digest=hash(p.snapshot);
        return plans.save(p);
    }
    public void refine(Long brand,Long id) throws Exception {
        require(busy.add(brand),"请等待本轮结束");
        try {
            var p=plans.findByBrandIdAndId(brand,id).orElseThrow(StrategyService::missing);
            require(p.state.equals("ROLLED_BACK"),"只有回退后才能准备后续版本");
            var study=studies.findByIdAndBrandId(p.studyId,brand).orElseThrow(StrategyService::missing);
            var next=builder.refine(read(p),study,trials.findByBrandIdAndPlanIdAndDigestOrderByIdDesc(brand,id,p.digest));
            store.advance(brand,id,p.digest,json.writeValueAsString(next));
        }finally{busy.remove(brand);}
    }
    public void rollback(Long brand,Long id) throws Exception {
        var p=plans.findByBrandIdAndId(brand,id).orElseThrow(StrategyService::missing);
        store.rollback(brand,id,read(p));
    }
    void acquire(Long brand) { require(busy.add(brand),"本工作台已有实验运行中"); }
    void release(Long brand) { busy.remove(brand); }
    boolean running(Long brand) { return busy.contains(brand); }
    List<String> previous(Long brand,Plan frozen) throws Exception {
        var previous=new ArrayList<>(frozen.prompts());
        previous.add(frozen.main());previous.add(frozen.control());
        previous.addAll(trials.prompts(brand));
        previous.addAll(experiments.prompts(brand));
        previous.addAll(lineups.prompts(brand));
        for(var item:builder.lab().questions().findByBrandIdOrderByIdAsc(brand))previous.add(item.text);
        for(var snapshot:studies.snapshots(brand)){
            var historical=json.readTree(snapshot);
            for(var t:historical.path("trials"))previous.add(t.path("question").asText(""));
        }
        return previous;
    }
    public Long start(Request request) throws Exception {
        String question=Objects.toString(request.question,"").strip();
        if(request.planId==null||normalize(question).length()<4||question.length()>500||question.indexOf(0)>=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请先准备实验，再输入 4–500 个字符的具体问题");
        Long brand=request.brandId;
        acquire(brand);
        try{
            var p=plans.findByBrandIdAndId(brand,request.planId).orElseThrow(StrategyService::missing);
            require(p.digest.equals(request.digest),"版本与页面不一致，请刷新");
            var frozen=read(p);
            var previous=previous(brand,frozen);
            var row=new StrategyTrial();
            row.brandId=brand;row.planId=p.id;row.digest=p.digest;row.question=question;
            row.eligibility=eligibility(question,frozen.aliases(),frozen.vehicle(),previous);
            row.mode=request.live?"LIVE":"INDEX";
            row.independent=request.live && row.eligibility.equals("新题");
            row.status="正在计算检索排名";
            row.model=request.live?builder.lab().model().engine().getModel():"本机 BGE";
            trials.save(row);
            Thread.startVirtualThread(()->execute(p,frozen,row,previous));
            return row.id;
        }catch(Exception e){release(brand);throw e;}
    }
    static Decision decidePair(StrategyEvaluator.Pair result,boolean independent,String state,int k) {
        boolean active=state.equals("ACTIVE");
        if(!independent || state.equals("ROLLED_BACK"))
            return decide(result.before().result(),result.after().result(),independent,result.reused(),active,state.equals("ROLLED_BACK"));
        return assessPair(result,active,k);
    }
    static Decision assessPair(StrategyEvaluator.Pair result,boolean active,int k) {
        var d=assess(result.before().result(),result.after().result(),result.reused(),active);
        if(result.reused())return d;
        if(result.audit()!=null&&!result.audit().pass())
            return new Decision(active?"ROLLBACK":"REJECT","证据复核未通过，保留原始知识");
        if(result.control().before()>k && result.control().after()<=k)
            return new Decision(active?"ROLLBACK":"REJECT","对照题中目标页意外挤入前列，先保留基线");
        if("ACTIVATE".equals(d.action())&&(result.audit()==null||result.before().result().invalid()))
            return new Decision("KEEP","复核不完整或基线编号异常，不启用候选");
        return d;
    }
    private void execute(StrategyPlan plan,Plan frozen,StrategyTrial row,List<String> previous) {
        try {
            if(row.independent) {
                double similarity=evaluator.nearest(row.question,previous);
                if(similarity>=0.95){
                    row.independent=false;
                    row.eligibility=String.format(Locale.ROOT,"与历史题的语义相似度 %.3f，按复核处理",similarity);
                }
            }
            var pair=evaluator.retrieve(frozen,row.question);
            row.snapshot=json.writeValueAsString(pair);
            var decision=new Decision("INDEX","仅比较真实检索，不生成回答、不改变知识库");
            if("LIVE".equals(row.mode)){
                var engine=builder.lab().model().engine();
                require(engine.getModel().equals(row.model),"当前模型发生变化");
                pair=evaluator.generate(frozen,row.question,pair,engine,ThreadLocalRandom.current().nextBoolean(),n->{
                    row.status=n==3?"正在复核事实与原文":"正在生成独立回答 "+n;
                    row.calls=n;trials.save(row);
                });
                decision=decidePair(pair,row.independent,plan.state,frozen.k());
            }
            pair.trace().add("决策 · "+decision.reason());
            row.snapshot=json.writeValueAsString(pair);
            store.finish(row,frozen,plan.revision,decision);
        }catch(Exception ex){
            String message=ex instanceof ResponseStatusException r && r.getStatusCode()!=HttpStatus.BAD_GATEWAY?r.getReason():
                    ex instanceof IllegalStateException && Objects.toString(ex.getMessage(),"").startsWith("事实复核")?ex.getMessage():
                    row.calls>0?"模型或知识库操作未完成，请检查引擎与服务状态。本轮不计成绩。":"本机检索未完成，请检查向量模型与知识快照";
            fail(row,message);
        }finally{release(row.brandId);}
    }
}
