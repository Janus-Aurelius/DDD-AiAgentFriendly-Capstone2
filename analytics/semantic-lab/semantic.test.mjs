import assert from 'node:assert/strict';
import { projectGoldForecast } from './gold-reference.mjs';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { laboratory, principal as analytical } from '../agent-lab/fixture.mjs';
import { discoverSemantics, describeSemantics, executeQuery, invokeCapability, publication, publish } from './semantic.mjs';
import { scopedPlannerState } from './task-state.mjs';

const scopeId = 'vn-online-sku1';
const pin = { ...publication, scopeId };
const principal = { scopes: [scopeId], permissions: [...analytical.permissions, 'pim:read', 'pim:schema', 'pim:propose'] };
const targetAt = '2026-12-30T00:00:00Z';
const forecastVersion = 'gold-fixture-v1';
const productQuery = `query Product($scope: ID!) {
  product(scopeId: $scope) {
    skuId revision category { version attributes { key required unit } }
    forecast(version: "gold-fixture-v1") { units version }
    eligibility { state }
    metric(input:{metricId:"analytics:expectedDemand", forecastVersion:"gold-fixture-v1", dimension:SKU,
      aggregation:POINT, targetAt:"2026-12-30T00:00:00Z"}) { units evidenceId }
  }
}`;

function providers() {
    const { state, call } = laboratory();
    const submitted = [];
    const adapter = {
        product: () => ({ skuId: 'sku1', revision: 'r2', categoryId: 'bottle', schemaVersion: 's3' }),
        analyticalIdentity: () => ({ skuId: 'sku1' }),
        category: (actor, scope, category, version) => ({ id: category, version,
            attributes: [{ key: 'volume', type: 'DECIMAL', required: true, unit: 'mL' }] }),
        forecast: async (actor, scope, version) => {
            const result = await call('getForecast', { forecastVersion: version }, actor);
            return result.code === 'OK' ? { ...result.value, targetAt } : null;
        },
        eligibility: async (actor) => (await call('checkCurrentEligibility', {}, actor)).value,
        evaluateScenario: (actor, scope, input) => call('evaluateScenario', input, actor),
        submitProposal: (actor, scope, input) => {
            if (!actor.permissions.includes('pim:propose') || !actor.scopes.includes(scope)) return { code: 'DENIED' };
            if (input?.revision !== 'r2' || input.schemaVersion !== 's3') return { code: 'STALE' };
            if (!input.evidenceId || input.diff?.volume <= 0 || typeof input.diff?.volume !== 'number') {
                return { code: 'INVALID_INPUT' };
            }
            submitted.push(input);
            return { code: 'OK', state: 'PENDING_REVIEW' };
        }
    };
    return { adapter, state, submitted };
}

test('publishes referenced bindings and denies drift or unauthorized discovery', () => {
    const source = JSON.parse(readFileSync(new URL('./catalog.v1.json', import.meta.url)));
    assert.equal(publish(source), publication.digest);
    const binding = source.records.at(-1);
    binding.permission = 'pim:read';
    assert.throws(() => publish(source), /Binding permission drift/);
    binding.permission = 'analytics:read';
    binding.coordinate = 'Product.metric.extra';
    assert.throws(() => publish(source), /Binding drift/);
    source.records.at(-1).coordinate = 'Product.unknown';
    assert.throws(() => publish(source), /Binding drift/);
    source.records.at(-1).target = 'analytics:absent';
    assert.throws(() => publish(source), /Unresolved semantic reference/);
    const limited = { ...principal, permissions: ['pim:read'] };
    assert.deepEqual(discoverSemantics(pin, limited).records.map(r => r.id), ['pim:sku', 'binding:product']);
    const product = describeSemantics({ ...pin, refs: [{ id: 'pim:sku', version: 1 }] }, limited);
    assert.deepEqual(product.records[0].relationships, []);
    assert.equal(describeSemantics({ ...pin, refs: [{ id: 'pim:category', version: 1 }] }, limited).code, 'UNKNOWN');
    assert.equal(discoverSemantics({ ...pin, digest: 'old' }, principal).code, 'STALE');
});

test('analytical discovery and reads need no working-product grant', async () => {
    const { adapter } = providers();
    const analyst = { scopes: [scopeId], permissions: ['analytics:read', 'analytics:eligibility'] };
    const listed = discoverSemantics({ ...pin, terms: 'analyticalSku' }, analyst);
    assert.deepEqual(listed.records.map(record => record.id), ['binding:analyticalSku']);
    const result = await executeQuery({
        ...pin, document: '{ analyticalSku(scopeId:"vn-online-sku1") { skuId eligibility { state } } '
            + 'working:product(scopeId:"vn-online-sku1") { revision } }'
    }, analyst, adapter);
    assert.equal(result.data.analyticalSku.skuId, 'sku1');
    assert.equal(result.data.analyticalSku.eligibility.state, 'ELIGIBLE');
    assert.equal(result.data.working, null);
    assert.deepEqual(result.errors, [{ code: 'DENIED', path: ['working'] }]);
    const invalid = await executeQuery({
        ...pin, document: '{ analyticalSku(scopeId:"vn-online-sku1") { revision } }'
    }, analyst, adapter);
    assert.equal(invalid.code, 'INVALID_QUERY');
});

test('composes operational context, forecast, metric and eligibility in one validated query', async () => {
    const { adapter } = providers();
    const query = { ...pin, document: productQuery, variables: { scope: scopeId } };
    const result = await executeQuery(query, principal, adapter);
    assert.equal(result.code, 'OK');
    assert.equal(result.data.product.category.attributes[0].unit, 'mL');
    assert.equal(result.data.product.forecast.units, result.data.product.metric.units);
    assert.equal(result.data.product.eligibility.state, 'ELIGIBLE');
    const wrongTime = await executeQuery({ ...query, document: productQuery.replace(targetAt, 'wrong') }, principal, adapter);
    assert.equal(wrongTime.errors[0].code, 'INCOMPATIBLE_PERIOD');
    const incompatible = await executeQuery({ ...query, document: productQuery.replace('aggregation:POINT', 'aggregation:SUM') }, principal, adapter);
    assert.equal(incompatible.code, 'INVALID_QUERY');
    const scoped = await executeQuery({ ...query, variables: { scope: 'wrong' } }, principal, adapter);
    assert.equal(scoped.errors[0].code, 'DENIED');
    const denied = await executeQuery(query, { ...principal, permissions: ['pim:read'] }, adapter);
    assert.equal(denied.data.product.forecast, null);
    assert.equal(denied.errors.every(e => e.code === 'DENIED'), true);
    const aliases = Array.from({ length: 45 }, (_, i) => `a${i}:skuId`).join(' ');
    assert.equal((await executeQuery({ ...pin, document: `{ product(scopeId:"${scopeId}") { ${aliases} } }` }, principal, adapter)).code, 'INVALID_QUERY');
});

test('submits a draft after refresh and withholds scenarios after authority changes', async () => {
    const { adapter, state, submitted } = providers();
    const proposal = { ...pin, id: 'pim:propose', version: 1,
        input: { revision: 'r1', schemaVersion: 's3', evidenceId: 'e1', diff: { volume: 0 } } };
    assert.equal((await invokeCapability(proposal, principal, adapter)).code, 'STALE');
    proposal.input.revision = 'r2';
    assert.equal((await invokeCapability(proposal, principal, adapter)).code, 'INVALID_INPUT');
    proposal.input.diff.volume = 500;
    assert.equal((await invokeCapability(proposal, principal, adapter)).state, 'PENDING_REVIEW');
    assert.equal(submitted.length, 1);
    const scenario = { ...pin, id: 'analytics:scenario', version: 1,
        input: { forecastVersion, budgetsMinor: [0, 2000, 1000] } };
    assert.equal((await invokeCapability(scenario, principal, adapter)).code, 'OK');
    state.eligibility = 'WITHHELD';
    assert.equal((await invokeCapability(scenario, principal, adapter)).code, 'WITHHELD');
    assert.equal((await executeQuery({ ...pin, document: productQuery, variables: { scope: scopeId } }, principal, adapter))
        .data.product.forecast.version, forecastVersion);
});

test('bounds semantic state across turns and strips unselected thread history', () => {
    const state = scopedPlannerState({ objective: 'Check launch', scopeId, ...publication,
        refs: [{ id: 'pim:sku', version: 1 }], verifiedIds: ['sku1'], receipts: [],
        outcome: 'REFRESH', threadHistory: 'unrelated content' });
    assert.equal('threadHistory' in state, false);
    assert.throws(() => scopedPlannerState({ ...state, objective: 'x'.repeat(400) }), /budget/);
});

test('Gold projection preserves fractional demand and rejects wrong version, SKU and time', () => {
    const version = 'a'.repeat(64);
    const skuId = '00000000-0000-4000-8000-000000000001';
    const artifact = { version, skuId, units: 1.25, targetAt, freshUntil: 20,
        evidenceId: 'b'.repeat(64), stale: false, providerPrivate: 'omitted' };
    const current = projectGoldForecast(artifact, version, skuId, 19);
    assert.equal(current.units, 1.25);
    assert.equal(current.stale, false);
    assert.equal(Object.hasOwn(current, 'providerPrivate'), false);
    assert.equal(projectGoldForecast(artifact, version, skuId, 20).stale, true);
    assert.throws(() => projectGoldForecast(artifact, 'c'.repeat(64), skuId, 19));
    assert.throws(() => projectGoldForecast(artifact, version, 'unrelated-sku', 19));
    assert.throws(() => projectGoldForecast({ ...artifact, targetAt: 'tomorrow' }, version, skuId, 19));
});

test('approved synthetic forecast and temporal limits appear in published descriptors', () => {
    const result = describeSemantics({ ...pin, refs: [
        { id: 'analytics:scenario', version: 1 }, { id: 'analytics:forecast', version: 1 }
    ] }, principal);
    assert.equal(result.code, 'OK');
    const [scenario, forecast] = result.records;
    assert.match(scenario.definition, /synthetic monetary and marketing-response/);
    assert.match(scenario.definition, /never observed commercial facts/);
    assert.match(forecast.definition, /fractional statistical expectations/);
    assert.match(forecast.temporal, /no independent business effective and recorded times/);
});

test('query deadline cancels a stalled provider and withholds its details', async () => {
    const keepAlive = setTimeout(() => {}, 3500);
    let canceled = false;
    try {
        const result = await executeQuery({ ...pin,
            document: '{ product(scopeId:"vn-online-sku1") { revision } }'
        }, principal, {
            product: (_, __, signal) => new Promise((resolve, reject) => {
                signal.addEventListener('abort', () => {
                    canceled = true;
                    reject(new Error('private provider details'));
                }, { once: true });
            })
        });
        assert.equal(canceled, true);
        assert.equal(result.code, 'QUERY_ERROR');
        assert.equal(result.errors[0].code, 'UNAVAILABLE');
        assert.doesNotMatch(JSON.stringify(result), /private provider details/);
    } finally {
        clearTimeout(keepAlive);
    }
});
