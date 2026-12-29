package com.geodemo.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "brand")
public class Brand {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public String name;
    public String industry;
    public String website;
    // 非空表示仅属于指定工作台的竞品，不能作为账号授权的工作台。
    public Long competitorOf;
    public String avatar;
    public String color;
    public String ink;
    public int questions;
    public int sources;
    /** 逗号分隔的品牌别名，用于在回答中识别提及，例如「澄光,澄光生物科技」 */
    public String aliases;

    public Brand() {
    }

    public Brand(String name, String industry, String avatar, String color, String ink, int questions, int sources) {
        this.name = name;
        this.industry = industry;
        this.avatar = avatar;
        this.color = color;
        this.ink = ink;
        this.questions = questions;
        this.sources = sources;
    }
}
