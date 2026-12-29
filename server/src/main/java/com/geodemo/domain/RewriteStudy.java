package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
public class RewriteStudy {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    public Long brandId, publicationId, questionId, controlId;
    public String vehicle, model;
    public int topK, versions, calls, maxCalls;
    public Instant startedAt=Instant.now(), finishedAt;
    public String status="准备证据";
    @Column(columnDefinition="text") public String snapshot;
    @Column(length=600) public String outcome;
    public Long articleId;
    public Integer articleVersion;
}
