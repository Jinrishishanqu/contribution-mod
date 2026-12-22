package cn.contribution.industry.activity;

import cn.contribution.industry.BuiltInIndustry;

import java.util.Objects;

/** Stable personal activity measurement. Travel amounts use millionths of a block. */
public record ActivityRule(
        String key, BuiltInIndustry industry, ActivityGroup group, int unitSize, int unitValue) {
    public ActivityRule {
        Objects.requireNonNull(industry);
        Objects.requireNonNull(group);
        if (key.isEmpty() || key.length() > 96 || unitSize <= 0 || unitValue <= 0)
            throw new IllegalArgumentException("Invalid personal activity rule " + key);
    }
}
