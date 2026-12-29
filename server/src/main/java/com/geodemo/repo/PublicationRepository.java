package com.geodemo.repo;

import com.geodemo.domain.Publication;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;

public interface PublicationRepository extends JpaRepository<Publication, Long> {
    Optional<Publication> findByArticleId(Long articleId);
    List<Publication> findByBrandIdOrderByIdDesc(Long brandId);
    List<Publication> findAllByOrderByIdDesc();
}
