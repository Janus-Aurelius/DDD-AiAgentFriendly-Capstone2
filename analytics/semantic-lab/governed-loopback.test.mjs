import assert from 'node:assert/strict';
import { executeQuery, invokeCapability, publication } from './semantic.mjs';
import { governedGoldLab } from './governed-gold-lab.mjs';

const { caller, provider, version, anchor, scopeId, eligible } = await governedGoldLab();
const pin = { ...publication, scopeId };
const result = await executeQuery({
    ...pin,
    document: `query Scoped($version: ID!, $date: String!, $scope: ID!) {
        analyticalSku(scopeId:$scope) {
            skuId forecast(version:$version) { version units }
            eligibility { state }
            metric(input:{metricId:"analytics:expectedDemand", forecastVersion:$version, dimension:SKU,
                aggregation:POINT, targetAt:$date}) { units evidenceId }
        }
    }`,
    variables: { version, date: anchor.targetAt, scope: scopeId }
}, caller, provider);
const stale = process.env.PIM_ANALYTICS_LAB_STALE === 'true';
assert.equal(result.code, stale ? 'QUERY_ERROR' : 'OK');
assert.equal(result.data.analyticalSku.forecast.version, version);
assert.equal(result.data.analyticalSku.eligibility.state, eligible ? 'ELIGIBLE' : 'UNAVAILABLE');
if (stale) {
    assert.equal(result.data.analyticalSku.metric, null);
    assert.deepEqual(result.errors, [{ code: 'STALE', path: ['analyticalSku', 'metric'] }]);
} else assert.equal(result.data.analyticalSku.metric.units, result.data.analyticalSku.forecast.units);
const evaluated = await invokeCapability({ ...pin, id: 'analytics:scenario', version: 1,
    input: { forecastVersion: version, budgetsMinor: [0, 2_000_000, 500_000] }
}, caller, provider);
assert.equal(evaluated.code, stale ? 'STALE' : eligible ? 'OK' : 'UNAVAILABLE');
if (eligible && !stale) assert.equal(evaluated.value.scenarios[1].forecastVersion, version);
else assert.equal(evaluated.value, undefined);
const unknown = await executeQuery({ ...pin,
    document: '{ analyticalSku(scopeId:"vn-online-sku1") { forecast(version:"absent") { units } } }'
}, caller, provider);
assert.equal(unknown.data.analyticalSku.forecast, null);
assert.deepEqual(unknown.errors, [{ code: 'UNKNOWN', path: ['analyticalSku', 'forecast'] }]);
const denied = await executeQuery({ ...pin,
    document: '{ analyticalSku(scopeId:"other-scope") { skuId } }'
}, caller, provider);
assert.equal(denied.data.analyticalSku, null);
assert.deepEqual(denied.errors, [{ code: 'DENIED', path: ['analyticalSku'] }]);
console.log('SEM001 unknown forecast and cross-scope denial verified');
if (stale) console.log('SEM001 actual expired Gold withheld; historical version retained');
console.log('SEM001 governedGold=true eligibility=' + result.data.analyticalSku.eligibility.state + ' verified=true');
