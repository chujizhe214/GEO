package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(indexes=@Index(name="idx_guide_brand",columnList="brand_id,id"))
public class GuideCycle {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(name="brand_id",nullable=false) public Long brandId;
    public Instant createdAt=Instant.now();
    @Column(columnDefinition="text",nullable=false) public String data;
}
