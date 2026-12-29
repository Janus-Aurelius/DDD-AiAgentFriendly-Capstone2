/** Synthetic, single-SKU scenario evaluation. Money uses integer minor units. */
export function evaluateScenario(input) {
    const { context, baseline, response, constraints, spendMinor } = input;
    for (const value of [context.skuId, context.market, context.channel, context.horizon,
        baseline.version, response.version, constraints.evidenceRef]) {
        if (typeof value !== 'string' || !value.trim()) {
            throw new TypeError('Scope, model versions and constraint evidence are required');
        }
    }
    if (typeof context.currency !== 'string' || !/^[A-Z]{3}$/.test(context.currency)) {
        throw new TypeError('A three-letter currency code is required');
    }
    const amount = (value) => {
        if (!Number.isSafeInteger(value) || value < 0) {
            throw new RangeError('Expected a nonnegative safe integer');
        }
        return BigInt(value);
    };
    const spend = amount(spendMinor);
    const baselineUnits = amount(baseline.units);
    const unitRevenue = amount(baseline.netRevenuePerUnitMinor);
    const unitCost = amount(baseline.variableCostPerUnitMinor);
    const supply = amount(constraints.sellableUnits);
    const responseUnits = amount(response.unitsAtReferenceSpend);
    const referenceSpend = amount(response.referenceSpendMinor);
    const upliftCap = amount(response.maxIncrementalUnits);
    if (referenceSpend === 0n) {
        throw new RangeError('Reference spend must be positive');
    }

    const trace = {
        contractVersion: 1,
        context: { skuId: context.skuId, market: context.market, channel: context.channel,
            horizon: context.horizon, currency: context.currency },
        evidenceKind: 'SYNTHETIC_SCENARIO',
        forecastVersion: baseline.version,
        responseVersion: response.version,
        constraintEvidenceRef: constraints.evidenceRef,
        spendMinor
    };
    if (constraints.pimEligibility !== 'ELIGIBLE') {
        const reason = constraints.pimEligibility === 'WITHHELD' ? 'PRODUCT_WITHHELD' : 'ELIGIBILITY_UNAVAILABLE';
        return { ...trace, status: 'BLOCKED', reason };
    }

    const min = (a, b) => a < b ? a : b;
    const toNumber = (value) => {
        const converted = Number(value);
        if (!Number.isSafeInteger(converted)) {
            throw new RangeError('Scenario result exceeds the safe integer range');
        }
        return converted;
    };
    // Whole-unit uplift rounds down. The same supply cap applies to the counterfactual and campaign.
    const uplift = min(spend * responseUnits / referenceSpend, upliftCap);
    const counterfactual = min(baselineUnits, supply);
    const fulfilled = min(baselineUnits + uplift, supply);
    const incremental = fulfilled - counterfactual;
    const unitContribution = unitRevenue - unitCost;
    return {
        ...trace, status: 'EVALUATED',
        baselineFulfilledUnits: toNumber(counterfactual),
        fulfilledUnits: toNumber(fulfilled),
        incrementalUnits: toNumber(incremental),
        supplyLimited: fulfilled < baselineUnits + uplift,
        totalNetRevenueMinor: toNumber(fulfilled * unitRevenue),
        incrementalNetRevenueMinor: toNumber(incremental * unitRevenue),
        incrementalContributionAfterMarketingMinor: toNumber(incremental * unitContribution - spend)
    };
}
