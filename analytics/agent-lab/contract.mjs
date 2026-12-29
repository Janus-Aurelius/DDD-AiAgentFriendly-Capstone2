import { evaluateScenario } from '../scenario-lab/evaluate.mjs';

const id = value => typeof value === 'string' && /^[a-zA-Z0-9._-]{1,96}$/.test(value);
const money = value => Number.isSafeInteger(value) && value >= 0;
const comparison = value => Array.isArray(value) && value.length === 3 && value.every(money)
    && value[0] === 0 && new Set(value).size === 3;

const operations = {
    readMetric: ['analytics:read', { metricId: id }],
    getForecast: ['analytics:read', { forecastVersion: id }],
    checkCurrentEligibility: ['analytics:eligibility', {}],
    evaluateScenario: ['analytics:scenario', { forecastVersion: id, budgetsMinor: comparison }],
    compareScenarios: ['analytics:scenario', { forecastVersion: id, budgetsMinor: comparison }],
    getEvidence: ['analytics:evidence', { evidenceId: id }]
};

// In-process lab contract. The caller identity comes from the test boundary.
export async function executeTool(request, principal, provider, now) {
    const error = code => ({ contractVersion: 1, code });
    if (!request || !Object.hasOwn(operations, request.operation)) return error('INVALID_INPUT');
    const [permission, fields] = operations[request.operation];
    const rules = { scopeId: id, ...fields };
    const { input } = request;
    if (request.contractVersion !== 1 || !input || typeof input !== 'object'
        || Object.keys(input).length !== Object.keys(rules).length
        || !Object.entries(rules).every(([key, valid]) => Object.hasOwn(input, key) && valid(input[key]))) {
        return error('INVALID_INPUT');
    }
    if (!principal?.permissions.includes(permission) || !principal.scopes.includes(input.scopeId)) {
        return error('DENIED');
    }
    const ok = value => ({ contractVersion: 1, code: 'OK', value });
    try {
        if (request.operation === 'readMetric' || request.operation === 'getEvidence') {
            const value = await provider[request.operation](input);
            if (!value) return error('UNKNOWN');
            if (request.operation === 'readMetric' && !(value.freshUntil > now)) return error('STALE');
            return ok(value);
        }
        if (request.operation === 'checkCurrentEligibility') {
            return ok(await currentEligibility(provider, input.scopeId, now));
        }
        const forecast = await provider.getForecast(input);
        if (!forecast || forecast.version !== input.forecastVersion) return error('UNKNOWN');
        if (request.operation === 'getForecast') return ok({ ...forecast, stale: !(forecast.freshUntil > now) });
        if (!(forecast.freshUntil > now)) return error('STALE');
        const eligibility = await currentEligibility(provider, input.scopeId, now);
        if (eligibility.state !== 'ELIGIBLE') return error(eligibility.state);
        const assumptions = await provider.scenarioInputs(input.scopeId, forecast.version);
        if (!assumptions) return error('UNKNOWN');
        const scenarios = input.budgetsMinor.map(spendMinor => evaluateScenario({
            ...assumptions,
            baseline: { ...assumptions.baseline, version: forecast.version, units: forecast.units },
            constraints: { ...assumptions.constraints, pimEligibility: 'ELIGIBLE' },
            spendMinor
        }));
        const value = { eligibility, evidenceId: forecast.evidenceId, scenarios };
        if (request.operation === 'compareScenarios') {
            value.comparison = scenarios.slice(1).map(scenario => ({
                spendMinor: scenario.spendMinor,
                incrementalNetRevenueMinor: scenario.incrementalNetRevenueMinor,
                incrementalContributionAfterMarketingMinor: scenario.incrementalContributionAfterMarketingMinor
            }));
        }
        return ok(value);
    } catch {
        return error('UNAVAILABLE');
    }
}

async function currentEligibility(provider, scopeId, now) {
    const receipt = await provider.checkCurrentEligibility({ scopeId });
    if (!receipt) return { state: 'UNKNOWN' };
    if (!(receipt.observedAt <= now && receipt.freshUntil > now)) return { state: 'STALE' };
    const state = ['ELIGIBLE', 'WITHHELD', 'UNAVAILABLE', 'UNKNOWN'].includes(receipt.state)
        ? receipt.state : 'UNAVAILABLE';
    return { ...receipt, state };
}
