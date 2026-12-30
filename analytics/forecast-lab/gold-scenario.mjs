import { readFileSync } from 'node:fs';
import { evaluateScenario } from '../scenario-lab/evaluate.mjs';

const { forecast, authority, budgetsMinor } = JSON.parse(readFileSync(0, 'utf8'));
const { plans, ...fixture } = JSON.parse(readFileSync(new URL('../scenario-lab/example.json', import.meta.url)));
if (forecast.schemaVersion !== 1 || forecast.skuId !== authority.skuId || forecast.familyId !== authority.familyId
    || Date.parse(forecast.targetAt) - Date.parse(forecast.cutoff) !== 86400000
    || authority.market !== 'VN' || authority.channel !== 'ONLINE') {
    throw new Error('Gold scope or horizon mismatch');
}
const spends = budgetsMinor ?? plans.map(plan => plan.spendMinor);
const scenarios = spends.map(spendMinor => evaluateScenario({
    ...fixture,
    context: { ...fixture.context, skuId: forecast.skuId, market: authority.market, channel: authority.channel,
        horizon: '1d' },
    response: { ...fixture.response, version: 'synthetic-daily-response-v1', unitsAtReferenceSpend: 30,
        maxIncrementalUnits: 30 },
    baseline: { ...fixture.baseline, version: forecast.version, units: forecast.units },
    constraints: { ...fixture.constraints, pimEligibility: authority.eligibility, wholeUnitsRequired: true,
        sellableUnits: 150, evidenceRef: 'synthetic-daily-supply-v1' },
    quantityPolicy: 'EXPECTED_DEMAND_V1',
    spendMinor
}));
console.log(JSON.stringify({ trainingVersion: forecast.trainingVersion, scenarios }));
