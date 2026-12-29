package com.geodemo.repo;

import com.geodemo.domain.Experiment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ExperimentRepository extends JpaRepository<Experiment, Long> {
    List<Experiment> findTop20ByBrandIdOrderByIdDesc(Long brand);
}
