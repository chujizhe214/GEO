package com.geodemo.service;

import java.util.*;
import com.geodemo.service.LineupExperiment.Arm;
import com.geodemo.service.LineupRouter.Shelf;
import com.geodemo.service.StrategyBuilder.Fact;
import static com.geodemo.service.RequirementAgent.*;

/** Return only a recorded and audited arm. The untouched pair remains available for evaluation. */
final class DecisionAgent {
    private DecisionAgent(){}
    static final String SHORTLIST="""
        初筛只给出每款相关片段与标价，复核会读取完整资料。近似方案可供复核。尽量覆盖不同实现方式，
        例如通过不同结构规避同一痛点。不能为扩大推荐而忽略禁用项。禁止按品牌、热度选择。
        """;
    static final String EVIDENCE="""
        结合用户本人回复识别限制。追问句里的例子、未获确认的假设和旧产品参数均不是新要求。
        核对替代路径时写清实现机制和不保证的部分。对体验型偏好，若有能直接改善该体验的具体机制，
        可以判 PARTIAL 并说明边界，不能承诺实际效果。缺乏对应机制写 UNKNOWN。硬条件仍须原文明确覆盖。
        """;
    static final String RULES=DialogueAgent.RULES+"\ndecision-1\n"+SHORTLIST+EVIDENCE+"""
        同版资料，两组分别检索。按型号取相关前六条及标价初筛，完整原文核查前三候选和首问型号。
        初筛空缺时核查语义前三。无直接方案时至多试验一个有证据的偏好备选，必须通过独立复核。
        最终按补充需求检查原文、硬条件、引用与事实。先排除不合格方案，再保护已验证位次。不重复采样。
        """;
    record Gate(String code,boolean allowed,String reason,List<String> gaps){}
    record Trace(String mode,String source,String action,String reason,Gate original,Gate proposed,
                 String rawAction,String reserveCode){}
    static Assessment match(TraceInput data,String code){
        return data.needs.assessments.stream().filter(a->a.code().equals(code)).findFirst().orElse(null);
    }
    record TraceInput(RequirementAgent.Trace needs,Shelf official,ReviewAgent.Trace review){
        List<Fact> latest(String code){
            var result=new ArrayList<>(LineupRouter.find(official.research().official(),code).facts());
            result.addAll(review.additions.getOrDefault(code,List.of()));
            return result;
        }
    }
    // A partial may enter a trial only when there are no hard requirements or explicit contradictions.
    static boolean limited(RequirementAgent.Trace t,Assessment a){
        if(!t.relevant||!t.omitted.isBlank()||a==null||t.intent.items().stream().anyMatch(Need::required)
                ||a.checks().stream().anyMatch(c->c.state()==State.NO))return false;
        return a.checks().stream().anyMatch(c->{
            var n=t.intent.items().get(c.id()-1);
            return c.state()==State.PARTIAL&&!c.refs().isEmpty()&&n.kind()==Kind.PREFER&&!priceNeed(n);
        });
    }
    static String reserve(RequirementAgent.Trace t,String previous){
        var original=t.assessments.stream().filter(a->a.code().equals(previous)).findFirst().orElse(null);
        if(limited(t,original))return "";
        return t.assessments.stream().filter(a->!a.eligible()&&limited(t,a)).map(Assessment::code).findFirst().orElse("");
    }
    static boolean same(Fact a,Fact b){
        return a.excerpt().equals(b.excerpt())&&a.url().equals(b.url())&&a.sha256()!=null&&!a.sha256().isBlank()
                &&a.sha256().equals(b.sha256());
    }
    static Gate rejected(String code,String why){return new Gate(code,false,why,List.of());}
    static Gate inspect(RequirementAgent.Trace t,String code,Assessment a,Arm arm,List<Fact> latest){
        return inspect(t,code,a,arm,latest,false);
    }
    static Gate inspect(RequirementAgent.Trace t,String code,Assessment a,Arm arm,List<Fact> latest,boolean recoverBudget){
        if(!t.relevant||!t.omitted.isBlank())return rejected(code,"品类不符或仍有硬条件待确认。"+t.omitted);
        if(a==null||!a.code().equals(code))return rejected(code,"未按完整需求逐项复核。");
        var gaps=new ArrayList<String>();
        boolean direct=false;
        var partial=new HashSet<Integer>();
        var partialFacts=new HashSet<String>();
        var byId=new HashMap<Integer,Check>();
        for(var c:a.checks())byId.put(c.id(),c);
        for(var n:t.intent.items()){
            var c=byId.get(n.id());
            if(c==null)return rejected(code,"缺少核查项「"+n.label()+"」。");
            var refs=latest.stream().filter(f->c.refs().contains(f.id())).toList();
            boolean supported=!refs.isEmpty()&&refs.size()==c.refs().size()
                    &&refs.stream().allMatch(f->arm.facts().stream().anyMatch(old->same(f,old)));
            boolean yes=c.state()==State.YES&&supported;
            if(yes&&n.kind()==Kind.OR)yes=c.branch()>0&&c.branch()<=n.options().size();
            if(yes)yes=meets(n.kind()==Kind.OR?n.options().get(c.branch()-1):n.quote(),refs);
            if(!yes){
                if(n.required())return rejected(code,"必要条件「"+n.label()+"」没有同款原文确证。");
                gaps.add(n.label());
            }
            if(!supported||priceNeed(n))continue;
            for(var f:refs)if(!OptimizationTools.price(f)){
                if(yes)direct=true;
                if(c.state()==State.PARTIAL&&n.kind()==Kind.PREFER&&arm.audit()!=null&&arm.audit().refs().stream()
                        .anyMatch(id->arm.facts().stream().anyMatch(old->old.id().equals(id)&&same(f,old)))){
                    partial.add(n.id());partialFacts.add(f.id());
                }
            }
        }
        if(!arm.verified()||arm.audit()==null||!arm.audit().pass())return rejected(code,"回答未通过型号、引用或事实核验。"+arm.note());
        var hard=t.intent.items().stream().filter(Need::required).toList();
        boolean budget=recoverBudget&&!hard.isEmpty()&&hard.stream().allMatch(RequirementAgent::priceNeed)
                &&partial.size()>=2&&partialFacts.size()>=2&&a.checks().stream().noneMatch(c->c.state()==State.NO);
        if(!direct&&!budget&&!(!partial.isEmpty()&&limited(t,a)))return rejected(code,"没有可直接支持用途的产品事实，复核也未确认部分匹配依据。");
        return new Gate(code,true,direct?"必要条件和产品依据均已核对。":"仅部分偏好有原文与复核引用支持，保留限制。",List.copyOf(gaps));
    }
    private static Gate gate(TraceInput data,String code,Arm arm,boolean original){
        if(arm==null||code==null||code.isBlank()||code.equals("NONE"))return rejected("NONE","本组没有可复核的推荐。");
        if(!LineupRouter.find(data.official.research().official(),code).name().equals(arm.product()))
            return rejected(code,"原文型号与回答不符。");
        return inspect(data.needs,code,match(data,code),arm,data.latest(code),original&&BranchReview.active(data.official.dialogueRules()));
    }
    static Trace decide(TraceInput data,String initial,String choice,String reserve,Map<String,Arm> arms){
        var old=arms.get("old");
        var next=arms.get("auto");
        var before=gate(data,initial,old,true);
        var after=gate(data,reserve.isEmpty()?choice:reserve,next,false);
        return choose(before,after,LineupExperiment.compare(old,next),reserve);
    }
    static Trace choose(Gate before,Gate after,String rawAction,String reserve){
        if(before.allowed()&&(!after.allowed()||"REVERT".equals(rawAction))){
            String why=after.allowed()?"新方案的有效排名下降。":"新方案未通过交付核验。";
            return new Trace("RESTORE","old","REVERT",why+"首问型号通过了补充条件与回答复核，恢复原回答，计为保留。",before,after,rawAction,reserve);
        }
        if(!after.allowed())return new Trace("WITHHOLD","","ABSTAIN","两组均无可交付方案。暂缓推荐，保留核验记录。",before,after,rawAction,reserve);
        String action="GAIN".equals(rawAction)?"GAIN":"KEEP";
        String why=reserve.isEmpty()?"采用按完整需求核验的回答。":"备选有部分偏好得到证实，采用已通过核验的回答。";
        if("REVERT".equals(rawAction))why+="首问型号不符合补充要求，无法恢复。新方案排名下降。";
        else why+=action.equals("GAIN")?"相对首问新增有效推荐或位次上升。":"相对首问未确认增益。";
        return new Trace("USE","auto",action,why,before,after,rawAction,reserve);
    }
}
