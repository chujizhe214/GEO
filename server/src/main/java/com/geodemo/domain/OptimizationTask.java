package com.geodemo.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.List;

@Entity
@Table(uniqueConstraints=@UniqueConstraint(columnNames={"brand_id","question_id","last_response_id"}))
public class OptimizationTask {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    @Column(name="brand_id",nullable=false) public Long brandId;
    @Column(name="question_id",nullable=false) public Long questionId;
    @Column(name="last_response_id",nullable=false) public Long lastResponseId;
    public String question;
    public String owner;
    public Instant createdAt = Instant.now();
    @ElementCollection(fetch=FetchType.EAGER)
    @OrderColumn(name="ordinal")
    public List<Long> responseIds;
    public String summary;
    public Long articleId;
    @Version public Long version;
}
