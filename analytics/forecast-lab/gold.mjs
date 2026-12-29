import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { instantNs, reconstructRelease } from './rebuild.mjs';
import { fit } from './ridge.mjs';
import { shadowFit } from './shadow.mjs';

const dayMs = 86400000;
const hash = value => createHash('sha256').update(JSON.stringify(value)).digest('hex');
const timestamp = ms => new Date(ms).toISOString();
const modelVersion = 'ridge-pim-1d-v1';

export function trainGold({ receipts, commercial, members, cutoff }) {
    const cutoffNs = instantNs(cutoff);
    const samples = [];
    const forecastInputs = [];
    const order = [...members].sort((a, b) => a.skuId.localeCompare(b.skuId));
    for (const member of order) {
        const rows = new Map();
        for (const row of commercial.filter(row => row.skuId === member.skuId
            && instantNs(row.recordedAt) <= cutoffNs && instantNs(row.effectiveAt) <= cutoffNs)) {
            const day = Date.parse(row.effectiveAt);
            if (rows.has(day)) throw new Error('Ambiguous commercial day');
            rows.set(day, row);
        }
        const features = (origin) => {
            const state = reconstructRelease({ ...member, receipts, cutoff: timestamp(origin) });
            const lags = [6, 4].map(lag => rows.get(origin - lag * dayMs));
            if (!state.historicallyEligible || lags.some(row => !row || row.stockout
                || !Number.isFinite(row.units) || instantNs(row.recordedAt) > instantNs(timestamp(origin)))) return null;
            const phase = (Math.floor(origin / dayMs) % 7) * 2 * Math.PI / 7;
            return {
                x: [1, lags[0].units / 50, lags[1].units / 50, Math.sin(phase), Math.cos(phase)],
                releaseId: state.releaseId, receipts: state.receipts, lags
            };
        };
        for (const [day, row] of [...rows].sort(([a], [b]) => a - b)) {
            if (!Number.isFinite(row.units) || row.stockout) continue;
            const state = reconstructRelease({ ...member, receipts, cutoff: timestamp(day) });
            const feature = features(day - dayMs);
            if (feature && state.historicallyEligible) {
                samples.push({ skuId: member.skuId, ...feature, y: row.units, target: row,
                    targetReceipts: state.receipts });
            }
        }
        const feature = features(Date.parse(cutoff));
        if (feature) forecastInputs.push({ ...member, ...feature });
    }
    if (samples.length < 5 || !forecastInputs.length) throw new Error('Insufficient eligible history');
    const weights = fit(samples, 5);
    const predictions = forecastInputs.map(({ x }) =>
        Math.max(0, weights.reduce((sum, weight, i) => sum + weight * x[i], 0)));
    const artifacts = (modelVersion, weights, predictions, runtime) => {
        const training = { cutoff, modelVersion, samples, weights, ...(runtime && { runtime }) };
        const trainingVersion = hash(training);
        const forecasts = forecastInputs.map(({ lags, skuId, familyId, releaseId, receipts }, index) => {
            const artifact = {
                schemaVersion: 1, familyId, skuId, releaseId, receipts, cutoff,
                targetAt: timestamp(Date.parse(cutoff) + dayMs), modelVersion, trainingVersion,
                units: predictions[index], observationIds: lags.map(row => row.id)
            };
            return { ...artifact, version: hash(artifact) };
        });
        return { trainingVersion, training, forecasts };
    };
    const reference = {
        ...artifacts(modelVersion, weights, predictions),
        seasonal: artifacts('seasonal-naive-1d-v1', [], forecastInputs.map(({ lags }) => lags[0].units))
    };
    if (!process.env.PIM_RIDGE_PYTHON) return reference;
    const candidate = shadowFit(samples, forecastInputs.map(({ x }) => x), 5, weights, predictions);
    return { ...reference, shadow: artifacts('ridge-pim-1d-python-shadow-v1', candidate.weights,
        candidate.predictions, candidate.measurements.runtime) };
}

if (process.argv[2] === '--gold-stdin') {
    console.log(JSON.stringify(trainGold(JSON.parse(readFileSync(0, 'utf8')))));
}
