import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import { performance } from 'node:perf_hooks';
import { generate, seeds, tiers, version } from './generate.mjs';
import { fit } from './ridge.mjs';
import { closeNumber, shadowBatch, shadowFit } from './shadow.mjs';
import { visibleObservation } from './visibility.mjs';

const hash = value => createHash('sha256').update(JSON.stringify(value)).digest('hex');
const tier = Number(process.argv[2] ?? 1);
if (!tiers[tier]) throw new Error('Choose approved tier 1 or 2');
const [skus, days] = tiers[tier];
const frozen = process.env.PIM_RIDGE_PYTHON && new Map(readFileSync(
    new URL(`../../docs/recovery/evidence/rec-anl-003-tier${tier}.jsonl`, import.meta.url), 'utf8'
).trim().split('\n').map(line => {
    const entry = JSON.parse(line);
    return [entry.seed, entry];
}));

function compare(observed, horizon, shadow, benchmarkSeed) {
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
    if (benchmarkSeed !== undefined) {
        const name = 'tier' + tier + '-' + benchmarkSeed + '-h' + horizon + '.json';
        writeFileSync(process.env.PIM_RIDGE_BATCH_DIR + '/' + name, JSON.stringify({
            features: train.map(row => row.x), labels: train.map(row => row.y),
            predict: heldOut.map(row => row.x), columns: [6, 10]
        }));
    }
    const fitStarted = performance.now();
    const models = [fit(train, 6), fit(train, 10)];
    const predict = (x, model) => Math.max(0, model.reduce((sum, weight, i) => sum + weight * x[i], 0));
    const referencePredictors = models.map(model => s => predict(s.x, model));
    const score = (rows, predictors) => [s => s.weekly, ...predictors].map(fn => {
        let error = 0, signed = 0, actual = 0;
        for (const s of rows) {
            const delta = fn(s) - s.y;
            error += Math.abs(delta); signed += delta; actual += s.y;
        }
        return { n: rows.length, mae: rows.length ? error / rows.length : null,
            bias: rows.length ? signed / rows.length : null, wape: actual ? error / actual : null };
    });
    const cohorts = {
        overall: heldOut, launch: heldOut.filter(s => s.launch),
        ...Object.fromEntries(['weak', 'moderate', 'complex'].map(e => [e, heldOut.filter(s => s.segment === e)]))
    };
    const referenceMetrics = Object.fromEntries(Object.entries(cohorts)
        .map(([name, rows]) => [name, score(rows, referencePredictors)]));
    if (shadow) {
        const predictionRows = heldOut.map(s => s.x);
        const referencePredictions = referencePredictors.map(predictor => heldOut.map(predictor));
        const jsElapsedMs = performance.now() - fitStarted;
        const batch = process.env.PIM_RIDGE_BATCH === '1'
            ? shadowBatch(train, predictionRows, [6, 10], models, referencePredictions) : null;
        const candidates = batch?.candidates ?? [6, 10].map((columns, i) =>
            shadowFit(train, predictionRows, columns, models[i], referencePredictions[i]));
        const rowsByIndex = new Map(heldOut.map((row, index) => [row, index]));
        const predictors = candidates.map(candidate => row => candidate.predictions[rowsByIndex.get(row)]);
        let maxMetricError = 0;
        for (const [name, rows] of Object.entries(cohorts)) {
            score(rows, predictors).forEach((metrics, i) => {
                const reference = referenceMetrics[name][i];
                assert.equal(metrics.n, reference.n);
                for (const key of ['mae', 'bias', 'wape']) {
                    if (reference[key] === null) assert.equal(metrics[key], null);
                    else maxMetricError = Math.max(maxMetricError, closeNumber(metrics[key], reference[key]));
                }
            });
        }
        shadow.push({ horizon, train: train.length, scored: heldOut.length, maxMetricError, jsElapsedMs,
            jsProcessPeakRssKiB: process.resourceUsage().maxRSS, batch: batch?.measurements, models: candidates.map(c => c.measurements) });
    }
    return { horizon, trainEnd, testStart, train: train.length, coverage: heldOut.length / opportunities,
        conditions: {
            missing: observed.filter(r => r.day >= testStart && r.sales === null).length,
            held: observed.filter(r => r.day >= testStart && r.held).length,
            stockout: observed.filter(r => r.day >= testStart && r.stockout).length
        },
        overall: referenceMetrics.overall, launch: referenceMetrics.launch,
        environments: Object.fromEntries(['weak', 'moderate', 'complex'].map(e => [e, referenceMetrics[e]])) };
}

for (const seed of seeds) {
    const start = performance.now(), { observed, truth } = generate(skus, days, seed);
    const generated = performance.now();
    assert.equal(observed.length, skus * days);
    assert.equal(truth.length, observed.length);
    assert.ok(observed.every(r => !('demand' in r) && !('uplift' in r)));
    const shadow = process.env.PIM_RIDGE_PYTHON ? [] : undefined;
    const results = [1, 7].map(h => compare(observed, h, shadow, process.env.PIM_RIDGE_BATCH_DIR ? seed : undefined));
    const transformed = performance.now();
    const digest = hash(observed);
    if (frozen) {
        assert.equal(digest, frozen.get(seed).digest);
        assert.deepEqual(results, frozen.get(seed).results);
    }
    const replayStart = performance.now();
    const replay = generate(skus, days, seed).observed;
    assert.equal(hash(replay), digest);
    assert.deepEqual([1, 7].map(h => compare(replay, h)), results);
    console.log(JSON.stringify({ version, tier, seed, rows: observed.length, digest,
        observedBytes: Buffer.byteLength(JSON.stringify(observed)), generateMs: generated - start,
        transformAndFitMs: transformed - generated, replayMs: performance.now() - replayStart,
        peakRssKiB: process.resourceUsage().maxRSS, results, shadow }));
}
