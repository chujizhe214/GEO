package com.geodemo.repo;
import com.geodemo.domain.FieldStudy;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface FieldRepository extends JpaRepository<FieldStudy,Long> {
    List<FieldStudy> findTop8ByBrandIdOrderByIdDesc(Long brand);
    Optional<FieldStudy> findByIdAndBrandId(Long id,Long brand);
    List<FieldStudy> findByRunningTrue();
}
