package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
public class OptimizationStudy {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    public Long brandId;
    public Long questionId;
    public Long controlId;
    public Long publicationId;
    public Long repeatOf;
    public int maxRevisions;
    public int topK;
    public int modelCalls;
    public String model;
    public Instant startedAt=Instant.now();
    public Instant finishedAt;
    public String status="准备实验";
    @Column(length=600) public String stopReason;
    @Column(columnDefinition="text") public String snapshot;
}
