package com.geodemo.config;

import com.geodemo.domain.*;
import com.geodemo.repo.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/** 只配置监测范围和内部工单入口，不预填回答、排名、引用、费用或文章。 */
@Component
@Profile("real")
@Order(10)
public class RealWorkspace implements CommandLineRunner {
    private final BrandRepository brands;
    private final QuestionRepository questions;
    private final ChannelRepository channels;

    public RealWorkspace(BrandRepository brands, QuestionRepository questions, ChannelRepository channels) {
        this.brands = brands;
        this.questions = questions;
        this.channels = channels;
    }

    @Transactional
    @Override
    public void run(String... args) {
        if (channels.count() == 0) channels.save(new Channel("自有渠道手动登记", "自有渠道", "自", 0, "未统计", 0, false, ""));
        if (brands.count() != 0) return;
        Brand brand = new Brand("小米汽车","新能源汽车","米","#fff0e5","#b44c00",0,0);
        brand.aliases = "小米SU7,小米 SU7,小米YU7,小米 YU7,Xiaomi SU7,Xiaomi YU7";
        brands.save(brand);
        for (String name : List.of("比亚迪","特斯拉","极氪","蔚来")) {
            Brand peer = new Brand(name,brand.industry,name.substring(0,1),brand.color,brand.ink,0,0);
            peer.competitorOf = brand.id;
            brands.save(peer);
        }
        for (String topic : List.of("在中国，预算二十万元左右，适合年轻人通勤的纯电轿车有哪些？",
                "在中国，预算二十五万元左右，适合家庭出行的纯电 SUV 有哪些？",
                "在中国，预算三十万元以内，适合长途自驾的纯电轿车有哪些？")) {
            var q = new MonitorQuestion(brand.id,topic+"请按推荐顺序列出五个候选，每项写明品牌、车型与一句理由。","购车决策",0,0,0,0);
            q.pendingCollection = true;
            q.engines = "";
            questions.save(q);
        }
    }
}
