package com.geodemo.repo;

import com.geodemo.domain.GuideCycle;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface GuideRepository extends JpaRepository<GuideCycle,Long> {
    Optional<GuideCycle> findFirstByBrandIdOrderByIdDesc(Long brand);
    Optional<GuideCycle> findByBrandIdAndId(Long brand,Long id);
    List<GuideCycle> findTop10ByBrandIdOrderByIdDesc(Long brand);
}
