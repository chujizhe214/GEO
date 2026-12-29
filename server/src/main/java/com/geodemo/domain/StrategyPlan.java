package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(uniqueConstraints=@UniqueConstraint(columnNames={"brand_id","study_id"}))
public class StrategyPlan {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(name="brand_id",nullable=false) public Long brandId;
    @Column(name="study_id",nullable=false) public Long studyId;
    public Instant createdAt=Instant.now();
    public String state="READY", digest;
    public Instant changedAt;
    public String reason;
    @Version public long revision;
    @Column(columnDefinition="text",nullable=false) public String snapshot;
}
