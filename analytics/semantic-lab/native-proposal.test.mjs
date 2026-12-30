import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { nativeProposalProvider } from './native-proposal.mjs';
import { executeQuery, invokeCapability, publication } from './semantic.mjs';

const scopeId = 'native-proposal-test';
const created = '00000000-0000-4000-8000-000000000006';
const target = {
    familyId: '00000000-0000-4000-8000-000000000001',
    skuId: '00000000-0000-4000-8000-000000000002',
    categoryId: '00000000-0000-4000-8000-000000000003',
    familyVersion: 2, skuVersion: 3, schemaVersion: 1
};
const input = {
    key: '00000000-0000-4000-8000-000000000004', target,
    evidenceId: '00000000-0000-4000-8000-000000000005',
    confidence: 0.99,
    diff: { capacity: { type: 'NUMBER', value: 500, unit: 'mL' } }
};
const principal = { scopes: [scopeId], permissions: ['pim:propose', 'pim:read', 'pim:schema'] };
const invoke = (request, provider) => invokeCapability({
    ...publication, id: 'pim:propose', version: 1, scopeId, input: request
}, principal, provider);
const waiting = { code: 'OK', receipt: { id: created, status: 'PENDING_REVIEW' } };
const readWorking = provider => executeQuery({
    ...publication, scopeId, document: '{ product(scopeId:"native-proposal-test") { skuId revision } }'
}, principal, provider);

if (process.argv.includes('--connected')) {
    test('native PostgreSQL proposal provider preserves exact replay and safe errors', async () => {
        const { endpoint, request, receipt } = JSON.parse(readFileSync(0, 'utf8'));
        const provider = nativeProposalProvider({ endpoint, scopeId, subject: request.target,
            credential: 'Bearer submit-fixture' });
        const working = await executeQuery({ ...publication, scopeId, document: `{
            product(scopeId:"native-proposal-test") {
                proposalTarget { familyId skuId categoryId familyVersion skuVersion schemaVersion }
                category { version attributes { key required unit } }
            }
        }` }, principal, provider);
        assert.equal(working.code, 'OK');
        const observedTarget = { ...working.data.product.proposalTarget };
        for (const key of ['familyVersion', 'skuVersion', 'schemaVersion']) observedTarget[key] = Number(observedTarget[key]);
        assert.deepEqual(observedTarget, request.target);
        assert.equal(working.data.product.category.attributes.find(attribute => attribute.key === 'capacity').unit, 'mL');
        const observed = await invoke({ ...request, target: observedTarget }, provider);
        assert.deepEqual(observed, { code: 'OK', receipt });
        assert.deepEqual(await invoke({ ...request, diff: { capacity: { type: 'NUMBER', value: 1, unit: 'mL' } } }, provider),
            { code: 'CONFLICT', recovery: 'REFRESH_WORKING_CONTEXT' });
        const stranger = nativeProposalProvider({ endpoint, scopeId, subject: request.target,
            credential: 'Bearer unrelated-fixture' });
        assert.deepEqual(await invoke(request, stranger), { code: 'DENIED' });
        const denied = await readWorking(stranger);
        assert.equal(denied.data.product, null);
        assert.deepEqual(denied.errors, [{ code: 'DENIED', path: ['product'] }]);
    });
} else {
    test('forwards native versions, evidence, attributes and idempotency unchanged', async () => {
        let requests = 0;
        const provider = nativeProposalProvider({ endpoint: 'http://127.0.0.1:9876', scopeId, subject: target,
            credential: 'Bearer fixture', fetcher: async (url, options) => {
                requests++;
                assert.equal(url.pathname, '/proposals');
                assert.equal(options.redirect, 'error');
                assert.equal(options.headers.authorization, 'Bearer fixture');
                assert.deepEqual(JSON.parse(options.body), input);
                return new Response(JSON.stringify({ ...waiting.receipt, confidential: 'not-for-agent' }));
            }
        });
        assert.deepEqual(await invoke(input, provider), waiting);
        assert.deepEqual(await invoke(input, provider), waiting);
        assert.equal((await invoke({ ...input, target: { ...target, skuId: target.familyId } }, provider)).code, 'DENIED');
        assert.equal((await invoke({ ...input, target: { ...target, schemaVersion: 'forecast-v1' } }, provider)).code, 'INVALID_INPUT');
        assert.equal((await invoke({ ...input, confidence: 1.01 }, provider)).code, 'INVALID_INPUT');
        assert.equal(requests, 2);
    });

    test('does not retry or infer business absence from a missing route', async () => {
        for (const [status, code] of [[404, 'UNAVAILABLE'], [503, 'UNAVAILABLE'], [401, 'DENIED'],
            [403, 'DENIED'], [409, 'CONFLICT'], [422, 'INVALID_INPUT']]) {
            let calls = 0;
            const provider = nativeProposalProvider({ endpoint: 'http://127.0.0.1:9876', scopeId, subject: target,
                credential: 'Bearer fixture', fetcher: async () => {
                    calls++;
                    return new Response('private provider detail', { status });
                }
            });
            const result = await invoke(input, provider);
            assert.equal(result.code, code);
            assert.equal(calls, 1);
            assert.doesNotMatch(JSON.stringify(result), /private provider detail/);
        }
    });

    test('working-read disclosure distinguishes transport absence from scoped denial', async () => {
        for (const [status, code] of [[403, 'DENIED'], [404, 'UNAVAILABLE'], [503, 'UNAVAILABLE']]) {
            const provider = nativeProposalProvider({
                endpoint: 'http://127.0.0.1:9876', scopeId, subject: target, credential: 'Bearer fixture',
                fetcher: async () => new Response('private details', { status })
            });
            const result = await readWorking(provider);
            assert.equal(result.data.product, null);
            assert.deepEqual(result.errors, [{ code, path: ['product'] }]);
            assert.doesNotMatch(JSON.stringify(result), /private details/);
        }
    });
}

test('the native working read honors the caller cancellation signal', async () => {
    const controller = new AbortController();
    const provider = nativeProposalProvider({
        endpoint: 'http://127.0.0.1:9876', scopeId, subject: target, credential: 'Bearer fixture',
        fetcher: async (_, options) => {
            assert.equal(options.signal, controller.signal);
            options.signal.throwIfAborted();
        }
    });
    controller.abort();
    await assert.rejects(provider.product(principal, scopeId, controller.signal), { name: 'AbortError' });
});
