import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { generate } from './generate.mjs';
import { visibleObservation } from './visibility.mjs';
import { evaluateScenario } from '../scenario-lab/evaluate.mjs';

test('late arrivals cannot revise evidence visible at an earlier origin', () => {
    const { observed } = generate(1, 20, 171);
    const row = { ...observed[7], recorded: 12, sales: 999 };
    observed[7] = row;
    assert.equal(visibleObservation(observed, 0, 20, 7, 10), undefined);
    assert.equal(visibleObservation(observed, 0, 20, 11, 10), undefined);
    assert.equal(visibleObservation(observed, 0, 20, 7, 12).sales, 999);
});

test('a post-forecast hold blocks every campaign without changing forecast evidence', () => {
    const { plans, ...fixture } = JSON.parse(readFileSync(new URL('../scenario-lab/example.json', import.meta.url)));
    const before = plans.map(plan => evaluateScenario({ ...fixture, spendMinor: plan.spendMinor }));
    const after = plans.map(plan => evaluateScenario({ ...fixture, spendMinor: plan.spendMinor,
        constraints: { ...fixture.constraints, pimEligibility: 'WITHHELD', evidenceRef: 'later-hold' } }));
    assert.equal(before[1].incrementalContributionAfterMarketingMinor, -800_000);
    assert.ok(after.every(result => result.status === 'BLOCKED' && result.reason === 'PRODUCT_WITHHELD'));
    assert.ok(after.every(result => result.forecastVersion === before[0].forecastVersion));
    assert.equal(fixture.constraints.pimEligibility, 'ELIGIBLE');
});
