package com.villaai.billing;

import com.villaai.provider.AiModel;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 金融级 BigDecimal 费用精确核算器（6 位小数，HALF_UP）。
 */
public final class CostCalculator {
    private static final BigDecimal ONE_MILLION = new BigDecimal("1000000");
    private static final BigDecimal TEN_THOUSAND = new BigDecimal("10000");

    private CostCalculator() {}

    public record CostPair(BigDecimal costCny, BigDecimal billedCny) {}

    public static CostPair calculateTokenCost(AiModel model, int promptTokens, int completionTokens) {
        BigDecimal inPrice = nvl(model.getInputPriceCny());
        BigDecimal outPrice = nvl(model.getOutputPriceCny());
        BigDecimal inCost = BigDecimal.valueOf(promptTokens)
                .multiply(inPrice)
                .divide(ONE_MILLION, 6, RoundingMode.HALF_UP);
        BigDecimal outCost = BigDecimal.valueOf(completionTokens)
                .multiply(outPrice)
                .divide(ONE_MILLION, 6, RoundingMode.HALF_UP);
        BigDecimal cost = inCost.add(outCost).setScale(6, RoundingMode.HALF_UP);
        BigDecimal multiplier = model.getDisplayMultiplier() != null ? model.getDisplayMultiplier() : BigDecimal.ONE;
        BigDecimal billed = cost.multiply(multiplier).setScale(6, RoundingMode.HALF_UP);
        return new CostPair(cost, billed);
    }

    public static CostPair calculateVideoApiCost(AiModel model, BigDecimal videoSeconds) {
        BigDecimal unit = nvl(model.getUnitPriceCny());
        BigDecimal cost;
        if ("PER_SECOND".equalsIgnoreCase(model.getBillingUnit())) {
            BigDecimal sec = videoSeconds != null && videoSeconds.compareTo(BigDecimal.ZERO) > 0
                    ? videoSeconds : new BigDecimal("5");
            cost = unit.multiply(sec).setScale(6, RoundingMode.HALF_UP);
        } else {
            cost = unit.setScale(6, RoundingMode.HALF_UP);
        }
        BigDecimal multiplier = model.getDisplayMultiplier() != null ? model.getDisplayMultiplier() : BigDecimal.ONE;
        BigDecimal billed = cost.multiply(multiplier).setScale(6, RoundingMode.HALF_UP);
        return new CostPair(cost, billed);
    }

    public static CostPair calculateTtsCost(BigDecimal pricePer10kChars, int chars, BigDecimal multiplier) {
        if (pricePer10kChars == null || chars <= 0) {
            return new CostPair(BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP));
        }
        BigDecimal cost = BigDecimal.valueOf(chars)
                .multiply(pricePer10kChars)
                .divide(TEN_THOUSAND, 6, RoundingMode.HALF_UP);
        BigDecimal mult = multiplier != null ? multiplier : BigDecimal.ONE;
        return new CostPair(cost, cost.multiply(mult).setScale(6, RoundingMode.HALF_UP));
    }

    private static BigDecimal nvl(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
