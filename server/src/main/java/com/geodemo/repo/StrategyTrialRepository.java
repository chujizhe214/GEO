package com.geodemo.repo;
import com.geodemo.domain.StrategyTrial;
import org.springframework.data.jpa.repository.*;
import java.util.*;

public interface StrategyTrialRepository extends JpaRepository<StrategyTrial,Long> {
    List<StrategyTrial> findTop30ByBrandIdAndPlanIdOrderByIdDesc(Long brand,Long plan);
    List<StrategyTrial> findByFinishedAtIsNull();
    List<StrategyTrial> findByBrandIdAndPlanIdAndDigestOrderByIdDesc(Long brand,Long plan,String digest);
    @Query("select t.question from StrategyTrial t where t.brandId=:brand")
    List<String> prompts(Long brand);
}
