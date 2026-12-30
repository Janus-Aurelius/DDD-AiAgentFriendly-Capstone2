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
assert.equal(result.code, 'OK');
assert.equal(result.data.analyticalSku.forecast.version, version);
assert.equal(result.data.analyticalSku.eligibility.state, eligible ? 'ELIGIBLE' : 'UNAVAILABLE');
assert.equal(result.data.analyticalSku.metric.units, result.data.analyticalSku.forecast.units);
const evaluated = await invokeCapability({ ...pin, id: 'analytics:scenario', version: 1,
    input: { forecastVersion: version, budgetsMinor: [0, 2_000_000, 500_000] }
}, caller, provider);
assert.equal(evaluated.code, eligible ? 'OK' : 'UNAVAILABLE');
if (eligible) assert.equal(evaluated.value.scenarios[1].forecastVersion, version);
else assert.equal(evaluated.value, undefined);
console.log('SEM001 governedGold=true eligibility=' + result.data.analyticalSku.eligibility.state + ' verified=true');
