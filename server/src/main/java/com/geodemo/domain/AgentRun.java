package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
public class AgentRun {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    public Long brandId;
    public Long accountId;
    public Long parentId;
    public Instant startedAt = Instant.now();
    public Instant finishedAt;
    public String model;
    public String status = "分析中";
    public int modelCalls;
    @Column(length=1000) public String prompt;
    @Column(columnDefinition="text") public String reply;
    @Column(columnDefinition="text") public String trace = "[]";
    @Column(columnDefinition="text") public String evidence = "{}";
    @Column(columnDefinition="text") public String draft;
    public boolean verified;
    @Column(columnDefinition="text") public String comparisons;
    public String analysisCheck;
    @Column(columnDefinition="text") public String decision;
    public Long questionId;
    public Long articleId;
    @Transient public String saveError;
    @Transient public Article article;
}
