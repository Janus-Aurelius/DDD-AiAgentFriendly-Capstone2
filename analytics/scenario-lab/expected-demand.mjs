// Exact decimal form of the forecast transmitted as a JSON number.
function decimalRatio(value) {
    if (!Number.isFinite(value) || value < 0 || value > Number.MAX_SAFE_INTEGER) {
        throw new RangeError('Expected a finite nonnegative demand forecast within the supported range');
    }
    const [decimal, exponent = '0'] = value.toString().split('e');
    const [integer, fractional = ''] = decimal.split('.');
    const digits = BigInt(integer + fractional);
    const scale = fractional.length - Number(exponent);
    return scale < 0 ? [digits * 10n ** BigInt(-scale), 1n] : [digits, 10n ** BigInt(scale)];
}

export function expectedDemand({ units, spend, responseUnits, referenceSpend, upliftCap, supply,
    unitRevenue, unitCost, wholeUnitsRequired }) {
    const [unitsNumerator, unitsDenominator] = decimalRatio(units);
    // Use one denominator so the cap and any final floor are exact.
    const denominator = unitsDenominator * referenceSpend;
    const minimum = (a, b) => a < b ? a : b;
    const baselineDemand = unitsNumerator * referenceSpend;
    const uplift = minimum(spend * responseUnits * unitsDenominator, upliftCap * denominator);
    const supplyLimit = supply * denominator;
    const baselineFulfilled = minimum(baselineDemand, supplyLimit);
    const campaignFulfilled = minimum(baselineDemand + uplift, supplyLimit);
    const incremental = campaignFulfilled - baselineFulfilled;
    const contribution = unitRevenue - unitCost;
    const expected = value => {
        const integer = value / denominator;
        const fraction = value % denominator;
        if (value > BigInt(Number.MAX_SAFE_INTEGER) * denominator
            || value < BigInt(Number.MIN_SAFE_INTEGER) * denominator) {
            throw new RangeError('Scenario expectation exceeds the supported numeric range');
        }
        // Convert only the fractional remainder after integer division to avoid overflowing
        // when the forecast contains a very small decimal exponent.
        const fractionalDigits = fraction * 10n ** 324n / denominator;
        return Number(integer) + Number(fractionalDigits.toString() + 'e-324');
    };
    return {
        quantityPolicy: 'EXPECTED_DEMAND_V1',
        operationalRounding: wholeUnitsRequired ? 'FLOOR_EACH_SUPPLY_CAPPED_PLAN' : 'NOT_REQUIRED',
        baselineExpectedFulfilledUnits: expected(baselineFulfilled),
        expectedFulfilledUnits: expected(campaignFulfilled),
        expectedIncrementalUnits: expected(incremental),
        supplyLimited: campaignFulfilled < baselineDemand + uplift,
        expectedTotalNetRevenueMinor: expected(campaignFulfilled * unitRevenue),
        expectedIncrementalNetRevenueMinor: expected(incremental * unitRevenue),
        expectedIncrementalContributionAfterMarketingMinor: expected(incremental * contribution - spend * denominator),
        ...(wholeUnitsRequired && {
            operationalBaselineUnits: Number(baselineFulfilled / denominator),
            operationalCampaignUnits: Number(campaignFulfilled / denominator)
        })
    };
}
