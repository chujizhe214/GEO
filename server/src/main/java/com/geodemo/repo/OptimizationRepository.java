package com.geodemo.repo;

import com.geodemo.domain.OptimizationStudy;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface OptimizationRepository extends JpaRepository<OptimizationStudy,Long> {
    List<OptimizationStudy> findTop12ByBrandIdOrderByIdDesc(Long brandId);
    List<OptimizationStudy> findByFinishedAtIsNull();
}
