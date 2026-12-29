package com.geodemo.repo;

import com.geodemo.domain.AgentExperiment;
import org.springframework.data.jpa.repository.*;
import java.util.*;

public interface AgentExperimentRepository extends JpaRepository<AgentExperiment,Long> {
    Optional<AgentExperiment> findByBrandIdAndId(Long brandId,Long id);
    List<AgentExperiment> findByFinishedAtIsNull();
    @Query("select t.question from AgentExperiment t where t.brandId=:brand and (t.learning=false or t.parentId is not null)")
    List<String> prompts(Long brand);

    @Query("select t from AgentExperiment t where t.brandId=:brand and t.digest=:digest and t.finishedAt is not null "+
            "and ((t.learning=true and t.action='FROZEN' and t.stageState='WAITING') or "+
            "(t.parentId is not null and t.independent=true and t.live=true and t.action in ('ACCEPT','REVERT','KEEP'))) order by t.id")
    List<AgentExperiment> feedback(Long brand,String digest);

    interface Summary {
        Long getId();
        Long getPlanId();
        Long getParentId();
        String getQuestion();
        String getAction();
        String getStageState();
        boolean isLive();
        boolean isLearning();
        int getRoundNo();
    }
    List<Summary> findTop60ByBrandIdOrderByIdDesc(Long brand);
    interface Rejection {
        Long getId();
        String getDraftHash();
    }
    List<Rejection> findByBrandIdAndActionOrderByIdDesc(Long brand,String action);
}
