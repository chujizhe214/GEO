package com.geodemo.service;

import java.util.*;
import java.util.regex.Pattern;

import static com.geodemo.service.ResearchTools.Gap;

/** Decide how much to preselect. A request's scope is independent of the cross-platform cohort. */
final class ResearchBrief {
    private ResearchBrief() {}
    enum Scope { BRAND, PICK_ONE, REQUEST }

    private static final Pattern SPECIFIC = Pattern.compile(
        "(?i)(?:q|问题|题号|实验|任务|回答)\\s*[#＃]?\\s*\\d+|第[一二三四五六七八九十\\d]+题|复盘|查原文|核对原文|审核|跟进任务|对照实验");
    private static final Pattern PICK = Pattern.compile(
        "(?:选|挑|找|确定|推荐|锁定).{0,14}(?:一|1)(?:个|道|条).{0,8}(?:问题|题目|场景|方向|选题)|"
        +"(?:自己|自主|自动)(?:选题|挑选问题|选择最值得处理的问题)|只(?:分析|看|研究)(?:一|1)(?:题|个问题)");
    private static final Pattern MANY = Pattern.compile(
        "(?:[2-9]|[1-9]\\d+|两|[二三四五六七八九十几多])(?:个|道|条|项)|全部|所有|不要.{0,4}(?:选|挑)|别.{0,3}只");
    private static final Pattern VISIBILITY = Pattern.compile("(?i)提及|推荐率|推荐排名|曝光|可见度|可见性|能见度|排名|品牌表现|品牌影响力|GEO");
    private static final Pattern IMPROVE = Pattern.compile("提高|提升|增加|改善|优化|增长|策略|方案|多推荐|多提到|更多推荐|建议");

    static Scope scope(String prompt, boolean writing, boolean autonomy) {
        String q=prompt.replaceAll("\\s+","");
        if(SPECIFIC.matcher(q).find())return Scope.REQUEST;
        if(autonomy && !MANY.matcher(q).find() && PICK.matcher(q).find())return Scope.PICK_ONE;
        if(!writing && VISIBILITY.matcher(q).find() && IMPROVE.matcher(q).find()
                && !q.matches("(?i).*(引用来源|关键词|需求词|最近一条|原始回答|逐条|多轮|对比平台|平台对比|分别统计|证据编号|发布回执|盲测|同批|DeepSeek|千问|豆包|文心|元宝|近(?!30天)[0-9]+天).*"))
            return Scope.BRAND;
        return Scope.REQUEST;
    }

    record Summary(int questions,int measured,int samples,int mentions,int top3,List<Long> priorities) {}
    static Summary summarize(List<Gap> gaps) {
        // Rank by missed opportunities in this sample. A singleton is useful to investigate, not a trend.
        var priorities=gaps.stream().filter(g->g.samples()>=2 && g.mentioned()<g.samples())
                .sorted(Comparator.comparingInt((Gap g)->g.samples()-g.mentioned()).reversed()
                        .thenComparingDouble(g->(double)g.mentioned()/g.samples()).thenComparing(Gap::questionId))
                .limit(3).map(Gap::questionId).toList();
        return new Summary(gaps.size(),(int)gaps.stream().filter(g->g.samples()>0).count(),
                gaps.stream().mapToInt(Gap::samples).sum(),gaps.stream().mapToInt(Gap::mentioned).sum(),
                gaps.stream().mapToInt(Gap::top3).sum(),priorities);
    }

    record Page(long questionId,String title,String text,String url) {}
    record Site(long experiment,List<Page> pages,int before,int beforeMentions,int after,int afterMentions,
                int found,int cited,boolean complete,boolean unchanged) {}
    static Site published(GuideAgent.Dashboard dashboard) {
        var log=dashboard.log();
        if(dashboard.id()==null || log.commit.isBlank() || log.release==null
                || log.verification==null || !log.verification.live())return null;
        var pages=log.decisions.stream().map(d->new Page(d.questionId(),d.story().title(),d.story().summary(),
                dashboard.site()+"topics/"+d.story().slug()+"/")).toList();
        var pre=dashboard.stats().stream().filter(s->s.phase().equals("before")).toList();
        var post=dashboard.stats().stream().filter(s->s.phase().equals("after")).toList();
        int before=pre.stream().mapToInt(GuideMonitor.Stats::usable).sum();
        int after=post.stream().mapToInt(GuideMonitor.Stats::usable).sum();
        int expected=log.rounds*GuideMonitor.MODES.size()*log.catalog.topics().size();
        return new Site(dashboard.id(),pages,before,pre.stream().mapToInt(GuideMonitor.Stats::mentions).sum(),
                after,post.stream().mapToInt(GuideMonitor.Stats::mentions).sum(),
                post.stream().mapToInt(GuideMonitor.Stats::searchHits).sum(),
                post.stream().mapToInt(GuideMonitor.Stats::citations).sum(),
                before==expected && after==expected,log.unchanged);
    }
}
