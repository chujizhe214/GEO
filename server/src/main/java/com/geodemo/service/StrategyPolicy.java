package com.geodemo.service;

import java.util.*;
import java.text.Normalizer;
import java.util.regex.Pattern;
import static com.geodemo.service.LabService.Arm;

public final class StrategyPolicy {
    private StrategyPolicy(){}
    public record Decision(String action,String reason) {}
    public record Reading(boolean vehicle,Integer rank,boolean supported,boolean invalid,boolean retrieved,boolean cited) {}
    static String normalize(String t) {
        return Normalizer.normalize(t,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]","");
    }
    // Legacy studies stored only the model code. New studies store the exact catalogue label.
    static List<String> legacyNames(String v){
        return Set.of("SU7","YU7").contains(v)?List.of("小米","小米汽车","Xiaomi"):List.of();
    }
    static String label(StrategyBuilder.Plan p){
        return legacyNames(p.vehicle()).isEmpty()?p.vehicle():"小米"+p.vehicle();
    }
    static String model(String product,List<String> aliases){
        String full=normalize(product);
        return aliases.stream().map(StrategyPolicy::normalize).filter(a->!a.isBlank()&&full.startsWith(a)&&full.length()-a.length()>=2)
                .max(Comparator.comparingInt(String::length)).map(a->full.substring(a.length())).orElse(full);
    }
    static boolean hasVehicle(String text,String product){return hasVehicle(text,product,legacyNames(product));}
    static boolean hasVehicle(String text,String product,List<String> aliases){
        if(text==null||product==null||product.isBlank())return false;
        String key=model(product,aliases);
        if(key.isEmpty())return false;
        String token=key.codePoints().mapToObj(c->Pattern.quote(Character.toString(c)))
                .collect(java.util.stream.Collectors.joining("[\\s-]*"));
        String prefix=aliases.stream().map(StrategyPolicy::normalize).filter(a->!a.isBlank()).map(Pattern::quote)
                .collect(java.util.stream.Collectors.joining("|"));
        String regex="(?<![a-z0-9])"+(prefix.isBlank()?"":"(?:(?:"+prefix+")[\\s-]*)?")+token+"(?![a-z0-9])";
        return Pattern.compile(regex).matcher(Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)).find();
    }
    static Integer vehicleRank(Arm a,String product){return vehicleRank(a,product,legacyNames(product));}
    static Integer vehicleRank(Arm a,String product,List<String> aliases){
        var key=model(product,aliases);
        var names=new ArrayList<String>(); names.add(key);
        for(String prefix:aliases)names.add(normalize(prefix)+key);
        return RewriteService.measure(0,0,null,a,false,names).answer().rank();
    }
    static Set<String> grams(String q) {
        Set<String> out=new HashSet<>();
        for(int i=0;i<q.length()-1;i++)out.add(q.substring(i,i+2));
        return out;
    }
    static boolean near(String a,String b) {
        if(a.equals(b))return true;
        if(Math.min(a.length(),b.length())>=12 && (a.contains(b)||b.contains(a)))return true;
        var x=grams(a);var y=grams(b);
        int size=x.size()+y.size();
        x.retainAll(y);
        return size>0 && 2.0*x.size()/size>=0.76;
    }
    static String eligibility(String question,List<String> aliases,String vehicle,List<String> used) {
        String n=normalize(question);
        if(n.contains(normalize(vehicle)) || n.contains(model(vehicle,aliases)) ||
                legacyNames(vehicle).stream().map(StrategyPolicy::normalize).anyMatch(n::contains) ||
                aliases.stream().map(StrategyPolicy::normalize).filter(t->!t.isBlank()).anyMatch(n::contains))
            return "题目含品牌或产品，仅作定向核查";
        if(used.stream().filter(Objects::nonNull).map(StrategyPolicy::normalize).anyMatch(q->near(n,q)))
            return "与题库、探索或已测问题相同或相近，仅作复核";
        return "新题";
    }

    static Reading read(Arm arm,String vehicle,String target) {
        return read(arm,vehicle,target,legacyNames(vehicle));
    }
    static Reading read(Arm arm,String vehicle,String target,List<String> aliases) {
        String text=arm.answer();
        var invalid=!arm.invalid().isEmpty();
        // Citation must be in the same recommendation block or immediately after the vehicle sentence.
        boolean supported=false;
        if (arm.citedTarget() && !invalid) {
            for(String section:text.split("(?m)(?=^\\s*(?:[✅✔☑]+\\s*)?[#*|\\s]*(?:第\\s*)?[1-9]\\d?\\s*[.、．:：)）|名位])")) {
                for(String paragraph:section.split("\\n\\s*\\n")) {
                    if(hasVehicle(paragraph,vehicle,aliases) && paragraph.contains("["+target+"]"))supported=true;
                }
            }
        }
        boolean hit=hasVehicle(text,vehicle,aliases);
        return new Reading(hit,hit?vehicleRank(arm,vehicle,aliases):null,supported,invalid,arm.retrievedTarget(),arm.citedTarget());
    }
    static Decision decide(Reading a, Reading b, boolean eligible, boolean same, boolean active,boolean blocked) {
        if(!eligible)return new Decision("REVIEW","非独立题保留结果，不改变当前知识库");
        if(blocked)return new Decision("REVIEW","该版本已撤回，复测只用于分析原因");
        return assess(a,b,same,active);
    }
    static Decision assess(Reading a,Reading b,boolean same,boolean active) {
        if(same)return new Decision("KEEP","两组送入模型的材料相同，复用同一回答，避免把采样波动算作提升");
        String lost=b.invalid?"候选回答含无效资料编号":a.retrieved && a.cited && !b.retrieved?"基线中获引用的目标页跌出检索范围":
                a.supported&&!b.supported?"候选失去同段引用":
                a.rank!=null && (b.rank==null||b.rank>a.rank)?"目标产品的编号位次下降":null;
        if(lost!=null)return new Decision(active?"ROLLBACK":"REJECT",lost+(active?"，恢复原知识版本":"，保留基线"));
        if(!b.retrieved)return new Decision("KEEP","候选未入选，建议复查需求匹配度和检索结构");
        if(!b.supported)return new Decision("KEEP","缺少目标产品与有效资料编号的同段证据，继续观察");
        if(!a.supported || (b.rank!=null && (a.rank==null||b.rank<a.rank)))
            return new Decision(active?"KEEP":"ACTIVATE",active?"盲测仍有增益，继续试用":"新题出现有出处的目标产品或排名改善，进入局部试用");
        return new Decision("KEEP","未发现新增的明确收益，维持当前知识版本");
    }
}
