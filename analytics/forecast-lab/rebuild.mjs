import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { evaluateScenario } from '../scenario-lab/evaluate.mjs';

// Keep fractional precision when comparing PostgreSQL receipt time and source instants.
export function instantNs(value) {
    const parts = /^(.*:\d{2})(?:\.(\d{1,9}))?Z$/.exec(value);
    if (!parts) throw new Error('Expected a UTC timestamp');
    return BigInt(Date.parse(parts[1] + 'Z')) * 1000000n
        + BigInt((parts[2] ?? '').padEnd(9, '0'));
}

export function reconstructRelease({ receipts, familyId, skuId, cutoff }) {
    const cutoffNs = instantNs(cutoff);
    const known = receipts.filter(row => instantNs(row.ingestedAt) <= cutoffNs)
        .sort((a, b) => a.offset - b.offset);
    const identities = new Map();
    for (const row of known) {
        if (row.rejection) throw new Error('Rejected Bronze input at cutoff');
        const fact = JSON.parse(row.envelope);
        if (fact.familyId !== familyId || instantNs(fact.occurredAt) > cutoffNs) continue;
        const previous = identities.get(fact.eventId);
        if (previous && previous.envelope !== row.envelope) throw new Error('Conflicting source identity');
        if (!previous) identities.set(fact.eventId, { ...row, fact });
    }
    const history = [...identities.values()].sort((a, b) => a.fact.sequence - b.fact.sequence);
    if (history.some(({ fact }, index) => fact.sequence !== index + 1)) throw new Error('Incomplete Bronze sequence');

    let release;
    let retired = false;
    const holds = new Map();
    for (const { fact } of history) {
        if (fact.type === 'ReleasePublished') release = fact.data;
        if (fact.type === 'SkuRetired' && fact.data.skuId === skuId) retired = true;
        if (fact.type === 'RestrictionChanged' && (!fact.data.skuId || fact.data.skuId === skuId)) {
            holds.set(fact.data.holdId, { state: fact.data.state, sequence: fact.sequence });
        }
    }
    const releaseSequence = history.findLast(({ fact }) => fact.type === 'ReleasePublished')?.fact.sequence ?? 0;
    const historicallyEligible = !retired && Boolean(release?.skus.some(member => member.skuId === skuId))
        && [...holds.values()].every(hold => hold.state !== 'WITHHELD' && hold.sequence < releaseSequence);
    return { familyId, skuId, cutoff, historicallyEligible, releaseId: release?.releaseId,
        receipts: history.map(({ fact, topic, partition, offset }) => ({ id: fact.eventId, topic, partition, offset })) };
}

export function rebuild({ commercial, skuId, cutoff, ...source }) {
    const lifecycle = reconstructRelease({ ...source, skuId, cutoff });
    const cutoffNs = instantNs(cutoff);
    const observations = commercial.filter(row => row.skuId === skuId && instantNs(row.recordedAt) <= cutoffNs
        && instantNs(row.effectiveAt) <= cutoffNs && row.units !== null && !row.stockout)
        .sort((a, b) => a.effectiveAt.localeCompare(b.effectiveAt) || a.id.localeCompare(b.id));
    if (observations.length < 7) throw new Error('Insufficient dated observations');
    const recent = observations.slice(-7);
    const silver = { ...lifecycle, observationIds: recent.map(row => row.id) };
    const units = Math.round(recent.reduce((total, row) => total + row.units, 0) / 7);
    const version = createHash('sha256').update(JSON.stringify({ silver, recent, model: 'mean-seven-v1' })).digest('hex');
    return { silver, gold: { version, units, model: 'mean-seven-v1' } };
}

if (process.argv[2] === '--stdin') {
    const cpuStart = process.cpuUsage();
    const started = performance.now();
    const input = JSON.parse(readFileSync(0, 'utf8'));
    const result = rebuild(input);
    const { plans, ...fixture } = JSON.parse(readFileSync(new URL('../scenario-lab/example.json', import.meta.url)));
    const scenarios = plans.map(({ spendMinor }) => evaluateScenario({
        ...fixture,
        context: { ...fixture.context, skuId: input.skuId },
        baseline: { ...fixture.baseline, ...result.gold },
        constraints: { ...fixture.constraints, ...input.authority },
        spendMinor
    }));
    const cpu = process.cpuUsage(cpuStart);
    console.log(JSON.stringify({ ...result, scenarios, resources: { elapsedMs: performance.now() - started,
        cpuMicros: cpu.user + cpu.system, residentBytes: process.memoryUsage().rss } }));
}
