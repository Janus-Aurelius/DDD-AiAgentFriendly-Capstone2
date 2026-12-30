import assert from 'node:assert/strict';
import { projectGoldForecast } from './gold-reference.mjs';

export async function governedGoldLab() {
    // Launched only by the disposable PIM fixture while its issuer and loopback provider are active.
    const endpoint = new URL(process.env.PIM_ANALYTICS_LAB_URL);
    assert.equal(endpoint.protocol, 'http:');
    assert.equal(endpoint.hostname, '127.0.0.1');
    assert.equal(endpoint.pathname, '/analytical-tool');
    const version = process.env.PIM_ANALYTICS_LAB_VERSION;
    const scopeId = 'vn-online-sku1';
    const caller = { scopes: [scopeId], permissions: ['analytics:read', 'analytics:eligibility', 'analytics:scenario'] };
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
    const scopedSku = seed.value.skuId;
    const anchor = projectGoldForecast(seed.value, version, scopedSku, Date.now());
    // The root identity here comes from the authorized Gold scope, not a working-product read.
    const provider = {
        analyticalIdentity: () => ({ skuId: scopedSku }),
        forecast: async (principal, scope, forecastVersion, signal) => {
            const reply = await call('getForecast', { forecastVersion }, signal);
            if (reply.code === 'UNKNOWN') return null;
            if (reply.code !== 'OK') throw new Error('Gold provider unavailable');
            return projectGoldForecast(reply.value, forecastVersion, scopedSku, Date.now());
        },
        eligibility: async (principal, scope, signal) => (await call('checkCurrentEligibility', {}, signal)).value,
        evaluateScenario: (principal, scope, input) => call('evaluateScenario', input)
    };
    return { caller, provider, version, anchor, scopeId, eligible };
}
