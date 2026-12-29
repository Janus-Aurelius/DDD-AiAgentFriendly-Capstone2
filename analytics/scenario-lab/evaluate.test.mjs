import { readFileSync } from 'node:fs';
import assert from 'node:assert/strict';
import test from 'node:test';
import { evaluateScenario } from './evaluate.mjs';

const { plans, ...fixture } = JSON.parse(readFileSync(new URL('./example.json', import.meta.url), 'utf8'));
const evaluate = (plan) => evaluateScenario({ ...fixture, spendMinor: plan.spendMinor });

test('compares three plans against the same baseline and distinguishes revenue from contribution', () => {
    const [baseline, requested, alternative] = plans.map(evaluate);
    assert.equal(baseline.totalNetRevenueMinor, 4_000_000);
    assert.equal(baseline.incrementalContributionAfterMarketingMinor, 0);
    assert.equal(requested.totalNetRevenueMinor, 7_000_000);
    assert.equal(requested.incrementalNetRevenueMinor, 3_000_000);
    assert.equal(requested.incrementalContributionAfterMarketingMinor, -800_000);
    assert.equal(alternative.incrementalContributionAfterMarketingMinor, -200_000);
    assert.equal(requested.responseVersion, fixture.response.version);
});

test('caps both baseline and campaign by supply when it is below baseline demand', () => {
    const result = evaluateScenario({ ...fixture, spendMinor: 2_000_000,
        constraints: { ...fixture.constraints, sellableUnits: 350 } });
    assert.equal(result.baselineFulfilledUnits, 350);
    assert.equal(result.fulfilledUnits, 350);
    assert.equal(result.incrementalUnits, 0);
    assert.equal(result.supplyLimited, true);
    assert.equal(result.incrementalContributionAfterMarketingMinor, -2_000_000);
});

test('withholds outcomes on held and unknown eligibility', () => {
    for (const [pimEligibility, reason] of [['WITHHELD', 'PRODUCT_WITHHELD'], ['UNKNOWN', 'ELIGIBILITY_UNAVAILABLE']]) {
        const result = evaluateScenario({ ...fixture, spendMinor: 2_000_000,
            constraints: { ...fixture.constraints, pimEligibility } });
        assert.equal(result.status, 'BLOCKED');
        assert.equal(result.reason, reason);
        assert.equal('totalNetRevenueMinor' in result, false);
    }
});

test('rejects invalid numbers and results outside the supported integer range', () => {
    assert.throws(() => evaluateScenario({ ...fixture, spendMinor: 1.5 }), RangeError);
    assert.throws(() => evaluateScenario({ ...fixture, spendMinor: 0,
        baseline: { ...fixture.baseline, netRevenuePerUnitMinor: Number.MAX_SAFE_INTEGER } }), RangeError);
    assert.throws(() => evaluateScenario({ ...fixture, spendMinor: 0,
        response: { ...fixture.response, referenceSpendMinor: 0 } }), RangeError);
});

test('preserves expected units and money and floors only operational quantities', () => {
    const request = {
        ...fixture,
        quantityPolicy: 'EXPECTED_DEMAND_V1',
        spendMinor: 2,
        baseline: { ...fixture.baseline, units: 0.7, netRevenuePerUnitMinor: 100, variableCostPerUnitMinor: 40 },
        response: { ...fixture.response, referenceSpendMinor: 20, unitsAtReferenceSpend: 3 }
    };
    const analytical = evaluateScenario(request);
    assert.equal(analytical.contractVersion, 2);
    assert.equal(analytical.baselineExpectedFulfilledUnits, 0.7);
    assert.equal(analytical.expectedFulfilledUnits, 1);
    assert.equal(analytical.expectedIncrementalNetRevenueMinor, 30);
    assert.equal(analytical.expectedIncrementalContributionAfterMarketingMinor, 16);
    assert.equal(analytical.operationalRounding, 'NOT_REQUIRED');
    assert.equal('operationalCampaignUnits' in analytical, false);

    const operational = evaluateScenario({ ...request,
        constraints: { ...request.constraints, sellableUnits: 1, wholeUnitsRequired: true } });
    assert.equal(operational.operationalRounding, 'FLOOR_EACH_SUPPLY_CAPPED_PLAN');
    assert.equal(operational.operationalBaselineUnits, 0);
    assert.equal(operational.operationalCampaignUnits, 1);
    assert.equal(operational.expectedIncrementalUnits, 0.3);
    const capped = evaluateScenario({ ...request, baseline: { ...request.baseline, units: 0.9 },
        constraints: { ...request.constraints, sellableUnits: 1 } });
    assert.equal(capped.expectedFulfilledUnits, 1);
    assert.equal(capped.expectedIncrementalUnits, 0.1);
    assert.equal(capped.supplyLimited, true);
    const held = evaluateScenario({ ...request, constraints: { ...request.constraints, pimEligibility: 'WITHHELD' } });
    assert.equal(held.status, 'BLOCKED');
    assert.equal('expectedFulfilledUnits' in held, false);
});
