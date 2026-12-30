const forecastId = value => typeof value === 'string' && /^[0-9a-f]{64}$/.test(value);
const uuid = value => typeof value === 'string'
    && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);

// This profile projects only the reviewed isolated Gold response fields. The provider authorizes scope.
export function projectGoldForecast(value, requestedVersion, authorizedSku, now) {
    if (!forecastId(requestedVersion) || value?.version !== requestedVersion || !uuid(authorizedSku)
        || value.skuId !== authorizedSku || !Number.isFinite(value.units) || value.units < 0
        || typeof value.targetAt !== 'string' || !value.targetAt.endsWith('Z')
        || !Number.isFinite(Date.parse(value.targetAt))
        || typeof value.stale !== 'boolean' || !Number.isSafeInteger(value.freshUntil)
        || !Number.isSafeInteger(now) || !forecastId(value.evidenceId)) {
        throw new Error('Gold forecast contract mismatch');
    }
    return { skuId: authorizedSku, version: value.version, units: value.units, targetAt: value.targetAt,
        evidenceId: value.evidenceId, stale: value.stale || value.freshUntil <= now };
}
