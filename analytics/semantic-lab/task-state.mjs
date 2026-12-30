// Prototype projection of the state exposed to planning. Token limits belong to the selected model adapter.
export function scopedPlannerState(input) {
    const { objective, scopeId, revision, digest, refs = [], verifiedIds = [], receipts = [], outcome } = input;
    const id = value => typeof value === 'string' && /^[A-Za-z0-9:_-]{1,96}$/.test(value);
    if (typeof objective !== 'string' || objective.length < 1 || objective.length > 320
        || ![scopeId, revision, digest].every(id) || (outcome && !id(outcome))
        || !Array.isArray(refs) || refs.length > 4
        || refs.some(ref => !id(ref?.id) || !Number.isSafeInteger(ref.version) || ref.version < 1)
        || [verifiedIds, receipts].some(items => !Array.isArray(items) || items.length > 8 || items.some(item => !id(item)))) {
        throw new Error('Semantic task state exceeds budget or has invalid references');
    }
    const state = { objective, scopeId, revision, digest, refs: refs.map(({ id, version }) => ({ id, version })),
        verifiedIds: [...verifiedIds], receipts: [...receipts], outcome };
    if (Buffer.byteLength(JSON.stringify(state)) > 2048) throw new Error('Semantic task state exceeds budget');
    return state;
}
