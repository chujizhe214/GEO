package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.*;
import com.geodemo.repo.*;
import jakarta.annotation.PostConstruct;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.StrategyPolicy.*;
import static com.geodemo.service.OptimizationTools.*;

/** Sandbox for question-specific edits. Never modifies the independent lab or the published article. */
@Service
public record AutonomousExperiment(StrategyService strategy,StrategyEvaluator evaluator,AgentSignals signals,
                                   OptimizationPlanner planner,StrategyMixer mixer,LearningMemory memory,StrategyPlanRepository plans,
                                   AgentExperimentRepository experiments,ObjectMapper json,SourceRecovery recovery) {
    public record Request(Long brandId,Long planId,String digest,String question,boolean live,Long parentId){}
    public record Freeze(Long brandId,Long planId,String digest){}
    public record Source(Long id,Long study,String digest,String vehicle,int k,int corpus,int facts,int observations){}
    public record Home(List<Source> plans,List<AgentExperimentRepository.Summary> history,boolean busy,Map<String,Long> retired,
                       List<LearningMemory.Series> learning){}
    public record Event(int step,String message,Instant at){}
    public static class Report {
        public Source source;
        public String control,why,instruction;
        public List<LocalIndex.Passage> original;
        public AgentSignals.Analysis analysis;
        public OptimizationPlanner.Intent intent;
        public List<Option> options;
        public StrategyMixer.Policy policy;
        public Draft draft;
        public StrategyEvaluator.Pair result;
        public Double similarity;
        public List<Event> events=new ArrayList<>();
    }

    @PostConstruct
    public void recover(){
        for(var row:experiments.findByFinishedAtIsNull())fail(row,"服务曾中断，保留已完成步骤，不计入独立验证。");
    }
    private Source source(StrategyPlan plan,Plan p){
        return new Source(plan.id,plan.studyId,plan.digest,p.vehicle(),p.k(),p.corpus().size(),p.facts().size(),p.observations().size());
    }
    public Home home(Long brand) throws Exception {
        var sources=new ArrayList<Source>();
        for(var plan:plans.findByBrandIdOrderByIdDesc(brand))sources.add(source(plan,strategy.read(plan)));
        var learning=new ArrayList<LearningMemory.Series>();
        var rejected=retired(brand);
        for(var s:sources)learning.add(memory.read(brand,s.digest(),rejected.keySet()).series());
        return new Home(sources,experiments.findTop60ByBrandIdOrderByIdDesc(brand),strategy.running(brand),rejected,learning);
    }
    // A draft fingerprint includes the source snapshot. A new run ID cannot resurrect a failed edit.
    private Map<String,Long> retired(Long brand) {
        var veto=new HashMap<String,Long>();
        for(var r:experiments.findByBrandIdAndActionOrderByIdDesc(brand,"REVERT"))
            if(r.getDraftHash()!=null)veto.putIfAbsent(r.getDraftHash(),r.getId());
        return veto;
    }
    public AgentExperiment get(Long brand,Long id){
        return experiments.findByBrandIdAndId(brand,id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"未找到实验记录"));
    }
    private String hash(AgentExperiment row,Draft draft) {
        try{return StrategyService.hash(row.digest+"\n"+json.writeValueAsString(draft));}
        catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
    }
    private void step(AgentExperiment row,Report report,int step,String message){
        row.status=message;row.step=step;
        report.events.add(new Event(step,message,Instant.now()));
        try{row.snapshot=json.writeValueAsString(report);}
        catch(Exception e){throw new IllegalStateException(e);}
        experiments.save(row);
    }
    private void fail(AgentExperiment row,String reason){
        row.action="ERROR";row.status="未完成";row.reason=reason;
        row.finishedAt=Instant.now();experiments.save(row);
    }
    private Report report(StrategyPlan plan,Plan p){
        var report=new Report();
        report.source=source(plan,p);report.original=p.baseline();report.control=p.control();
        report.instruction=p.instruction();
        return report;
    }
    public Long freeze(Freeze request)throws Exception {
        Long brand=request.brandId();
        require(request.planId()!=null,"请选择资料版本");
        strategy.acquire(brand);
        try{
            var plan=plans.findByBrandIdAndId(brand,request.planId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"本工作台没有指定资料"));
            require(plan.digest.equals(request.digest()),"知识版本已变化，请刷新后再试");
            var p=strategy.read(plan);
            var history=memory.read(brand,plan.digest,retired(brand).keySet());
            if(history.series().readyId()!=null){
                strategy.release(brand);
                return history.series().readyId();
            }
            var row=new AgentExperiment();
            row.learning=true;row.roundNo=history.series().rounds().size()+1;
            row.brandId=brand;row.planId=plan.id;row.digest=plan.digest;row.model="本机 BGE";
            row.question="第 "+row.roundNo+" 轮 · 根据历史反馈冻结方案";
            var r=report(plan,p);
            step(row,r,1,"读取同版本的 "+history.history().size()+" 条独立盲测反馈");
            Thread.startVirtualThread(()->prepare(row,p,r,history));
            return row.id;
        }catch(Exception e){strategy.release(brand);throw e;}
    }
    private void prepare(AgentExperiment row,Plan p,Report r,LearningMemory.History history){
        try{
            var analysis=signals.inspect(row.brandId,p,p.main());
            step(row,r,2,"重算单项和组合权重，按历史题对比检索与对照题表现");
            var veto=retired(row.brandId);
            var extra=recovery.lookup(row.brandId,p,analysis,history);
            if(extra.note()!=null)step(row,r,2,extra.note());
            var chosen=mixer.select(p,analysis,history,null,null,signals.category(row.brandId,p),d->veto.get(hash(row,d)),extra);
            r.policy=chosen.policy();r.draft=chosen.draft();r.why=r.policy.reason();
            if(r.draft==null){finish(row,r,new Decision("HOLD",r.why));return;}
            row.draftHash=hash(row,r.draft);
            step(row,r,3,r.why);
            finish(row,r,new Decision("FROZEN","已冻结第 "+row.roundNo+" 轮方案，请输入独立新题。"));
        }catch(Exception ex){
            fail(row,ex instanceof ResponseStatusException e?e.getReason():"冻结失败，请核对向量服务和历史记录。");
        }finally{strategy.release(row.brandId);}
    }
    public Long start(Request request) throws Exception {
        Long brand=request.brandId;
        String question=Objects.toString(request.question,"").strip();
        if(request.planId==null||normalize(question).length()<4||question.length()>500||question.indexOf(0)>=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请先选择资料并输入 4–500 个字符的具体问题");
        strategy.acquire(brand);
        try{
            var plan=plans.findByBrandIdAndId(brand,request.planId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"本工作台没有指定资料"));
            require(plan.digest.equals(request.digest),"知识版本已变化，请刷新后再试");
            var frozen=strategy.read(plan);
            var row=new AgentExperiment();
            row.brandId=brand;row.planId=plan.id;row.question=question;row.digest=plan.digest;
            row.live=request.live;row.parentId=request.parentId;
            var report=report(plan,frozen);
            var previous=new ArrayList<String>();
            if(request.parentId!=null){
                var parent=get(brand,request.parentId);
                require(!parent.learning||"WAITING".equals(parent.stageState),"本轮已经完成，请先根据反馈冻结下一轮。");
                require(row.live&&parent.parentId==null&&parent.finishedAt!=null&&plan.id.equals(parent.planId)
                        &&plan.digest.equals(parent.digest)&&("WAITING".equals(parent.stageState)||"ACCEPTED".equals(parent.stageState)),
                        "请选择本版本尚未撤回的冻结草案，并使用真实模型验证");
                var prior=json.readValue(parent.snapshot,Report.class);
                require(prior.draft!=null&&hash(parent,prior.draft).equals(parent.draftHash),"草案校验失败，不能做独立验证");
                var rejected=retired(brand).get(parent.draftHash);
                require(rejected==null,"相同草案已在实验 #"+rejected+" 被撤回，请重新探索其他方案");
                row.learning=parent.learning;row.roundNo=parent.roundNo;
                report.draft=prior.draft;report.policy=prior.policy;row.draftHash=parent.draftHash;
                previous.addAll(strategy.previous(brand,frozen));
                var verdict=eligibility(question,frozen.aliases(),frozen.vehicle(),previous);
                require("新题".equals(verdict),verdict+"。请另出一道不含目标品牌和产品的新题。");
            }
            row.model=row.live?planner.model().engine().getModel():"本机 BGE";
            step(row,report,1,row.parentId==null?"核对原稿、官网摘录与历史回答":"核对草案指纹并检查新题相似度");
            Thread.startVirtualThread(()->execute(row,frozen,report,previous));
            return row.id;
        }catch(Exception e){strategy.release(brand);throw e;}
    }
    private void execute(AgentExperiment row,Plan p,Report r,List<String> previous) {
        try {
            var engine=row.live?planner.model().engine():null;
            require(!row.live||engine.getModel().equals(row.model),"模型已切换，请重新运行");
            if(row.parentId==null){
                r.analysis=signals.inspect(row.brandId,p,row.question);
                if(row.live)row.calls++;
                step(row,r,2,row.live?"模型分析需求、筛选原文并选择策略":"按命中词项选择策略和证据");
                if(row.live){
                    try{r.intent=planner.plan(engine,row.question,p,r.analysis,null);}
                    catch(OptimizationPlanner.InvalidPlan ex){
                        row.calls++;
                        step(row,r,2,ex.getMessage()+"。重新规划一次");
                        r.intent=planner.plan(engine,row.question,p,r.analysis,ex.getMessage());
                    }
                }else r.intent=OptimizationPlanner.local(row.question,p,r.analysis);
                step(row,r,3,"读取盲测反馈，比较单策略和组合方案");
                var veto=retired(row.brandId);
                var chosen=mixer.select(p,r.analysis,memory.read(row.brandId,row.digest,veto.keySet()),r.intent,row.question,"",d->veto.get(hash(row,d)));
                r.policy=chosen.policy();r.options=chosen.options();r.why=r.policy.reason();r.draft=chosen.draft();r.result=chosen.pair();
                if(r.draft==null){
                    finish(row,r,new Decision("HOLD",r.why));return;
                }
                row.draftHash=hash(row,r.draft);
                step(row,r,4,"冻结「"+StrategyMixer.names(r.policy.tools())+"」草案。"+r.why);
            }else{
                r.similarity=evaluator.nearest(row.question,previous);
                if(r.similarity>=0.95){
                    finish(row,r,new Decision("REVIEW","语义相似度达到 0.95，不能作为独立新题。未调用回答模型。"));return;
                }
                row.independent=true;
                step(row,r,2,"通过新题检查，复用 #"+row.parentId+" 的策略与原文");
                step(row,r,3,"保持草案、模型指令、检索数量不变，计算两组排名");
                r.result=evaluator.retrieve(variant(p,r.draft),row.question);
                step(row,r,4,"已完成检索，未用本题重新选策略或修改草案");
            }
            if(!row.live){
                finish(row,r,new Decision("INDEX","仅比较本机 BGE 检索。已冻结草案，尚未生成模型回答。"));return;
            }
            int initial=row.calls;
            // The reviewer may only rely on facts visible in the actually retrieved target passage.
            var auditFacts=visibleFacts(p,r.draft,r.result.after().hits());
            var scoped=new Draft(r.draft.tool(),r.draft.title(),r.draft.explanation(),auditFacts,r.draft.passages());
            r.result=evaluator.generate(variant(p,scoped),row.question,r.result,engine,ThreadLocalRandom.current().nextBoolean(),n->{
                row.calls=initial+n;
                step(row,r,4,n==3?"复核产品结论与实际入选的原文":r.result.reused()?"资料相同，仅请求一次回答":"同一模型独立回答 · 第 "+n+" 组");
            },partial->r.result=partial);
            finish(row,r,judge(r.result,row.independent,p.k()));
        }catch(Exception ex){
            String msg=ex instanceof ResponseStatusException err && err.getStatusCode()!=HttpStatus.BAD_GATEWAY ? err.getReason():
                    ex instanceof OptimizationPlanner.InvalidPlan?"再次规划未通过校验。"+ex.getMessage()+"。已停止实验。":
                    ex instanceof IllegalStateException && Objects.toString(ex.getMessage(),"").startsWith("事实复核")?ex.getMessage():
                    row.calls>0?"模型调用或复核未完成，已保留此前结果。请检查引擎连接，也可选择仅本机检索。":"本机分析未完成，请检查知识快照与向量服务。";
            fail(row,msg);
        }finally{strategy.release(row.brandId);}
    }
    // Retrieval metadata (a category prefix, for example) can change the title. Only verbatim
    // reviewed content, its document ID, origin, kind and membership in this draft carry the
    // rewrite's original citations. Other passages must contain their actual supporting quotes.
    static List<Fact> visibleFacts(Plan p,Draft draft,List<LocalIndex.Hit> hits) {
        var visible=hits.stream().map(LocalIndex.Hit::passage)
                .filter(v->v.key().equals(p.target()) && draft.passages().contains(v)).toList();
        boolean reviewed=p.target().startsWith("K") && visible.stream().anyMatch(v->
                "LOCAL".equals(v.kind()) && p.candidate().stream().anyMatch(d->
                    d.key().equals(v.key()) && d.kind().equals(v.kind()) &&
                    Objects.equals(d.url(),v.url()) && d.text().equals(v.text())));
        if(reviewed)return p.facts();
        return draft.facts().stream().filter(f->visible.stream().anyMatch(v->v.text().contains(f.excerpt()))).toList();
    }
    static Decision judge(StrategyEvaluator.Pair pair,boolean blind,int k){
        if(!guard(pair,k).isEmpty())
            return new Decision("REVERT",guard(pair,k)+"。已撤回实验草案。");
        var d=StrategyService.assessPair(pair,false,k);
        if(d.action().equals("REJECT"))return new Decision("REVERT",d.reason()+"。已撤回实验草案。");
        if(d.action().equals("ACTIVATE")){
            var a=pair.before().result();var b=pair.after().result();
            String gain=!a.vehicle()?"新增带出处的产品提及":!a.supported()?"新增产品与引用同段的证据":"回答中的编号位次改善";
            return blind ? new Decision("ACCEPT","独立新题"+gain+"，保留本机实验草案。")
                    :new Decision("PENDING","同题"+gain+"，已冻结草案。请另出新题验证。");
        }
        return new Decision("KEEP",d.reason()+"。本轮未确认新增收益。");
    }
    private void finish(AgentExperiment row,Report report,Decision decision)throws Exception {
        row.action=decision.action();row.reason=decision.reason();
        row.status="完成";row.step=5;row.finishedAt=Instant.now();
        report.events.add(new Event(5,row.reason,row.finishedAt));
        row.snapshot=json.writeValueAsString(report);
        if(row.parentId==null){
            if(report.draft!=null)row.stageState=row.action.equals("REVERT")?"REVERTED":"WAITING";
            experiments.save(row);
        }else{
            var parent=get(row.brandId,row.parentId);
            if("REVERT".equals(row.action))parent.stageState="REVERTED";
            if("ACCEPT".equals(row.action))parent.stageState="ACCEPTED";
            if(parent.learning&&"KEEP".equals(row.action))parent.stageState="OBSERVED";
            experiments.saveAll(List.of(parent,row));
        }
    }
}
