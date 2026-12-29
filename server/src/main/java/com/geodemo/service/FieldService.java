package com.geodemo.service;

import com.fasterxml.jackson.databind.*;
import com.geodemo.domain.*;
import com.geodemo.repo.*;
import jakarta.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

@Service
public class FieldService {
    final FieldRepository studies;
    final FieldArticle fieldArticle;
    final TopicFinder finder;
    final CollectionService collector;
    final MonitoringPlatforms platforms;
    final PromptResponseRepository answers;
    final CitationRepository refs;
    final LabService lab;
    final ObjectMapper json;
    final RewriteService rewrite;
    final RewriteRepository versions;
    final OrderRepository orders;
    final ArticleRepository articles;
    final TaskRepository tasks;
    final ExecutorService jobs=Executors.newSingleThreadExecutor();
    final Set<Long> busy=ConcurrentHashMap.newKeySet();
    public FieldService(FieldArticle fieldArticle,FieldRepository studies,TopicFinder finder,CollectionService collector,MonitoringPlatforms platforms,
             PromptResponseRepository answers,CitationRepository refs,LabService lab,ObjectMapper json,
             RewriteService rewrite,RewriteRepository versions,OrderRepository orders,ArticleRepository articles,TaskRepository tasks) {
        this.fieldArticle=fieldArticle;
        this.orders=orders;this.articles=articles;this.tasks=tasks;
        this.studies=studies; this.finder=finder; this.collector=collector; this.platforms=platforms;
        this.answers=answers; this.refs=refs; this.lab=lab; this.json=json; this.rewrite=rewrite; this.versions=versions;
    }
    @PostConstruct void recover(){
        for (var r:studies.findByRunningTrue()) {r.running=false;r.status="中断，未自动重试";studies.save(r);}
    }
    @PreDestroy void close(){jobs.shutdownNow();}

    public record Row(Long id,Long q,String stage,int pass,String mode,String model,Instant at,
                      String error,boolean mentioned,Integer rank,String line,int links,int cited,List<String> matched) {}
    public record Candidate(Long id,TopicFinder.Topic topic) {}
    public static class Log {
        public List<String> audit=new ArrayList<>(),aliases=new ArrayList<>();
        public List<Candidate> topics=new ArrayList<>();
        public List<Row> rows=new ArrayList<>();
        public List<Row> carRows=new ArrayList<>();
        public String controlText;
        public String proof,receipt;
        public String carUrl, carHash, forumTitle, forumListing;
        public Instant carVerifiedAt;
        public boolean pageVerified;
    }
    public record Input(Long brandId,Long id,Long controlId,Long publicationId,List<String> modes,String action,int rounds,Long orderId,String deploymentId,String carUrl,JsonNode forumProof) {}
    // Preserve the original scoring in storage and display both epochs under one auditable rule.
    public List<JsonNode> list(Long brand) throws java.io.IOException {
        var result=new ArrayList<JsonNode>();
        var aliases=CollectionService.aliasesOf(lab.brands().findById(brand).orElseThrow());
        for(var run:studies.findTop8ByBrandIdOrderByIdDesc(brand)) {
            com.fasterxml.jackson.databind.node.ObjectNode item=json.valueToTree(run);
            var view=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(run.snapshot);
            var rows=json.createArrayNode();
            rows.addAll(view.withArray("rows"));
            rows.addAll(view.withArray("carRows"));
            List<Long> ids=new ArrayList<>();
            rows.forEach(a->ids.add(a.path("id").asLong()));
            Map<Long,PromptResponse> raw=new HashMap<>();
            answers.findAllById(ids).stream().filter(a->brand.equals(a.brandId)).forEach(a->raw.put(a.id,a));
            for (var node:rows) {
                var row=(com.fasterxml.jackson.databind.node.ObjectNode)node;
                var a=raw.get(row.path("id").asLong());
                if(a==null || a.demoSeed || !a.succeeded()) {
                    if(!row.hasNonNull("error"))row.put("error","原始记录当前不可核验");
                    continue;
                }
                var observation=assess(a,aliases);
                row.put("recordedMention",row.path("mentioned").asBoolean());
                row.put("recordedRank",row.path("rank").asInt());
                row.put("mentioned",observation.answer().mentioned());
                row.put("rank",observation.answer().rank());
                row.put("line",observation.rankLine());
                row.put("vehicle",a.rawAnswer.toUpperCase(Locale.ROOT).contains("YU7"));
            }
            if (view.hasNonNull("carVerifiedAt")) {
                var time=Instant.parse(view.path("carVerifiedAt").asText());
                var links=refs.findByBrandIdAndResponseIdInAndOrigin(brand,ids,"CITED");
                Set<Long> cited=new HashSet<>();
                for(var c:links) if(AttributionService.samePage(view.path("carUrl").asText(),c.url)) cited.add(c.responseId);
                for (var n:rows) if (!n.hasNonNull("error") && Instant.parse(n.path("at").asText()).isAfter(time))
                    ((com.fasterxml.jackson.databind.node.ObjectNode)n).put("carCited",cited.contains(n.path("id").asLong()));
            }
            view.set("reviewAliases",json.valueToTree(aliases));
            item.put("snapshot",json.writeValueAsString(view));
            result.add(item);
        }
        return result;
    }
    public Object review(Long brand,long studyId) throws java.io.IOException {
        var item=list(brand).stream().filter(r->r.path("id").asLong()==studyId).findFirst()
                .orElseThrow(()->new IllegalArgumentException("没有该项近期公网实验"));
        var log=json.readTree(item.path("snapshot").asText());
        var report=new LinkedHashMap<String,Object>();
        report.put("studyId",studyId);report.put("selectedQ",item.path("selected"));
        report.put("controlQ",item.path("control"));report.put("localRewriteId",item.path("rewriteId"));
        report.put("topic",log.path("topics"));report.put("controlText",log.path("controlText"));
        report.put("url",item.path("url"));report.put("pageVerified",log.path("pageVerified"));report.put("check",log.path("proof"));
        var observations=new ArrayList<JsonNode>();
        int follow=0,exact=0;
        for (var a:log.path("rows")) {
            if (!Set.of("deepseek-web","qwen-native").contains(a.path("mode").asText()) ||
                    a.path("stage").asText().equals("初筛") || a.hasNonNull("error")) continue;
            var result=json.createObjectNode();
            for (String key:List.of("id","stage","q","mode","model","mentioned","rank","vehicle","line","matched","carCited")) result.set(key,a.path(key));
            observations.add(result);
            if (a.path("stage").asText().equals("发布后") && a.path("q").asLong()==item.path("selected").asLong()) {
                follow++;
                for(var origin:a.path("matched")) if(origin.asText().equals("CITED")) { exact++; break; }
            }
        }
        report.put("observations",observations);
        if(!log.path("carRows").isEmpty() || log.hasNonNull("carUrl")) {
            var car=new ArrayList<JsonNode>();
            for(var row:log.path("carRows")) if(!row.hasNonNull("error"))car.add(row);
            report.put("carVerified",compare(car,item.path("selected").asLong(),item.path("control").asLong()));
            var followups=car.stream().filter(a->a.hasNonNull("carCited") && a.path("q").equals(item.path("selected"))).toList();
            report.put("carChannel",Map.of("url",log.path("carUrl"),"verifiedAt",log.path("carVerifiedAt"),
                    "followups",followups.size(),"cited",followups.stream().filter(a->a.path("carCited").asBoolean()).count()));
        }
        report.put("verified",compare(observations,item.path("selected").asLong(),item.path("control").asLong()));
        String action=follow==0?"还没有有效的联网复测。":
                !log.path("pageVerified").asBoolean()?"先解决公开页访问，正文可读前暂停继续改稿。":
                exact==0?"先核实搜索引擎是否收录，尚无明确引用。":"回查回答中标注本站的句子，新增未见问题复测。";
        report.put("summary","目标问题联网复测 "+follow+" 条，其中明确引用本站 "+exact+" 条。"+action);
        return report;
    }
    static String compare(List<JsonNode> observations,long question,long control) {
        var lines=new ArrayList<String>();
        for(long id:List.of(question,control)) {
            lines.add((id==question?"目标题 Q":"对照题 Q")+id);
            for(String mode:List.of("deepseek-web","qwen-native")) {
                var byMode=observations.stream().filter(a->a.path("q").asLong()==id && mode.equals(a.path("mode").asText())).toList();
                for(String model:byMode.stream().map(a->a.path("model").asText()).distinct().toList()) {
                    lines.add(mode.equals("qwen-native")?"千问百炼 · "+model:"DeepSeek 联网 · "+model);
                    for(String stage:List.of("发布前","发布后")) {
                        var rows=byMode.stream().filter(a->model.equals(a.path("model").asText()) && stage.equals(a.path("stage").asText())).toList();
                        if(rows.isEmpty()){lines.add(stage+"无有效回答");continue;}
                        var ranks=rows.stream().filter(a->a.hasNonNull("rank")).map(a->a.path("rank").asText()).toList();
                        lines.add(stage+"　品牌 "+rows.stream().filter(a->a.path("mentioned").asBoolean()).count()+"/"+rows.size()
                                +"　YU7 "+rows.stream().filter(a->a.path("vehicle").asBoolean()).count()+"/"+rows.size()
                                +"　"+(ranks.isEmpty()?"没有明确位次":"位次 "+String.join("、",ranks))
                                +"　("+String.join("、",rows.stream().map(a->"A"+a.path("id").asText()).toList())+")");
                    }
                }
            }
        }
        return String.join("\n",lines);
    }

    static RewriteService.Score assess(PromptResponse a,List<String> aliases) {
        String text=Objects.toString(a.rawAnswer,"");
        var raw=new LabService.Arm(List.of(),text,AnswerAnalyzer.analyze(text,aliases).mentioned,
                a.mentionRank,List.of(),List.of(),false,false);
        return RewriteService.measure(0,0,null,raw,false,aliases);
    }
    private void save(FieldStudy r, Log log,String msg) {
        log.audit.add(msg);r.status=msg;r.snapshot=json.valueToTree(log).toString();studies.save(r);
    }
    static void require(boolean ok,String msg) {
        if(!ok) throw new ResponseStatusException(HttpStatus.CONFLICT,msg);
    }
    public synchronized Long run(Input in,Long actor) throws Exception {
        var brand=lab.brands().findById(in.brandId).orElseThrow();
        require(brand.name.contains("小米"),"当前选题器面向小米汽车");
        require(!busy.contains(brand.id),"正在采集");
        FieldStudy r;
        Log log;
        if ("discover".equals(in.action)) {
            var control=lab.questions().findById(in.controlId).filter(x->brand.id.equals(x.brandId)).orElseThrow();
            var page=lab.publications().findById(in.publicationId).filter(x->brand.id.equals(x.brandId)).orElseThrow();
            require(page.body.toUpperCase(Locale.ROOT).contains("YU7") && !control.text.toUpperCase(Locale.ROOT).contains("SUV")
                && !AnswerAnalyzer.analyze(control.text,CollectionService.aliasesOf(brand)).mentioned,"请指定含 YU7 的原稿及无关中立对照题");
            r=new FieldStudy();r.brandId=brand.id;r.control=in.controlId;r.publicationId=page.id;
            log=new Log();log.controlText=control.text;log.aliases=CollectionService.aliasesOf(brand);
            platforms.select(List.of("deepseek-web"));
        } else {
            require(in.id!=null,"请选择现场实验");
            r=studies.findByIdAndBrandId(in.id,brand.id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
            log=json.readValue(r.snapshot,Log.class);
            require(r.selected!=null,"没有合格的问题");
            validate(in,r,log);
        }
        busy.add(brand.id);
        r.running=true;
        try {
            save(r,log,"开始执行 "+in.action);
            jobs.submit(()->{
                String status="已完成";
                try {
                    if ("discover".equals(in.action)) discover(r,log,actor);
                    else next(in,r,log,actor);
                } catch(Exception e) {
                    status=e instanceof ResponseStatusException ex?ex.getReason():
                            e instanceof IllegalArgumentException ? ResearchTools.clip(Objects.toString(e.getMessage(),"参数错误"),300)
                            :"操作中断 · "+e.getClass().getSimpleName()+"，请检查本轮最后步骤";
                } finally {
                    r.running=false;
                    try {save(r,log,status);}finally{busy.remove(brand.id);}
                }
            });
            return r.id;
        } catch(RuntimeException e) {busy.remove(brand.id);throw e;}
    }

    static Long choose(List<Candidate> topics,List<Row> rows) {
        // Fixed sample sizes and a predeclared threshold keep missing probes out of the low-mention set.
        return topics.stream().filter(t->samples(t,rows).size()==3)
                .filter(t->samples(t,rows).stream().filter(Row::mentioned).count()<=1)
                .min(Comparator.comparingLong((Candidate t)->samples(t,rows).stream().filter(Row::mentioned).count())
                        .thenComparingDouble(t->samples(t,rows).stream().mapToDouble(a->a.rank==null?0:1.0/a.rank).sum())
                        .thenComparing(Candidate::id)).map(Candidate::id).orElse(null);
    }
    static List<Row> samples(Candidate t,List<Row> rows) {
        return rows.stream().filter(a->a.stage.equals("初筛") && a.q.equals(t.id) && a.error==null).toList();
    }
    void discover(FieldStudy r,Log log,Long actor) throws Exception {
        save(r,log,"读取公开选车求助帖并提炼需求");
        var existing=lab.questions().findByBrandIdOrderByIdAsc(r.brandId);
        for(var topic:finder.discover(log.audit)) {
            var q=existing.stream().filter(x->x.text.equals(topic.prompt())).findFirst().orElseGet(()->{
                var item=new MonitorQuestion(r.brandId,topic.prompt(),"公开求助 · 中立转述",0,0,0,0);
                item.engines="";item.pendingCollection=true;
                return lab.questions().save(item);
            });
            log.topics.add(new Candidate(q.id,topic));
        }
        for(int i=1;i<=3;i++) probe(r,log,actor,false,log.topics.stream().map(Candidate::id).toList(),"初筛",i,List.of("deepseek-web"));
        r.selected=choose(log.topics,log.rows);
        if (r.selected==null) throw new IllegalArgumentException("未找到三次有效回答且至多提及一次的题目，保留全部结果");
        save(r,log,"选中 Q"+r.selected+"，三次有效联网样本中提及不超过一次；初筛不并入发布前基线");
    }
    static final List<String> CAR_MODES=List.of("deepseek-web","qwen-native");

    // Accept three complete batches in chronological order, without filtering on the answers.
    static void checkCarBatch(FieldStudy study, Log log, List<PromptResponse> batch, Instant since, Map<String,String> models) {
        var prompts=Map.of(study.selected,log.topics.stream().filter(t->t.id.equals(study.selected)).findFirst().orElseThrow().topic.prompt(),
                study.control,log.controlText);
        var seen=new HashSet<String>();
        require(batch.size()==4 && batch.getFirst().batchKey!=null,"每轮应有两道题和两个联网平台");
        for (var a:batch) {
            require(study.brandId.equals(a.brandId) && !a.demoSeed && a.collectedAt.isAfter(since)
                    && batch.getFirst().batchKey.equals(a.batchKey) && prompts.containsKey(a.questionId)
                    && prompts.get(a.questionId).equals(a.promptText) && CAR_MODES.contains(a.modeKey)
                    && a.model!=null && a.model.equals(models.get(a.modeKey)) && seen.add(a.modeKey+"-"+a.questionId),
                    "最近三批数据与锁定的题目、模型、时间或采集方式不符");
        }
    }

    void lockCarBatches(FieldStudy study,Log log,boolean after) {
        var latest=platforms.batches(study.brandId).stream().limit(3).toList().reversed();
        require(latest.size()==3,"需要三批完整联网采集");
        var models=new HashMap<String,String>();
        for(var target:platforms.select(CAR_MODES)) models.put(target.choice().id(),target.choice().model());
        var last=after?log.carVerifiedAt:log.rows.stream().map(Row::at).max(Instant::compareTo).orElse(study.registeredAt);
        var baseline=new ArrayList<Row>();
        int pass=0;
        for (var batch:latest) {
            checkCarBatch(study,log,batch.rows(),last,models);
            pass++;
            for(var a:batch.rows()) {
                if(after) require(log.carRows.stream().anyMatch(b->b.stage.equals("发布前") && b.q.equals(a.questionId)
                        && b.error==null && b.mode.equals(a.modeKey) && b.model.equals(a.model)),"无同条件发稿前回答");
                baseline.add(observe(a,log,after?"发布后":"发布前",pass,after?log.carUrl:null));
                if(a.collectedAt.isAfter(last))last=a.collectedAt;
            }
        }
        log.carRows.addAll(baseline);
        log.audit.add("独立发布实验锁定三轮"+(after?"发稿后":"发稿前")+"记录，共 "+baseline.size()+" 条，未计入主站实验");
    }

    Row observe(PromptResponse a,Log log,String phase,int pass,String url) {
        var links=refs.findByResponseId(a.id);
        var matches=new ArrayList<String>();
        for(var link:links) if (url!=null && AttributionService.samePage(url,link.url)) matches.add(link.origin);
        var assessed=assess(a,log.aliases);
        return new Row(a.id,a.questionId,phase,pass,a.modeKey,a.model,a.collectedAt,
                a.succeeded()?null:Objects.toString(a.effectiveError(),"无有效回答"),assessed.answer().mentioned(),
                assessed.answer().rank(),assessed.rankLine(),links.size(),(int)links.stream().filter(c->"CITED".equals(c.origin)).count(),matches);
    }

    @SuppressWarnings("unchecked")
    void probe(FieldStudy r,Log log,Long actor,boolean car,List<Long> ids,String phase,int pass,List<String> modes) {
        if(Thread.currentThread().isInterrupted()) throw new CancellationException();
        save(r,log,phase+" · 第 "+pass+" 轮 · "+String.join("、",modes));
        var result=collector.collect(r.brandId,actor,ids,modes,ids.size());
        for(var detail:(List<Map<String,Object>>)result.get("details")) {
            var a=answers.findById(((Number)detail.get("responseId")).longValue()).orElseThrow();
            (car?log.carRows:log.rows).add(observe(a,log,phase,pass,car?log.carUrl:r.url));
        }
        save(r,log,phase+" · 第 "+pass+" 轮已保存");
    }
    void validate(Input in,FieldStudy r,Log log) {
        require(in.action!=null && Set.of("rewrite","before","after","verify","car","carBaseline","carAfter","forum","forumBatches").contains(in.action),"未知操作");
        if ("forum".equals(in.action)) {
            require(log.carUrl==null && !log.carRows.isEmpty() && in.forumProof!=null
                    && in.forumProof.isObject(),"请提供本次论坛核验记录，已有链接不允许覆盖");
            return;
        }
        if ("forumBatches".equals(in.action)) {
            require(log.forumTitle!=null && log.carVerifiedAt!=null && log.carRows.stream().noneMatch(a->a.stage.equals("发布后")),
                    "缺少已核验的论坛主帖或已经导入后测");
            return;
        }
        if ("carBaseline".equals(in.action)) {
            require(r.registeredAt!=null && log.carUrl==null && log.carRows.isEmpty(),"第二次发布实验已锁定或主实验未登记");
            return;
        }
        if ("carAfter".equals(in.action)) {
            require(log.carUrl!=null && log.carVerifiedAt!=null && log.carHash!=null,"公开正文尚未核验，不允许启动后测");
            require(in.rounds>=1 && in.rounds<=5 && in.modes!=null && in.modes.size()==2 && in.modes.containsAll(CAR_MODES),
                    "需同时复测 DeepSeek 与千问联网模式");
            for(var target:platforms.select(CAR_MODES)) for(var q:List.of(r.selected,r.control))
                require(log.carRows.stream().anyMatch(a->a.stage.equals("发布前") && a.q.equals(q) && a.error==null
                        && a.mode.equals(target.choice().id()) && a.model.equals(target.choice().model()) && a.at.isBefore(log.carVerifiedAt)),
                        "缺少可对比的发稿前样本");
            return;
        }
        if ("car".equals(in.action)) {
            require(r.orderId!=null && r.articleId!=null && r.registeredAt!=null,"请先登记主实验工单");
            require(log.carUrl==null && CarChannel.canonical(in.carUrl)!=null,"请填写新的车家号文章链接。已核验的链接不能覆盖");
            return;
        }
        if ("verify".equals(in.action)) {
            require((r.orderId==null || r.orderId.equals(in.orderId)) && in.orderId!=null && r.rewriteId!=null,"请选择已登记的工单");
            require(log.rows.stream().anyMatch(a->a.stage.equals("发布前") && a.error==null && a.q.equals(r.selected)),"缺少发布前基线");
            return;
        }
        if("rewrite".equals(in.action)) {
            require(r.rewriteId==null,"已有改写记录");
            return;
        }
        require(in.rounds>=1 && in.rounds<=5 && in.modes!=null && !in.modes.isEmpty(),"请选择模型和 1–5 轮");
        require("after".equals(in.action)==(r.registeredAt!=null),"请先核对发布状态");
        var selection=platforms.select(in.modes);
        if("after".equals(in.action)) for(var target:selection)
            for(var q:List.of(r.selected,r.control)) require(log.rows.stream().anyMatch(a->a.stage.equals("发布前")
                    && a.q.equals(q) && a.mode.equals(target.choice().id()) && a.model.equals(target.choice().model()) && a.error==null),
                    "该模型没有同题发布前基线");
    }
    static boolean acceptableSite(String url) {
        if (url==null || !url.matches("https://[a-z0-9-]+(?:\\.[a-z0-9-]+)?\\.chatgpt\\.site/?")) return false;
        return url.length()<=225;
    }

    static String normalized(String text) {
        return text.replaceAll("\\s+|\\p{Z}","").replaceAll("\\[F\\d+]","");
    }

    void verify(FieldStudy r,Log log,Long orderId,String receipt) throws Exception {
        var revision=versions.findByIdAndBrandId(r.rewriteId,r.brandId).orElseThrow();
        var order=orders.findById(orderId).filter(o->o.brandId.equals(r.brandId) && o.articleId.equals(revision.articleId)
                && "已登记发布".equals(o.status)).orElseThrow(()->new IllegalArgumentException("工单与本次改写稿不一致"));
        var article=articles.findByIdAndBrandId(order.articleId,r.brandId).orElseThrow();
        require(Article.APPROVED.equals(article.status),"文章尚未通过审核");
        require(acceptableSite(order.publicationUrl),"仅允许核验独立的 ChatGPT Sites 首页");
        var time=order.resolvedAt.atZone(ZoneId.systemDefault()).toInstant();
        var baseline=log.rows.stream().filter(a->a.q.equals(r.selected) && a.stage.equals("发布前") && a.error==null).toList();
        require(!baseline.isEmpty() && log.rows.stream().noneMatch(a->a.stage.equals("发布前") && !a.at.isBefore(time)),
                "基线必须早于登记时间");
        log.pageVerified=false;
        try {
            var response=org.jsoup.Jsoup.connect(order.publicationUrl).userAgent("GEO-Research/1.0")
                    .timeout(15000).followRedirects(false).ignoreHttpErrors(true).maxBodySize(1000000).execute();
            log.proof="HTTP "+response.statusCode()+" · "+Instant.now();
            if (response.statusCode()==200) {
                var bytes=response.bodyAsBytes();
                var page=response.parse();
                var title=page.selectFirst("h1");
                var story=page.selectFirst("[data-article]");
                String expected=article.content.split("\n\n资料说明\n",2)[0];
                if (story!=null) story.select("sup").remove();
                log.pageVerified=title!=null && normalized(title.text()).equals(normalized(article.title))
                        && story!=null && normalized(story.text()).equals(normalized(expected));
                if (log.pageVerified) log.proof+=" · 标题与正文相符 · SHA-256 "+
                        HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
            }
        } catch(java.io.IOException e) { log.proof="读取失败 · "+e.getClass().getSimpleName()+" · "+Instant.now(); }
        if (!log.pageVerified) log.proof+=" · 未验证公开正文，不能确认可抓取或归因";
        log.audit.add(log.proof);
        if(log.receipt==null && receipt!=null && receipt.matches("appgdep_[a-zA-Z0-9_-]{10,90}"))
            log.receipt=receipt;
        require(log.pageVerified || log.receipt!=null,"匿名核验未通过，保留记录。请核对站点权限和真实部署回执");
        if(r.orderId!=null) return;
        var ids=baseline.stream().map(Row::id).sorted().toList();
        var task=tasks.findByBrandIdAndQuestionIdAndLastResponseId(r.brandId,r.selected,ids.getLast()).orElseGet(OptimizationTask::new);
        require(task.articleId==null || task.articleId.equals(article.id),"该基线已关联其他稿件");
        if(task.id==null) {
            task.brandId=r.brandId;task.questionId=r.selected;task.lastResponseId=ids.getLast();
            task.responseIds=new ArrayList<>(ids);task.owner=order.createdBy;
            task.question=log.topics.stream().filter(t->t.id.equals(r.selected)).findFirst().orElseThrow().topic.prompt();
            task.summary="公开问题实验 #"+r.id+" · 发布前锁定 "+ids.size()+" 条有效回答";
        }
        task.articleId=article.id;tasks.save(task);
        log.audit.add("已绑定审核稿 #"+article.id+" 和工单 #"+order.id+"，是否能取得正文单独核对");
        r.orderId=order.id;r.articleId=article.id;r.url=order.publicationUrl;r.registeredAt=time;
    }
    void next(Input in,FieldStudy r,Log log,Long actor) throws Exception {
        if ("carBaseline".equals(in.action)) {
            lockCarBatches(r,log,false);
            return;
        }
        if ("forumBatches".equals(in.action)) {
            lockCarBatches(r,log,true);
            return;
        }
        if ("forum".equals(in.action)) {
            var proof=json.treeToValue(in.forumProof,CarChannel.ForumProof.class);
            var approved=CarChannel.submission(fieldArticle.render(r.brandId,r.id));
            var hash=CarChannel.checkProof(proof,approved);
            require(log.carRows.stream().allMatch(a->a.at.isBefore(proof.checkedAt())),"核验时间早于基线结束");
            log.carHash=hash;
            log.carUrl=CarChannel.forum(proof.url());
            log.forumTitle=proof.title();
            log.forumListing=proof.listing();
            log.carVerifiedAt=proof.checkedAt();
            log.audit.add("汽车之家论坛 · 导入 Edge 未登录列表与正文核对记录，正文与审核稿相符 · "+log.carVerifiedAt+" · "+log.carUrl);
            return;
        }
        if ("car".equals(in.action)) {
            var html=fieldArticle.render(r.brandId,r.id);
            log.carHash=CarChannel.verify(in.carUrl,CarChannel.submission(html));
            log.carUrl=CarChannel.canonical(in.carUrl);
            log.carVerifiedAt=Instant.now();
            log.audit.add("车家号标题与审核稿正文核验通过 · "+log.carVerifiedAt+" · "+log.carUrl);
            return;
        }
        if ("verify".equals(in.action)) {
            verify(r,log,in.orderId,in.deploymentId);
            return;
        }
        if("rewrite".equals(in.action)) {
            r.rewriteId=rewrite.start(new RewriteService.Request(r.brandId,r.publicationId,r.selected,r.control,"YU7",3,4));
            save(r,log,"已启动三轮循证改写 #"+r.rewriteId);
            return;
        }
        String stage=in.action.equals("before")?"发布前":"发布后";
        boolean car="carAfter".equals(in.action);
        int n=(car?log.carRows:log.rows).stream().filter(a->stage.equals(a.stage)).mapToInt(Row::pass).max().orElse(0);
        for(int i=1;i<=in.rounds;i++) {
            var questions=lab.questions().findAllById(List.of(r.selected,r.control));
            require(questions.size()==2,"实验问题已被移除");
            for(var q:questions) {
                var locked=q.id.equals(r.control)?log.controlText:log.topics.stream().filter(t->t.id.equals(q.id)).findFirst().orElseThrow().topic.prompt();
                require(locked.equals(q.text),"采集问题发生变化，请重新立项");
            }
            probe(r,log,actor,car,List.of(r.selected,r.control),stage,n+i,in.modes);
        }
    }
}
