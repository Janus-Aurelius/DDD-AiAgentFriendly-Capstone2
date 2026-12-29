import assert from 'node:assert/strict';
import { executeQuery, invokeCapability, publication } from './semantic.mjs';

// Launched only by the disposable PIM fixture while its issuer and loopback provider are active.
const endpoint = new URL(process.env.PIM_ANALYTICS_LAB_URL);
assert.equal(endpoint.protocol, 'http:');
assert.equal(endpoint.hostname, '127.0.0.1');
assert.equal(endpoint.pathname, '/analytical-tool');
const version = process.env.PIM_ANALYTICS_LAB_VERSION;
const scopeId = 'vn-online-sku1';
const caller = { scopes: [scopeId], permissions: ['pim:read', 'analytics:read', 'analytics:eligibility', 'analytics:scenario'] };
const pin = { ...publication, scopeId };
const eligible = process.env.PIM_ANALYTICS_LAB_ELIGIBLE === 'true';

async function call(operation, input, signal) {
    const response = await fetch(endpoint, {
        method: 'POST', redirect: 'error', signal: signal ?? AbortSignal.timeout(4000),
        headers: { authorization: process.env.PIM_ANALYTICS_LAB_TOKEN, 'content-type': 'application/json' },
        body: JSON.stringify({ contractVersion: 1, operation, input: { scopeId, ...input } })
    });
    assert.equal(response.status, 200);
    return response.json();
}

const seed = await call('getForecast', { forecastVersion: version });
assert.equal(seed.code, 'OK');
// The root identity here comes from the authorized Gold scope, not a working-product read.
const provider = {
    product: () => ({ skuId: seed.value.skuId, revision: version }),
    forecast: async (principal, scope, forecastVersion, signal) =>
        (await call('getForecast', { forecastVersion }, signal)).value,
    eligibility: async (principal, scope, signal) => (await call('checkCurrentEligibility', {}, signal)).value,
    evaluateScenario: (principal, scope, input) => call('evaluateScenario', input)
};
const result = await executeQuery({
    ...pin,
    document: `query Scoped($version: ID!, $date: String!, $scope: ID!) {
        product(scopeId:$scope) {
            skuId forecast(version:$version) { version units }
            eligibility { state }
            metric(input:{metricId:"analytics:expectedDemand", forecastVersion:$version, dimension:SKU,
                aggregation:POINT, targetAt:$date}) { units evidenceId }
        }
    }`,
    variables: { version, date: seed.value.targetAt, scope: scopeId }
}, caller, provider);
assert.equal(result.code, 'OK');
assert.equal(result.data.product.forecast.version, version);
assert.equal(result.data.product.eligibility.state, eligible ? 'ELIGIBLE' : 'UNAVAILABLE');
assert.equal(result.data.product.metric.units, result.data.product.forecast.units);
const evaluated = await invokeCapability({ ...pin, id: 'analytics:scenario', version: 1,
    input: { forecastVersion: version, budgetsMinor: [0, 2_000_000, 500_000] }
}, caller, provider);
assert.equal(evaluated.code, eligible ? 'OK' : 'UNAVAILABLE');
if (eligible) assert.equal(evaluated.value.scenarios[1].forecastVersion, version);
else assert.equal(evaluated.value, undefined);
console.log('SEM001 governedGold=true eligibility=' + result.data.product.eligibility.state + ' verified=true');
