package com.geodemo.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.geodemo.config.EngineProperties.Engine;
import com.geodemo.service.LineupCatalog.Product;
import java.util.*;
import java.util.function.Consumer;
import static com.geodemo.service.RequirementAgent.*;

/** A bounded second look at one unresolved requirement. No answer, ranking, or first verdict is visible. */
final class BranchReview {
    private BranchReview(){}
    static final String VERIFY="""
        编号是相互独立的产品属性。依次查证每个属性，绝不能因另一个编号缺证而降低本项结论。
        同一编号内的条件必须全部证实。在原文明确对应且有数据时可以确认相对的尺寸或重量描述；
        不推断是否放得进用户的包、是否舒适或能否改善健康。不得把某类产品通常具有的功能视作证实。
        """;
    static final String RULES=DecisionRecovery.CURRENT.replace("\ndecision-3\n","\ndecision-4\n")+VERIFY+"""
        未通过时，限一次独立核对一项明示的可替代条件或有定性定量双重依据的体积、重量要求。
        要求收纳接收器时，须有同型号明确写明接收器收纳的事实。指定连接协议另核对同款协议原文。
        其他硬条件不可缺证。仅当全部硬条件为已证实的价格，原答的两项偏好有已复核的产品事实支持时，可有条件恢复原答。
        """;
    static boolean active(String rules){return RULES.equals(rules);}
    static boolean dimensional(Need n){
        return n.kind()==Kind.MUST&&n.quote().matches(".*(?:太大|太重|太厚|太宽|太长|小巧|紧凑|纤薄|轻便|轻量).*")
                &&!n.quote().matches(".*(?:\\d|[一二三四五六七八九十百]|背包|口袋|桌|能放|装进|塞进|必须能|且|同时|以及|和|或|不能超过|不超过).*");
    }
    static boolean measurable(Need n,List<StrategyBuilder.Fact> facts){
        boolean mass=n.quote().matches(".*(?:重|轻).*");
        return facts.stream().anyMatch(f->f.excerpt().matches(mass?".*(?:轻便|轻量|轻巧|轻盈).*":".*(?:小巧|紧凑|小型|超薄|纤薄|轻薄).*"))
                &&facts.stream().anyMatch(f->f.excerpt().matches(mass?"(?i).*\\d\\s*(?:g\\b|克).*":"(?i).*\\d\\s*(?:mm|cm|毫米|厘米).*"));
    }
    static boolean allOtherGatesClear(Assessment a,Intent intent,Need need){
        return a.checks().stream().allMatch(c->c.id()==need.id()?c.state()!=State.NO:
                !intent.items().get(c.id()-1).required()||c.state()==State.YES);
    }
    static Intent atomic(Need n){
        var parts=n.kind()==Kind.OR?n.options():List.of(n.quote());
        var list=new ArrayList<Need>();
        for(String part:parts)list.add(new Need(list.size()+1,part,part,Kind.PREFER,false,List.of(),"独立核查本项所有前提"));
        return new Intent("逐个核对属性，互不影响",list);
    }
    static List<String> evidence(Product p,String text,List<String> refs){
        if(!text.contains("接收器")||!text.contains("收纳"))return refs;
        var ids=new LinkedHashSet<>(refs);
        var storage=p.facts().stream().filter(f->f.excerpt().matches("(?s).*(?:接收器.{0,6}收纳|收纳.{0,6}接收器).*")).findFirst();
        if(storage.isEmpty())return List.of();
        ids.add(storage.get().id());
        if(text.matches("(?is).*2\\.4\\s*g.*")){
            var protocol=p.facts().stream().filter(f->f.excerpt().matches("(?is).*2\\.4\\s*g.*")
                    &&f.excerpt().matches("(?s).*(?:连接|无线|接收器|模式|传输).*")).findFirst();
            if(protocol.isEmpty())return List.of();
            ids.add(protocol.get().id());
        }
        return ids.size()<=4?List.copyOf(ids):List.of();
    }
    static Assessment validate(RequirementAgent agent,Product p,Trace trace,Assessment a){
        var json=agent.model().json();
        var row=json.createObjectNode().put("code",a.code());
        var checks=row.putArray("checks");
        boolean changed=false;
        for(var c:a.checks()){
            var n=trace.intent.items().get(c.id()-1);
            String text=c.branch()>0?n.options().get(c.branch()-1):n.quote();
            var refs=c.state()==State.YES?evidence(p,text,c.refs()):c.refs();
            changed|=!refs.equals(c.refs());
            var value=refs.equals(c.refs())?c:refs.isEmpty()?
                    new Check(c.id(),State.UNKNOWN,List.of(),0,"缺少同款接收器收纳或连接方式的明确原文"):
                    new Check(c.id(),c.state(),refs,c.branch(),c.note());
            checks.add((JsonNode)json.valueToTree(value));
        }
        return changed?assess(p,trace.intent,row,trace.omitted,trace.relevant):a;
    }
    static void run(RequirementAgent agent,Engine engine,String category,List<Product> products,Trace trace,Consumer<String> stage){
        if(!trace.relevant||!trace.omitted.isBlank()||trace.assessments.stream().anyMatch(Assessment::eligible))return;
        for(var n:trace.intent.items()){
            if(!n.required()||n.kind()!=Kind.OR&&!dimensional(n))continue;
            var candidates=trace.assessments.stream().filter(a->allOtherGatesClear(a,trace.intent,n))
                    .filter(a->a.checks().stream().anyMatch(c->c.id()==n.id()&&c.state()!=State.YES))
                    .map(a->LineupRouter.find(products,a.code()))
                    .filter(p->n.kind()==Kind.OR||measurable(n,p.facts())).limit(4).toList();
            if(candidates.isEmpty())continue;
            var sub=new Trace();sub.intent=atomic(n);
            var input=Map.of("category",category,"intent",sub.intent,"question","请核查产品的这些独立属性",
                    "cards",candidates.stream().map(RequirementAgent::card).toList());
            stage.accept(n.kind()==Kind.OR?"分别验证用户允许的每一条替代路径":"分别核查定性描述与标注的尺寸或重量");
            try{
                var raw=agent.ask(engine,CHECK+VERIFY,input);
                sub.assessments=decode(sub.intent,candidates,raw,sub);
                if(sub.relevant&&sub.omitted.isBlank())merge(agent,trace,n,candidates,sub.assessments);
            }catch(IllegalArgumentException bad){
                trace.recheckNote="独立核验的证据编号不完整，沿用原核验结果。";
            }
            return;
        }
    }
    static void merge(RequirementAgent agent,Trace trace,Need n,List<Product> candidates,List<Assessment> results){
        var updated=new ArrayList<Assessment>();
        var json=agent.model().json();
        trace.priorChecks=trace.assessments;
        trace.branchChecks=results;
        trace.recheckNote="已独立核对「"+n.quote()+"」，其余条件沿用原证据。";
        for(var a:trace.assessments){
            var sub=results.stream().filter(s->s.code().equals(a.code())).findFirst().orElse(null);
            var proof=sub==null?null:sub.checks().stream().filter(c->c.state()==State.YES).findFirst().orElse(null);
            if(proof==null){updated.add(a);continue;}
            var p=LineupRouter.find(candidates,a.code());
            if(n.kind()!=Kind.OR&&!measurable(n,p.facts().stream().filter(f->proof.refs().contains(f.id())).toList())){
                updated.add(a);continue;
            }
            var row=json.createObjectNode().put("code",a.code());
            var checks=row.putArray("checks");
            for(var c:a.checks()){
                var value=c.id()==n.id()?new Check(c.id(),State.YES,proof.refs(),n.kind()==Kind.OR?proof.id():0,"独立复核 · "+proof.note()):c;
                checks.add((JsonNode)json.valueToTree(value));
            }
            updated.add(validate(agent,p,trace,assess(p,trace.intent,row,trace.omitted,trace.relevant)));
        }
        trace.assessments=updated.stream().sorted(Comparator.comparing(Assessment::eligible).reversed()
                .thenComparing(Comparator.comparingInt(Assessment::fulfilled).reversed())
                .thenComparing(Comparator.comparingInt(Assessment::partial).reversed())).toList();
    }
}
