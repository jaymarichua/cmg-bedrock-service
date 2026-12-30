package com.cmg.bedrock.application;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Behavioural settings for the AI workflows.
 *
 * @param fallbackEnabled when {@code true}, a failed model call degrades to a deterministic
 *     rule-based response flagged as such; when {@code false}, the caller receives HTTP 503
 * @param maxOutputTokens upper bound on tokens the model may generate per call
 * @param temperature sampling temperature; kept at zero by default for repeatable output
 */
@Validated
@ConfigurationProperties("cmg.ai")
public record AiProperties(
    @DefaultValue("true") boolean fallbackEnabled,
    @DefaultValue("1024") @Min(64) @Max(8192) int maxOutputTokens,
    @DefaultValue("0.0") @DecimalMin("0.0") @DecimalMax("1.0") double temperature) {}
