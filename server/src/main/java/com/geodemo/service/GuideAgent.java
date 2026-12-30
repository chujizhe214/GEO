package com.geodemo.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.geodemo.domain.*;
import com.geodemo.repo.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static com.geodemo.service.GuideEditor.*;
import static com.geodemo.service.GuidePublisher.*;
import static com.geodemo.service.GuideMonitor.*;

/** One ledger per release experiment. Phase transitions are explicit, including quotas and negative findings. */
@Service
public class GuideAgent {
    public record Request(long brandId,Long id,int rounds){}
    public record Entry(Instant time,String text){}
    public static class Log {
        public Catalog catalog;
        public Map<String,String> engines=new LinkedHashMap<>();
        public int rounds=3,follow;
        public String status="",commit="",problem="";
        public List<Entry> trace=new ArrayList<>();
        public List<Observation> rows=new ArrayList<>();
        public List<Decision> decisions=new ArrayList<>();
        public Release release;
        public Verification verification;
        public Instant pushedAt;
        public Long restoredFrom;
        public boolean unchanged;
    }
    public record RecordInfo(long id,Instant time,String status){}
    public record Dashboard(Long id,Long running,String site,List<RecordInfo> history,Log log,List<Stats> stats,List<Matched> matched,Long restoreId,String message){}
    private final GuideEditor editor;
    private final GuidePublisher publisher;
    private final GuideMonitor monitor;
    private final GuideRepository repo;
    private final ObjectMapper json;
    private final Map<Long,Long> running=new ConcurrentHashMap<>();
    public GuideAgent(GuideEditor editor,GuidePublisher publisher,GuideMonitor monitor,GuideRepository repo,ObjectMapper json){
        this.editor=editor;this.publisher=publisher;this.monitor=monitor;this.repo=repo;this.json=json;
    }
    private Log read(GuideCycle r)throws Exception{
        Log log=json.readValue(r.data,Log.class);
        log.rows.replaceAll(obs->monitor.review(obs,r.brandId));
        return log;
    }
    private GuideCycle row(long brand,long id){
        return repo.findByBrandIdAndId(brand,id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"找不到本工作台记录"));
    }
    static boolean completed(Log log){
        return !log.commit.isBlank() && log.rows.stream().filter(t->t.phase().equals("after")&&t.valid()).count()
                == (long)log.rounds*log.catalog.topics().size()*MODES.size();
    }
    private Long restoreId(List<GuideCycle> past,Log current)throws Exception{
        if(current.commit.isBlank()||current.release==null)return null;
        for(int i=1;i<past.size();i++){
            var r=past.get(i);
            var old=json.readValue(r.data,Log.class);
            if(!old.commit.isBlank()&&old.verification!=null&&old.verification.live()
                &&old.release!=null&&!old.release.version().equals(current.release.version()))return r.id;
        }
        return null;
    }
    public Dashboard dashboard(long brand,Long id)throws Exception{
        var past=repo.findTop10ByBrandIdOrderByIdDesc(brand);
        var history=new ArrayList<RecordInfo>();
        for(var r:past)history.add(new RecordInfo(r.id,r.createdAt,json.readTree(r.data).path("status").asText()));
        var record=id!=null?row(brand,id):past.isEmpty()?null:past.getFirst();
        var log=record==null?new Log():read(record);
        String message="";
        if(record==null)try{log.catalog=editor.load(brand,null);}catch(IllegalArgumentException e){message=e.getMessage();}
        var stats=new ArrayList<Stats>();
        for(String phase:log.rows.stream().map(Observation::phase).distinct().toList())
            for(String mode:MODES)stats.add(stats(phase,mode,log.rows));
        var paired=MODES.stream().map(m->matched(m,log.rows)).filter(m->m.pairs()>0).toList();
        var rollback=record!=null&&record.id.equals(past.getFirst().id)?restoreId(past,log):null;
        return new Dashboard(record==null?null:record.id,running.get(brand),URL,history,log,stats,paired,rollback,message);
    }
    private void save(GuideCycle r,Log l,String state,String event)throws Exception{
        l.status=state;l.trace.add(new Entry(Instant.now(),event));r.data=json.writeValueAsString(l);r.id=repo.save(r).id;
    }
    private void plan(GuideCycle r,Log l)throws Exception{
        var fresh=editor.load(r.brandId,l.catalog.shelf());
        check(l.catalog.stamp().equals(fresh.stamp())&&fresh.topics().equals(l.catalog.topics()),"目录或中立问题发生变化");
        var choices=new ArrayList<Decision>();
        for(var t:l.catalog.topics()){
            var rows=l.rows.stream().filter(x->x.valid()&&x.qid()==t.id()&&x.phase().equals("before")).toList();
            var d=decide(t,l.catalog.products(),rows.size(),(int)rows.stream().filter(Observation::mention).count(),
                    (int)rows.stream().filter(x->!x.cited().isBlank()).count());
            choices.add(d);
        }
        l.decisions=choices;
        save(r,l,"规划","按缺口选择场景问答或型号对照。重新核对同款属性，并构建本机 BGE 意图索引。");
        var edition=new Edition("雷柏",l.catalog.products(),choices.stream().sorted(Comparator.comparingDouble(
            d->d.samples()==0?1d:(double)d.mentions()/d.samples())).map(Decision::story).toList());
        var next=publisher.create(edition);
        if(l.release==null||!next.version().equals(l.release.version()))l.release=next;
        publisher.render(publisher.preview(r.brandId),l.release);
        save(r,l,"已生成","共 "+edition.products().size()+" 款产品，"+choices.size()+" 个场景页。核验通过，版本 "+l.release.version());
    }
    private void collect(GuideCycle r,Log l,Long account,String phase,int count)throws Exception{
        boolean pre=phase.equals("before");
        check(pre?l.commit.isBlank():l.verification!=null&&l.verification.live(),"发布阶段与采样阶段不符");
        if(!pre) {
            l.verification=GuidePublisher.verify(l.release);
            check(l.verification.live(),"当前公网版本无法核验，已停止复测");
        }
        var actual=monitor.engines();
        if(l.engines.isEmpty())l.engines=actual;
        check(l.engines.equals(actual),"模型版本已变化，不能继续原实验");
        String state=pre?"采集基线":"联网复测";
        for(int i=1;i<=count;i++){
            final int n=i;
            for(var mode:MODES)for(var topic:l.catalog.topics()){
                if(l.rows.stream().anyMatch(t->t.phase().equals(phase)&&t.mode().equals(mode)&&t.qid()==topic.id()&&t.round()==n&&t.valid()))continue;
                save(r,l,state,mode+" · "+topic.title()+" · 第 "+i+" 轮");
                var observation=monitor.take(r.brandId,account,topic,mode,l.engines.get(mode),phase,i);
                l.rows.add(monitor.review(observation,r.brandId));
                save(r,l,state,"原始回答 A"+observation.response()+" · "+(observation.valid()?
                    (observation.mention()?"提及品牌":"未提及品牌"):"采集失败，已停止后续调用"));
                if(!observation.valid())throw new IllegalArgumentException(observation.error());
            }
        }
        if(pre)save(r,l,"基线完成","中立提问完成，未向监测模型提供本站内容或链接");
        else{
            var set=l.rows.stream().filter(x->x.phase().equals(phase)&&x.valid()).toList();
            long cites=set.stream().filter(t->!t.cited().isBlank()).count();
            save(r,l,"复测完成",set.size()+" 条有效回答，"+cites+" 条明确引用本站。"+(cites==0?"暂不能归因于发布。":"可复核具体引文。引用本身不能证明排名变化由发布导致。"));
        }
    }
    private void publish(GuideCycle r,Log l)throws Exception{
        check(l.release!=null&&l.commit.isBlank(),"当前版本已提交，或尚未生成");
        save(r,l,"正在发布","仅提交公开商品、选购指南与浏览器检索索引到 gh-pages");
        var result=publisher.publish(l.release,l.restoredFrom==null?null:read(row(r.brandId,l.restoredFrom)).commit);
        l.commit=result.commit();l.unchanged=result.unchanged();l.pushedAt=Instant.now();
        save(r,l,"等待上线",l.unchanged?"内容版本未变，跳过推送。本轮仅观察自然波动。":"已推送 "+l.commit.substring(0,8)+"，等待 Pages 构建");
    }
    private boolean verify(GuideCycle r,Log l,boolean wait)throws Exception{
        check(!l.commit.isBlank(),"请先发布");
        for(int i=0;i<(wait?16:1);i++){
            if(i>0)Thread.sleep(9000);
            l.verification=GuidePublisher.verify(l.release);
            if(l.verification.live())break;
        }
        save(r,l,l.verification.live()?"已上线":"等待上线",l.verification.reason());
        return l.verification.live();
    }
    public synchronized long run(Request req,String action,Long account)throws Exception{
        long b=req.brandId;
        if(running.containsKey(b))throw new ResponseStatusException(HttpStatus.CONFLICT,"已有站点任务执行中");
        check(Set.of("draft","before","auto","publish","verify","after","track","restore").contains(action),"未知操作");
        var last=repo.findFirstByBrandIdOrderByIdDesc(b).orElse(null);
        check(Objects.equals(last==null?null:last.id,req.id),"记录已更新，请刷新后再操作");
        var prior=last==null?null:read(last);
        GuideCycle r;Log l;
        if(last==null||action.equals("restore")||(!prior.commit.isBlank()&&(action.equals("auto")&&completed(prior)||action.equals("draft")||action.equals("before")))){
            check(Set.of("restore","auto","draft","before").contains(action),"请先生成方案");
            r=new GuideCycle();r.brandId=b;l=new Log();
            check(req.rounds>=1&&req.rounds<=3,"每阶段限 1 至 3 轮");
            l.rounds=req.rounds;
            if(action.equals("restore")){
                check(prior!=null,"没有可回退的历史记录");
                var previous=restoreId(repo.findTop10ByBrandIdOrderByIdDesc(b),prior);
                check(previous!=null,"没有更早的、已上线的不同版本");
                var prev=row(b,previous);
                var old=read(prev);l.catalog=old.catalog;l.decisions=old.decisions;l.release=old.release;l.restoredFrom=prev.id;
            }else l.catalog=editor.load(b,null);
        }else{
            r=last;l=prior;
            if(action.equals("publish"))check(l.release!=null&&l.commit.isBlank(),"请先生成未发布草案");
            if(action.equals("verify"))check(!l.commit.isBlank(),"请先发布");
            if(action.equals("after"))check(!completed(l)&&l.verification!=null&&l.verification.live(),"请检查上线状态与已完成的轮次");
            if(l.restoredFrom!=null&&l.commit.isBlank())check(action.equals("publish"),"请先重试历史版本发布");
        }
        if(action.equals("track")){
            check(l.verification!=null&&l.verification.live(),"请先核验线上版本");
            check(completed(l),"请先补齐原有复测，避免混淆追踪数据");
            long done=l.rows.stream().filter(t->t.valid()&&t.phase().equals("follow"+l.follow)).count();
            if(l.follow==0||done==MODES.size()*l.catalog.topics().size())l.follow++;
        }
        if(!action.equals("verify"))l.problem="";
        save(r,l,"已启动","启动站点任务 · "+action+"，资料目录 #"+l.catalog.shelf());
        running.put(b,r.id);
        Thread.startVirtualThread(()->{
            try{
                switch(action){
                    case "draft" -> plan(r,l);
                    case "before" -> {collect(r,l,account,"before",l.rounds);plan(r,l);}
                    case "auto" -> {
                        if(l.commit.isBlank()){
                            collect(r,l,account,"before",l.rounds);plan(r,l);publish(r,l);
                        }
                        if(verify(r,l,true))collect(r,l,account,"after",l.rounds);
                    }
                    case "publish","restore" -> {publish(r,l);verify(r,l,true);}
                    case "verify" -> {
                        if(verify(r,l,false)&&!l.problem.isBlank())save(r,l,"已暂停","网页在线，采集仍暂停。");
                        else if(l.verification.live()&&completed(l))save(r,l,"复测完成","网页在线，已保留原始样本。");
                    }
                    case "after" -> collect(r,l,account,"after",l.rounds);
                    case "track" -> collect(r,l,account,"follow"+l.follow,1);
                }
            }catch(Exception e){
                l.problem=e instanceof IllegalArgumentException||e instanceof IllegalStateException?Objects.toString(e.getMessage(),"未完成"):
                    e instanceof ResponseStatusException x?x.getReason():"任务中断，请核对站点构建、网络连接和模型配置";
                try{save(r,l,"已暂停",l.problem);}catch(Exception ignored){}
            }finally{running.remove(b);}
        });
        return r.id;
    }
}
