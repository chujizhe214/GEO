package com.geodemo.repo;

import com.geodemo.domain.StrategyRevision;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StrategyRevisionRepository extends JpaRepository<StrategyRevision,Long> {
    List<StrategyRevision> findByBrandIdAndPlanIdOrderByIdDesc(Long brand, Long plan);
}
