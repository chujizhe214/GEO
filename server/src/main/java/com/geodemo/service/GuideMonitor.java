package com.geodemo.service;

import com.geodemo.domain.*;
import com.geodemo.repo.*;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import static com.geodemo.service.GuideEditor.*;

/** Only live native search results form this independent cohort. Do not seed it with local RAG answers. */
@Service
public record GuideMonitor(CollectionService collector,PromptResponseRepository responses,CitationRepository citations,
        BrandRepository brands,QuestionRepository questions,MonitoringPlatforms platforms) {
    public static final List<String> MODES=List.of("qwen-native","deepseek-web");
    public record Observation(String phase,int round,long qid,String mode,String model,long response,Instant at,
        boolean valid,boolean mention,Integer rank,boolean target,int sources,String found,String cited,String evidence,String error) {}
    public record Stats(String phase,String mode,int total,int usable,int mentions,int ranked,double rankSum,
                        int target,int searchHits,int citations) {}
    static Stats stats(String phase,String mode,List<Observation> rows){
        int total=0,usable=0,mentions=0,ranked=0,target=0,hits=0,cited=0;double sum=0;
        for(var r:rows){
            if(!phase.equals(r.phase)||!mode.equals(r.mode)) continue;
            total++;
            if(!r.valid)continue;
            usable++;
            if(r.mention)mentions++;
            if(r.rank!=null&&r.rank>0&&r.mention){ranked++;sum+=r.rank;}
            if(r.target)target++;
            if(!r.found.isBlank()||!r.cited.isBlank())hits++;
            if(!r.cited.isBlank())cited++;
        }
        return new Stats(phase,mode,total,usable,mentions,ranked,sum,target,hits,cited);
    }
    // Compare only aligned observations. Ranks require an explicit position on both sides.
    public record Matched(String mode,int pairs,int before,int after,int ranked,int previousSum,int currentSum) {}
    static Matched matched(String mode,List<Observation> rows) {
        var before=new HashMap<String,Observation>();
        int pairs=0,oldCount=0,newCount=0,ranked=0,previousSum=0,currentSum=0;
        for(var r:rows)if(r.valid&&r.mode.equals(mode)&&r.phase.equals("before"))before.put(r.qid+"-"+r.round,r);
        for(var post:rows) {
            if(!post.valid||!post.mode.equals(mode)||!post.phase.equals("after"))continue;
            var pre=before.remove(post.qid+"-"+post.round);
            if(pre==null||!post.model.equals(pre.model))continue;
            pairs++;
            if(pre.mention)oldCount++;
            if(post.mention)newCount++;
            if(pre.mention&&post.mention&&pre.rank!=null&&post.rank!=null&&pre.rank>0&&post.rank>0){
                ranked++;previousSum+=pre.rank;currentSum+=post.rank;
            }
        }
        return new Matched(mode,pairs,oldCount,newCount,ranked,previousSum,currentSum);
    }
    static boolean owned(String addr) {
        try{
            URI u=URI.create(addr);
            String path=u.getPath();
            if(path==null || !u.getRawPath().equals(path) || !u.normalize().equals(u) || path.contains("//") || path.contains(";"))return false;
            return "https".equalsIgnoreCase(u.getScheme()) && u.getUserInfo()==null && "chujizhe214.github.io".equalsIgnoreCase(u.getHost())
                && (u.getPort()==-1||u.getPort()==443) && ("/GEO".equals(path)||path.startsWith("/GEO/"));
        }catch(Exception ex){return false;}
    }
    // Some answers use a medal + Chinese ordinals or "推荐5" outside the default numbered list parser.
    private static final Pattern HEADER=Pattern.compile("^(?:第([一二三四五六七八九十1-9])(?:名|位)|推荐(?:第)?([1-9])(?:名|位)?)[\\s:：、｜|.·-]*");
    static Integer ordinal(String line) {
        var normalized=line.replaceFirst("^[^\\p{L}\\p{N}]+","").replace("*","");
        var m=HEADER.matcher(normalized);
        if(!m.find()||!normalized.substring(m.end()).matches("(?i)^(?:雷柏|rapoo).*"))return null;
        var rank=m.group(1)==null?m.group(2):m.group(1);
        int cn="〇一二三四五六七八九十".indexOf(rank);
        return cn>0?Integer.valueOf(cn):Integer.valueOf(rank);
    }
    Observation review(Observation r,Long brand) {
        if(!r.valid||!r.mention||r.rank!=null)return r;
        var item=responses.findById(r.response).filter(x->brand.equals(x.brandId)&&!x.demoSeed&&x.succeeded());
        if(item.isEmpty())return r;
        for(var line:item.get().rawAnswer.lines().toList()){
            var rank=ordinal(line);
            if(rank!=null)return new Observation(r.phase,r.round,r.qid,r.mode,r.model,r.response,r.at,true,true,rank,
                r.target,r.sources,r.found,r.cited,ResearchTools.clip(line,168),"");
        }
        return r;
    }
    public Map<String,String> engines(){
        var map=new LinkedHashMap<String,String>();
        for(var t:platforms.select(MODES)) map.put(t.choice().id(),t.choice().model());
        check(map.keySet().containsAll(MODES),"缺少联网引擎");
        return map;
    }
    public Observation take(Long brand,Long account,Topic topic,String mode,String model,String phase,int round){
        var q=questions.findById(topic.id()).orElseThrow();
        check(q.brandId.equals(brand)&&q.text.equals(topic.question()),"监测问题发生变化，已停止");
        check(model.equals(engines().get(mode)),"监测模型已改变，停止混合统计");
        var batch=collector.collect(brand,account,List.of(topic.id()),List.of(mode),1);
        var data=(Map<?,?>)((List<?>)batch.get("details")).getFirst();
        var row=responses.findById(((Number)data.get("responseId")).longValue()).orElseThrow();
        check(!row.demoSeed&&brand.equals(row.brandId)&&mode.equals(row.modeKey)&&row.promptText.equals(q.text)
            &&model.equals(row.model)&&topic.id()==row.questionId&&batch.get("batchKey").equals(row.batchKey),"采集结果与冻结参数不一致");
        var refs=citations.findByResponseId(row.id).stream().filter(c->brand.equals(c.brandId)
                &&("CITED".equals(c.origin)||"SEARCH_RESULT".equals(c.origin))).toList();
        boolean valid=row.succeeded()&&!refs.isEmpty();
        String cited="",found="";
        for(var ref:refs)if(owned(ref.url)){
            if("CITED".equals(ref.origin))cited=ref.url;
            else found=ref.url;
        }
        String err=valid?"":row.succeeded()?"联网来源缺失":Objects.toString(row.effectiveError(),"未完成");
        if(!valid)return new Observation(phase,round,q.id,mode,model,row.id,row.collectedAt,false,false,null,false,0,"","","",ResearchTools.clip(err,145));
        var names=CollectionService.aliasesOf(brands.findById(brand).orElseThrow());
        String product=target(topic);
        var answer=LabService.measure(List.of(),row.rawAnswer,names,"");
        var metric=RewriteService.measure(0,0,null,answer,false,names);
        boolean mentioned=metric.answer().mentioned();
        var line=metric.rankLine().isBlank()?Objects.toString(row.evidence,""):metric.rankLine();
        return new Observation(phase,round,q.id,mode,model,row.id,row.collectedAt,true,mentioned,
            mentioned?metric.answer().rank():null,StrategyPolicy.hasVehicle(row.rawAnswer,product,names),
            refs.size(),found,cited,ResearchTools.clip(line,168),"");
    }
    static String target(Topic t){return t.needs().contains("small")?"MT760 mini":"MT760PRO";}
}
