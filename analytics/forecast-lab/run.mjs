import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { performance } from 'node:perf_hooks';
import { generate, seeds, tiers, version } from './generate.mjs';
import { visibleObservation } from './visibility.mjs';

const hash = value => createHash('sha256').update(JSON.stringify(value)).digest('hex');
const tier = Number(process.argv[2] ?? 1);
if (!tiers[tier]) throw new Error('Choose approved tier 1 or 2');
const [skus, days] = tiers[tier];

// Use the same ridge estimator and fixed penalty for both feature sets.
function fit(samples, columns) {
    const matrix = Array.from({ length: columns }, (_, i) =>
        Array.from({ length: columns + 1 }, (_, j) => i === j ? 1 : 0));
    for (const { x, y } of samples) for (let i = 0; i < columns; i++) {
        for (let j = 0; j < columns; j++) matrix[i][j] += x[i] * x[j];
        matrix[i][columns] += x[i] * y;
    }
    for (let i = 0; i < columns; i++) {
        const pivot = matrix[i][i];
        for (let j = i; j <= columns; j++) matrix[i][j] /= pivot;
        for (let k = 0; k < columns; k++) if (k !== i) {
            const factor = matrix[k][i];
            for (let j = i; j <= columns; j++) matrix[k][j] -= factor * matrix[i][j];
        }
    }
    return matrix.map(row => row[columns]);
}

function compare(observed, horizon) {
    const trainEnd = Math.floor(days * .70), testStart = Math.floor(days * .85);
    const train = [], heldOut = [];
    let opportunities = 0;
    for (const row of observed) {
        const origin = row.day - horizon;
        if (origin < 14) continue;
        if (row.day >= testStart) opportunities++;
        if (row.sales === null || row.held || row.stockout || !row.released) continue;
        const history = lag => visibleObservation(observed, row.sku, days, row.day - lag, origin);
        const weekly = history(horizon === 7 ? 14 : 7);
        const prior = history(horizon + 4);
        if (weekly?.sales == null || prior?.sales == null) continue;
        // Identity metadata is fixture-static. Lifecycle features come from a visible observation.
        const base = [1, weekly.sales / 50, prior.sales / 50, Math.sin(2 * Math.PI * row.day / 7),
            Math.cos(2 * Math.PI * row.day / 7), row.day / days];
        const x = [...base, prior.category / 4, Number(prior.released), Number(prior.held),
            Math.max(0, prior.day - prior.launch) / days];
        const sample = { x, y: row.sales, weekly: weekly.sales, segment: row.environment,
            launch: row.day - row.launch < 30 };
        if (row.day < trainEnd && row.recorded < trainEnd) train.push(sample);
        if (row.day >= testStart) heldOut.push(sample);
    }
    const models = [fit(train, 6), fit(train, 10)];
    const predict = (x, model) => Math.max(0, model.reduce((sum, weight, i) => sum + weight * x[i], 0));
    const score = rows => [s => s.weekly, ...models.map(model => s => predict(s.x, model))].map(fn => {
        let error = 0, signed = 0, actual = 0;
        for (const s of rows) {
            const delta = fn(s) - s.y;
            error += Math.abs(delta); signed += delta; actual += s.y;
        }
        return { n: rows.length, mae: rows.length ? error / rows.length : null,
            bias: rows.length ? signed / rows.length : null, wape: actual ? error / actual : null };
    });
    return { horizon, trainEnd, testStart, train: train.length, coverage: heldOut.length / opportunities,
        conditions: {
            missing: observed.filter(r => r.day >= testStart && r.sales === null).length,
            held: observed.filter(r => r.day >= testStart && r.held).length,
            stockout: observed.filter(r => r.day >= testStart && r.stockout).length
        },
        overall: score(heldOut), launch: score(heldOut.filter(s => s.launch)),
        environments: Object.fromEntries(['weak', 'moderate', 'complex'].map(e =>
            [e, score(heldOut.filter(s => s.segment === e))])) };
}

for (const seed of seeds) {
    const start = performance.now(), { observed, truth } = generate(skus, days, seed);
    const generated = performance.now();
    assert.equal(observed.length, skus * days);
    assert.equal(truth.length, observed.length);
    assert.ok(observed.every(r => !('demand' in r) && !('uplift' in r)));
    const results = [1, 7].map(h => compare(observed, h));
    const transformed = performance.now();
    const digest = hash(observed);
    const replayStart = performance.now();
    const replay = generate(skus, days, seed).observed;
    assert.equal(hash(replay), digest);
    assert.deepEqual([1, 7].map(h => compare(replay, h)), results);
    console.log(JSON.stringify({ version, tier, seed, rows: observed.length, digest,
        observedBytes: Buffer.byteLength(JSON.stringify(observed)), generateMs: generated - start,
        transformAndFitMs: transformed - generated, replayMs: performance.now() - replayStart,
        peakRssKiB: process.resourceUsage().maxRSS, results }));
}
