package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.LineupRecord;
import com.geodemo.repo.*;
import com.geodemo.config.EngineProperties.Engine;
import jakarta.annotation.PostConstruct;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static com.geodemo.service.LineupRouter.*;
import static com.geodemo.service.StrategyBuilder.*;
import static com.geodemo.service.StrategyEvaluator.*;
import static com.geodemo.service.OptimizationTools.*;

/** Question-time model routing. The experiment cannot change public content, a plan, or its reference draft. */
@Service
public record LineupExperiment(StrategyService strategy,StrategyEvaluator evaluator,AutonomousExperiment agent,
                               LineupCatalog catalog,LineupRouter router,StrategyPlanRepository plans,
                               LineupRepository records,ObjectMapper json,ReviewAgent review,RequirementAgent requirements,DialogueAgent dialogue) {
    public record Key(Long brandId,Long planId,String digest,Long referenceId) {}
    public record Question(Long brandId,Long shelfId,String stamp,String question) {}
    public record Reply(Long brandId,String token,String text,boolean skip) {}
    private record Context(Shelf shelf,Plan plan,Draft reference,Engine engine){}
    public record Home(List<LineupRepository.Summary> history,boolean busy) {}
    public record Arm(String product,int control,Side side,Audit audit,List<Fact> facts,boolean verified,String note,String reuse) {}
    public record Event(Instant time,String message){}
    public static class Log {
        public Double similarity;
        public Route route;
        public String initialChoice;
        public String routeHash;
        public List<String> order=new ArrayList<>();
        public Map<String,Arm> arms=new LinkedHashMap<>();
        public String selectionEffect;
        public ReviewAgent.Trace review;
        public RequirementAgent.Trace requirements;
        public DialogueAgent.Trace dialogue;
        public DecisionAgent.Trace decision;
        public String reserveCode="";
        public String decisionHash;
        public List<Event> events=new ArrayList<>();
    }
    private record Input(String role,Plan plan,Pair pair) {}
    @PostConstruct
    public void recover(){
        for(var row:records.findAllByFinishedAtIsNull())if(!"ASK".equals(row.action))fail(row,"服务曾中断，未计入完成的测试。");
    }
    public Home home(Long brand,Long plan,String digest){
        return new Home(records.findByBrandIdAndPlanIdAndDigestOrderByIdDesc(brand,plan,digest),strategy.running(brand));
    }
    public LineupRecord get(Long brand,Long id){
        return records.findByBrandIdAndId(brand,id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"当前工作台无此选型记录"));
    }
    private Plan plan(Long brand,Long id,String digest)throws Exception{
        require(id!=null,"请选择资料版本");
        var record=plans.findByBrandIdAndId(brand,id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"当前工作台无此资料版本"));
        require(record.digest.equals(digest),"资料已更新，请重新准备选型目录");
        return strategy.read(record);
    }
    private String encode(Object value){
        try{return json.writeValueAsString(value);}
        catch(Exception e){throw new IllegalStateException("选型记录序列化失败",e);}
    }
    private Draft reference(LineupRecord row,String expected) throws Exception{
        require(row.referenceId!=null,"请先在单型号答辩中冻结一版对照稿");
        var old=agent.get(row.brandId,row.referenceId);
        require(old.planId.equals(row.planId) && old.digest.equals(row.digest) && old.parentId==null
                && old.learning && "FROZEN".equals(old.action) && old.finishedAt!=null && !"REVERTED".equals(old.stageState),
                "单型号对照稿已失效，请重新冻结");
        var draft=json.readValue(old.snapshot,AutonomousExperiment.Report.class).draft;
        String hash=StrategyService.hash(row.digest+"\n"+encode(draft));
        require(hash.equals(old.draftHash) && (expected==null||expected.equals(hash))
                && !agent.home(row.brandId).retired().containsKey(hash),"单型号对照稿已撤回或指纹不一致");
        return draft;
    }
    private void progress(LineupRecord row,Log log,int step,String message){
        row.step=step;row.status=message;
        if(log!=null){
            log.events.add(new Event(Instant.now(),message));
            row.payload=encode(log);
        }
        records.save(row);
    }
    private void finish(LineupRecord row,Log log,String action,String reason){
        row.action=action;row.reason=reason;row.finishedAt=Instant.now();
        progress(row,log,5,"完成");
    }
    private void fail(LineupRecord row,String reason){
        row.status="未完成";row.action="ERROR";row.reason=reason;
        row.finishedAt=Instant.now();records.save(row);
    }
    public Long freeze(Key k)throws Exception{return freeze(k,false);}
    public Long freeze(Key k,boolean supplement)throws Exception{return freeze(k,supplement,false);}
    public Long freeze(Key k,boolean supplement,boolean split)throws Exception{return freeze(k,supplement,split,false);}
    public Long freeze(Key k,boolean supplement,boolean split,boolean interview)throws Exception{
        strategy.acquire(k.brandId);
        try{
            var p=plan(k.brandId,k.planId,k.digest);
            var row=new LineupRecord();
            row.brandId=k.brandId;row.planId=k.planId;row.digest=k.digest;row.referenceId=k.referenceId;
            var draft=reference(row,null);
            String hash=StrategyService.hash(row.digest+"\n"+encode(draft));
            row.model=router.model().engine().getModel();
            progress(row,null,1,"读取工作台公开目录");
            Thread.startVirtualThread(()->{
                try{
                    var brand=evaluator.lab().brands().findById(k.brandId).orElseThrow();
                    String category=AgentSignals.category(brand.industry,p.main());
                    var grouped=catalog.collect(brand,p,category,message->progress(row,null,2,message));
                    var library=supplement?review.sources().prepare(brand.name,category,p,grouped.items(),grouped.parameters(),
                            message->progress(row,null,2,message)):null;
                    var shelf=new Shelf(RULES,brand.name,category,row.model,grouped.items(),grouped.skipped(),
                            k.digest,k.referenceId,hash,PLANNER,p.instruction(),p.k(),CHECK,library,split?RequirementAgent.POLICY:null,
                            interview?BranchReview.RULES:null);
                    row.payload=encode(shelf);
                    row.stamp=StrategyService.hash(row.payload);
                    finish(row,null,"SEALED","已核验并锁定 "+shelf.products().size()+" 款产品，可以接收新问题。");
                }catch(Exception e){
                    fail(row,e instanceof ResponseStatusException err?err.getReason():"未能核实官网目录或本机索引，请检查网络和产品资料。原目录仍可用。");
                }finally{strategy.release(k.brandId);}
            });
            return row.id;
        }catch(Exception ex){strategy.release(k.brandId);throw ex;}
    }
    private Context validate(LineupRecord parent,String stamp)throws Exception{
            require("SEALED".equals(parent.action) && parent.stamp.equals(stamp) && parent.stamp.equals(StrategyService.hash(parent.payload)),
                    "目录未准备好或指纹已变化");
            var shelf=json.readValue(parent.payload,Shelf.class);
            var p=plan(parent.brandId,parent.planId,parent.digest);
            require(shelf.version().equals(RULES) && shelf.digest().equals(parent.digest) && shelf.instruction().equals(p.instruction())
                    && shelf.referenceId()==parent.referenceId && shelf.k()==p.k() && PLANNER.equals(shelf.planner())
                    && CHECK.equals(shelf.checkRules()),"规则已更新，请重新冻结");
            var reference=reference(parent,shelf.referenceHash());
            if(shelf.dialogueRules()!=null)require(shelf.requirementRules()!=null&&(DialogueAgent.RULES.equals(shelf.dialogueRules())
                    ||DecisionRecovery.guarded(shelf.dialogueRules())),
                    "追问规则已变化，请重新冻结");
            if(shelf.requirementRules()!=null)require(shelf.research()!=null && RequirementAgent.POLICY.equals(shelf.requirementRules()),
                    "需求拆解规则已变化，请重新冻结");
            if(shelf.research()!=null)require(ReviewSources.POLICY.equals(shelf.research().policy())&&
                    (ReviewAgent.RULES+"\n"+ReviewAgent.CHECK_PAIRS).equals(shelf.research().rules()),"多源规则已变化，请重新冻结");
            var engine=router.model().engine();
            require(shelf.engine().equals(engine.getModel()),"回答模型已变化，请重新冻结");
            return new Context(shelf,p,reference,engine);
    }
    public Long start(Question q)throws Exception{
        String question=Objects.toString(q.question,"").strip();
        require(q.shelfId!=null && StrategyPolicy.normalize(question).length()>=4 && question.length()<=500 && !question.contains("\0"),
                "请在已冻结的目录下输入 4–500 字的独立新题");
        strategy.acquire(q.brandId);
        try{
            var parent=get(q.brandId,q.shelfId);
            var ctx=validate(parent,q.stamp);
            var shelf=ctx.shelf();var p=ctx.plan();var engine=ctx.engine();
            var prior=strategy.previous(q.brandId,p);
            var verdict=StrategyPolicy.eligibility(question,p.aliases(),p.vehicle(),prior);
            require("新题".equals(verdict),verdict+"，请换一道独立新题");
            require(shelf.products().stream().noneMatch(x->StrategyPolicy.hasVehicle(question,x.name(),p.aliases())),
                    "题目含目录型号，请换一道不带品牌和型号的新题");
            var row=new LineupRecord();
            row.brandId=q.brandId;row.shelfId=q.shelfId;row.referenceId=parent.referenceId;row.digest=parent.digest;
            row.stamp=parent.stamp;row.planId=parent.planId;row.question=question;row.model=engine.getModel();
            var log=new Log();
            progress(row,log,1,"核对题目独立性与目录指纹");
            Thread.startVirtualThread(()->execute(row,shelf,p,ctx.reference(),prior,log,engine));
            return row.id;
        }catch(Exception e){strategy.release(q.brandId);throw e;}
    }

    public Long resume(Long id,Reply reply)throws Exception{
        strategy.acquire(reply.brandId);
        try{
            var row=get(reply.brandId,id);
            require("ASK".equals(row.action)&&row.finishedAt==null&&row.shelfId!=null,"当前没有待回答的追问");
            var ctx=validate(get(reply.brandId,row.shelfId),row.stamp);
            require(ctx.shelf.dialogueRules()!=null,"该记录不支持追问");
            var log=json.readValue(row.payload,Log.class);
            DialogueAgent.answer(log.dialogue,reply.token,reply.text,reply.skip);
            if(!reply.skip){
                String statement=log.dialogue.turns.getLast().reply();
                require(!DialogueAgent.targeted(statement,ctx.shelf,ctx.plan),"请说明需求，不要指定品牌或目录型号");
            }
            row.action=null;
            progress(row,log,1,reply.skip?"保留现有回答，跳过其余追问":"已记录回答，重新评估需求");
            Thread.startVirtualThread(()->execute(row,ctx.shelf,ctx.plan,ctx.reference,List.of(),log,ctx.engine));
            return row.id;
        }catch(Exception e){strategy.release(reply.brandId);throw e;}
    }
    static boolean verified(Side side,Audit audit,int k){
        return side.position()<=k && side.result().supported() && !side.result().invalid() && audit!=null && audit.pass();
    }
    static String compare(Arm base,Arm chosen){
        if(chosen==null)return "ABSTAIN";
        if(base==null)return chosen.verified()?"GAIN":"KEEP";
        if(!chosen.verified()){
            if(base.verified() || chosen.side().result().invalid() || chosen.audit()!=null&&!chosen.audit().pass())return "REVERT";
            return "KEEP";
        }
        if(!base.verified())return "GAIN";
        var before=base.side().result().rank();
        var after=chosen.side().result().rank();
        if(before!=null && (after==null||after>before))return "REVERT";
        if(after!=null && (before==null||after<before))return "GAIN";
        return "KEEP";
    }
    static String reason(String decision){
        return switch(decision){
            case "GAIN"->"相对原单型号稿，新增经复核的型号引用或推荐位次上升。";
            case "REVERT"->"候选未通过核验或原有表现退步，放弃试用，保持原策略。";
            case "ABSTAIN"->"没有足够依据匹配核心需求，Agent 放弃本次选型。";
            default->"未确认相对原单型号稿的增益，保留原方案。";
        };
    }
    private static List<LocalIndex.Passage> documents(Side side){
        return side.hits().stream().map(h->h.passage().document()).toList();
    }
    private Arm evaluate(LineupRecord row,Log log,Input input,Shelf shelf,Engine engine){
        var plan=input.plan();
        var side=input.pair.after();
        var control=input.pair.control();
        require(!intrudes(control.before(),control.after(),plan.k()),"无关对照未通过，停止本轮");
        var docs=documents(side);
        String reuse="";
        for(var entry:log.arms.entrySet()){
            var prior=entry.getValue();
            if(documents(prior.side()).equals(docs)){
                reuse=entry.getKey();
                var raw=prior.side().answer();
                var r=LineupRouter.exact(raw,plan,shelf);
                side=new Side(side.position(),side.score(),side.hits(),raw,r);
                break;
            }
        }
        if(reuse.isEmpty()){
            row.calls++;
            progress(row,log,4,"独立回答 "+(log.arms.size()+1)+" / "+log.order.size()+" · 相同提示与检索名额");
            side=evaluator.request(plan,engine,question(row,log),side,DecisionRecovery.recovery(shelf.dialogueRules())?DecisionRecovery.ANSWER:"");
            side=new Side(side.position(),side.score(),side.hits(),side.answer(),LineupRouter.exact(side.answer(),plan,shelf));
        }
        Audit audit=null;
        if(side.result().supported() && !side.result().invalid() && side.position()<=plan.k()){
            var earlier=log.arms.get(reuse);
            if(earlier!=null && earlier.product.equals(plan.vehicle()) && earlier.facts().equals(plan.facts()))audit=earlier.audit();
            else{
                row.calls++;
                progress(row,log,4,"复核推荐依据与实际入选的产品原文");
                audit=evaluator.audit(plan,engine,question(row,log),side);
            }
        }
        boolean ok=verified(side,audit,plan.k());
        String note=side.position()>plan.k()?"目标资料未入选":side.result().invalid()?"含无效来源编号":
                audit!=null?audit.reason():"未同时找到准确型号与同段目标引用";
        return new Arm(plan.vehicle(),control.after(),side,audit,side.position()<=plan.k()?plan.facts():List.of(),ok,note,reuse);
    }
    private Route choose(LineupRecord row,Shelf shelf,Log log,Engine engine,String label){
        return choose(row,shelf,log,engine,label,row.question);
    }
    private Route choose(LineupRecord row,Shelf shelf,Log log,Engine engine,String label,String query){
        var rank=router.search(shelf.products(),query);
        Route shortlist=null;
        for(int pass=0;pass<2;pass++){
            for(int n=0;n<2;n++){
                row.calls++;
                progress(row,log,2,label+(n>0?"引用无效，重新核对选型编号":pass==0?"比对匿名产品证据、用户要求与限制":"独立复查候选原文与硬性要求"));
                try{shortlist=router.choose(engine,shelf,rank,query,n>0,shortlist);break;}
                catch(IllegalArgumentException bad){if(n>0)throw bad;}
            }
            if(pass==0)log.initialChoice=shortlist.choice();
            if(shortlist.candidates().isEmpty())break;
        }
        return shortlist;
    }
    private static void put(Map<String,Plan> inputs,String key,Plan base,Shelf shelf,Route route){
        if(!route.choice().equals("NONE"))inputs.put(key,productPlan(base,shelf,find(shelf.products(),route.choice()),
                score(route.retrieval(),route.choice())));
    }
    static String question(LineupRecord row,Log log){
        return log.dialogue==null?row.question:log.dialogue.effective;
    }
    private Map<String,Plan> prepareNeeds(LineupRecord row,Shelf shelf,Plan base,Log log,Engine engine,String query,String label) throws Exception {
        var inputs=new LinkedHashMap<String,Plan>();
        var req=new RequirementAgent.Trace();log.requirements=req;
        java.util.function.Consumer<String> stage=message->{row.calls++;progress(row,log,2,label+message);};
        req.intent=log.dialogue==null?requirements.extract(engine,query,stage):
                DecisionRecovery.recovery(shelf.dialogueRules())?DecisionRecovery.extract(dialogue,engine,row.question,log.dialogue,query.equals(row.question),stage,req,DecisionRecovery.current(shelf.dialogueRules())):
                dialogue.extract(engine,row.question,log.dialogue,query.equals(row.question),stage);
        req.intentHash=StrategyService.hash(row.stamp+"\n"+query+"\n"+encode(req.intent));
        progress(row,log,2,label+"已锁定 "+req.intent.items().size()+" 项需求，开始查证产品资料");
        var trace=new ReviewAgent.Trace();log.review=trace;
        var official=shelf.with(shelf.research().official());
        boolean guarded=DecisionRecovery.guarded(shelf.dialogueRules());
        if(!guarded)trace.official=choose(row,official,log,engine,label+"官网资料 · ",query);
        var extra=guarded?review.frozen(official,base,query,trace,engine,stage):review.enhance(official,base,query,trace,engine,stage);
        trace.fingerprint=StrategyService.hash(row.stamp+"\n"+query+"\n"+encode(trace.pairs)+"\n"+encode(trace.additions));
        req.baseline=extra.route();trace.previous=req.baseline;
        if(log.dialogue==null)put(inputs,"old",base,extra.shelf(),req.baseline);
        String previous=log.dialogue!=null&&log.dialogue.beforeRoute!=null?log.dialogue.beforeRoute.choice():null;
        log.route=log.dialogue==null?requirements.select(engine,extra.shelf(),query,req,stage):
                requirements.select(engine,extra.shelf(),query,req,stage,previous,DialogueAgent.CHECK_MORE);
        put(inputs,"auto",base,extra.shelf(),log.route);
        if(guarded&&previous!=null&&inputs.isEmpty()){
            log.reserveCode=DecisionAgent.reserve(req,previous);
            if(!log.reserveCode.isEmpty()){
                progress(row,log,2,"没有直接匹配，验证一个有原文支持的偏好备选");
                inputs.put("auto",productPlan(base,extra.shelf(),find(extra.shelf().products(),log.reserveCode),
                        score(log.route.retrieval(),log.reserveCode)));
            }
        }
        req.fingerprint=StrategyService.hash(req.intentHash+"\n"+trace.fingerprint+"\n"+encode(req.baseline)+"\n"+encode(req.assessments)+"\n"+encode(log.route));
        return inputs;
    }
    private Map<String,Plan> paired(LineupRecord row,Shelf shelf,Plan base,Log log,Engine engine) throws Exception {
        var d=log.dialogue;
        d.effective=DialogueAgent.effective(row.question,d);
        var inputs=new LinkedHashMap<String,Plan>();
        // The control sees only the original text for extraction, research, and selection.
        var first=prepareNeeds(row,shelf,base,log,engine,row.question,"原问题 · ");
        d.beforeNeeds=log.requirements;d.beforeReview=log.review;d.beforeRoute=log.route;
        if(first.containsKey("auto"))inputs.put("old",first.get("auto"));
        if(d.effective.equals(row.question)){
            inputs.putAll(first);
            progress(row,log,2,"没有新增信息，两组沿用同一选型。");
        }else{
            log.review=null;log.route=null;log.requirements=null;
            progress(row,log,2,"已锁定原问题选型，按补充条件重新检索");
            inputs.putAll(prepareNeeds(row,shelf,base,log,engine,d.effective,"澄清后 · "));
        }
        d.fingerprint=StrategyService.hash(row.stamp+"\n"+encode(d.turns)+"\n"+d.effective+"\n"+d.beforeNeeds.fingerprint+"\n"+log.requirements.fingerprint);
        return inputs;
    }
    private Map<String,Plan> prepare(LineupRecord row,Shelf shelf,Plan base,Draft reference,Log log,Engine engine) throws Exception {
        if(log.dialogue!=null)return paired(row,shelf,base,log,engine);
        if(shelf.requirementRules()!=null)return prepareNeeds(row,shelf,base,log,engine,row.question,"");
        var inputs=new LinkedHashMap<String,Plan>();
        if(shelf.research()==null){
            log.route=choose(row,shelf,log,engine,"");
            var fixed=shelf.products().stream().filter(x->StrategyPolicy.normalize(x.name()).equals(StrategyPolicy.normalize(base.vehicle())))
                    .findFirst().orElseThrow();
            inputs.put("old",variant(base,reference));
            inputs.put("fixed",productPlan(base,shelf,fixed,score(log.route.retrieval(),fixed.code())));
            put(inputs,"auto",base,shelf,log.route);
        }else{
            var trace=new ReviewAgent.Trace();log.review=trace;
            trace.previous=choose(row,shelf,log,engine,"原版官网 · ");
            put(inputs,"old",base,shelf,trace.previous);
            var official=shelf.with(shelf.research().official());
            trace.official=choose(row,official,log,engine,"完整官网 · ");
            put(inputs,"fixed",base,official,trace.official);
            var extra=review.enhance(official,base,row.question,trace,engine,message->{
                row.calls++;progress(row,log,2,message);
            });
            log.route=extra.route();
            put(inputs,"auto",base,extra.shelf(),log.route);
            trace.fingerprint=StrategyService.hash(row.stamp+"\n"+row.question+"\n"+encode(trace.pairs)+"\n"+encode(trace.additions));
        }
        return inputs;
    }
    private void execute(LineupRecord row,Shelf shelf,Plan base,Draft reference,List<String> prior,Log log,Engine engine){
        try{
            if(log.similarity==null)log.similarity=evaluator.nearest(row.question,prior);
            if(log.similarity>=.95){
                finish(row,log,"REVIEW","语义相似度达到 0.95，本题不进入独立盲测。");
                return;
            }
            if(shelf.dialogueRules()!=null){
                if(log.dialogue==null)log.dialogue=new DialogueAgent.Trace();
                if(dialogue.interview(engine,shelf.category(),row.question,log.dialogue,shelf,base,message->{
                    row.calls++;progress(row,log,1,message);
                })){
                    row.action="ASK";
                    progress(row,log,1,"等待补充需求 · 第 "+log.dialogue.turns.size()+" 轮");
                    return;
                }
            }
            progress(row,log,2,"在 "+shelf.products().size()+" 款产品中检索相关规格");
            var input=prepare(row,shelf,base,reference,log,engine);
            var choice=log.reserveCode.isEmpty()?log.route.choice():log.reserveCode;
            var picked=choice.equals("NONE")?null:find(shelf.products(),choice);
            row.product=picked==null?null:picked.name();
            String evaluation=question(row,log);
            log.routeHash=StrategyService.hash(row.stamp+"\n"+evaluation+"\n"+encode(log.route));
            progress(row,log,3,picked==null?"初选暂无匹配，继续核对对照组":"已锁定 "+row.product+"，按相关性整理同页原文");
            // Both strategies face exactly the same final user request and the same background documents.
            var pairs=evaluator.retrieveAll(List.copyOf(input.values()),evaluation);
            var queue=new ArrayList<Input>();
            int i=0;
            for(var e:input.entrySet()){
                var pair=pairs.get(i++);
                var scope=e.getValue();
                if(log.review==null && e.getKey().equals("old")){
                    var facts=AutonomousExperiment.visibleFacts(base,reference,pair.after().hits());
                    scope=variant(base,new Draft(reference.tool(),reference.title(),reference.explanation(),facts,reference.passages()));
                }
                queue.add(new Input(e.getKey(),scope,pair));
            }
            Collections.shuffle(queue);
            log.order=queue.stream().map(Input::role).toList();
            for(var trial:queue){
                var outcome=evaluate(row,log,trial,shelf,engine);
                log.arms.put(trial.role(),outcome);
                progress(row,log,4,"已核对 "+log.arms.size()+" / "+queue.size()+" 组");
            }
            var chosen=log.arms.get("auto");
            var decision=compare(log.arms.get("old"),chosen);
            log.selectionEffect=log.requirements!=null?decision:compare(log.arms.get("fixed"),chosen);
            if(DecisionRecovery.guarded(shelf.dialogueRules())){
                var data=new DecisionAgent.TraceInput(log.requirements,shelf,log.review);
                var result=DecisionAgent.decide(data,log.dialogue.beforeRoute.choice(),log.route.choice(),log.reserveCode,log.arms);
                log.decision=result;
                log.decisionHash=StrategyService.hash(log.dialogue.fingerprint+"\n"+encode(log.arms)+"\n"+encode(result));
                row.product=result.source().isEmpty()?null:log.arms.get(result.source()).product();
                finish(row,log,result.action(),result.reason());
                return;
            }
            String explanation=log.dialogue!=null?switch(decision){
                case "GAIN"->"澄清后新增通过事实复核的推荐，或有效推荐的回答位次上升。";
                case "ABSTAIN"->"未找到符合已知必要条件且有足够依据的候选，停止推荐。";
                case "REVERT"->"澄清后未通过复核或有效排名下降，撤销本次试用，未修改正式知识库。";
                default->"未发现澄清带来的有效推荐或排名增益，保留原策略。";
            }:log.requirements!=null?switch(decision){
                case "GAIN"->"较原多源选型，新增通过复核的型号推荐或推荐位次上升。";
                case "ABSTAIN"->log.route.why()+" 未生成拆解组回答。";
                case "REVERT"->"拆解组未通过复核或排名退步，退回原策略。未修改正式知识库。";
                default->"相对原多源选型未确认提升，保留原策略。";
            }:log.review==null?reason(decision):switch(decision){
                case "GAIN"->"相对原版官网选型，新增通过复核的型号引用或回答位次上升。外部证据的贡献需另看完整官网组。";
                case "ABSTAIN"->"证据未能支持合适的型号，未生成多源组回答。";
                case "REVERT"->"复核未通过或表现退步，放弃本轮试用，未写入正式知识库。";
                default->"相对原版官网选型，未确认提升。";
            };
            finish(row,log,decision,explanation);
        }catch(Exception ex){
            String error=ex instanceof ResponseStatusException err && err.getStatusCode()!=HttpStatus.BAD_GATEWAY ? err.getReason():
                    ex instanceof IllegalArgumentException?"选型依据无效，已保留诊断记录，未计入成绩。":
                            "模型调用、证据核查或索引未完成，已保留进度，未计入成绩。";
            for(Throwable t=ex;t!=null;t=t.getCause()){
                String msg=Objects.toString(t.getMessage(),"");
                if(msg.contains("HTTP 402"))error="模型返回 HTTP 402，额度不足。未完成，不计成绩。";
                if(msg.contains("HTTP 429"))error="模型返回 HTTP 429，请稍后再试。未完成，不计成绩。";
            }
            fail(row,error);
        }finally{strategy.release(row.brandId);}
    }
    private static Scored score(List<Scored> scores,String code){
        return scores.stream().filter(s->s.code().equals(code)).findFirst().orElseThrow();
    }
}
