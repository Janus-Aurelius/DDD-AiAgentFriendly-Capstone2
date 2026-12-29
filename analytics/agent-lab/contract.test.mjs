import assert from 'node:assert/strict';
import test from 'node:test';

import { evidenceId, forecastVersion, laboratory, principal } from './fixture.mjs';

test('scripted executive turns pin evidence, revise the budget, and withhold a held plan', async () => {
    const { state, call } = laboratory();
    // The input transcript first clarifies total revenue and incremental contribution after marketing.
    const metric = (await call('readMetric', { metricId: 'net-revenue' })).value;
    const forecast = (await call('getForecast', { forecastVersion })).value;
    assert.equal(metric.evidenceId, forecast.evidenceId);
    const evaluated = await call('evaluateScenario', { forecastVersion, budgetsMinor: [0, 2000, 1000] });
    assert.equal(evaluated.value.scenarios[1].supplyLimited, true);
    assert.equal(evaluated.value.scenarios[1].totalNetRevenueMinor, 12500);
    assert.equal(evaluated.value.scenarios[1].incrementalContributionAfterMarketingMinor, -625);
    const revised = await call('compareScenarios', { forecastVersion: forecast.version, budgetsMinor: [0, 1500, 1000] });
    assert.equal(revised.value.comparison[0].spendMinor, 1500);
    assert.equal(revised.value.evidenceId, (await call('getEvidence', { evidenceId })).value.evidenceId);
    state.eligibility = 'WITHHELD';
    assert.equal((await call('checkCurrentEligibility')).value.state, 'WITHHELD');
    assert.equal((await call('evaluateScenario', { forecastVersion, budgetsMinor: [0, 1500, 1000] })).code, 'WITHHELD');
    assert.deepEqual((await call('getForecast', { forecastVersion })).value, forecast);
});

test('typed requests deny unauthorized scopes and fail closed on invalid or unavailable evidence', async () => {
    const { state, call } = laboratory();
    const input = { forecastVersion, budgetsMinor: [0, 2000, 1000] };
    assert.equal((await call('evaluateScenario', input, { ...principal, scopes: [] })).code, 'DENIED');
    assert.equal((await call('getEvidence', { evidenceId }, { ...principal, permissions: [] })).code, 'DENIED');
    assert.equal((await call('evaluateScenario', { ...input, budgetsMinor: [1, '2', 3] })).code, 'INVALID_INPUT');
    assert.equal((await call('getForecast', { forecastVersion: 'unknown' })).code, 'UNKNOWN');
    assert.equal((await call('evaluateScenario', input, principal, 51)).code, 'STALE');
    state.expiry = 9;
    assert.equal((await call('evaluateScenario', input)).code, 'STALE');
    state.eligibility = null;
    assert.equal((await call('evaluateScenario', input)).code, 'UNKNOWN');
    state.outage = true;
    assert.deepEqual(await call('evaluateScenario', input), { contractVersion: 1, code: 'UNAVAILABLE' });
});
