package com.geodemo.repo;
import com.geodemo.domain.StrategyPlan;
import org.springframework.data.jpa.repository.*;
import jakarta.persistence.LockModeType;
import java.util.*;

public interface StrategyPlanRepository extends JpaRepository<StrategyPlan,Long> {
    List<StrategyPlan> findByBrandIdOrderByIdDesc(Long brand);
    Optional<StrategyPlan> findByBrandIdAndStudyId(Long brand,Long study);
    Optional<StrategyPlan> findByBrandIdAndId(Long brand,Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from StrategyPlan p where p.id=:id and p.brandId=:brand")
    Optional<StrategyPlan> lock(Long brand,Long id);
}
