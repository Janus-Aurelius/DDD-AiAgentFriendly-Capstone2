import { executeTool } from './contract.mjs';

export const scopeId = 'vn-online-sku1';
export const forecastVersion = 'gold-fixture-v1';
export const evidenceId = 'evidence-1';
export const principal = {
    permissions: ['analytics:read', 'analytics:eligibility', 'analytics:scenario', 'analytics:evidence'],
    scopes: [scopeId]
};

export function laboratory() {
    const state = { eligibility: 'ELIGIBLE', expiry: 50, outage: false };
    const forecast = { version: forecastVersion, freshUntil: 50, units: 100, evidenceId };
    const provider = {
        readMetric: ({ metricId }) => metricId === 'net-revenue'
            ? { definitionVersion: 'v1', currency: 'VND', valueMinor: 1000, evidenceId, freshUntil: 50 }
            : undefined,
        getForecast: () => forecast,
        getEvidence: request => request.evidenceId === evidenceId
            ? { evidenceId, forecastVersion, receiptIds: ['bronze-fixture-1'], assumptionIds: ['response-v1'] }
            : undefined,
        checkCurrentEligibility: () => {
            if (state.outage) throw Error('Internal dependency error');
            return state.eligibility && { state: state.eligibility, observedAt: 1, freshUntil: state.expiry };
        },
        scenarioInputs: () => ({
            context: { skuId: 'sku1', market: 'VN', channel: 'ONLINE', horizon: '7d', currency: 'VND' },
            baseline: { netRevenuePerUnitMinor: 100, variableCostPerUnitMinor: 45 },
            response: { version: 'response-v1', unitsAtReferenceSpend: 30, referenceSpendMinor: 2000, maxIncrementalUnits: 40 },
            constraints: { evidenceRef: 'supply-fixture-1', sellableUnits: 125 }
        })
    };
    const call = (operation, args = {}, actor = principal, now = 10) =>
        executeTool(JSON.parse(JSON.stringify({ contractVersion: 1, operation, input: { scopeId, ...args } })),
            actor, provider, now).then(result => JSON.parse(JSON.stringify(result)));
    return { state, call, provider };
}
