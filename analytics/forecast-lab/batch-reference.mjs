import { readFileSync } from 'node:fs';
import { fit } from './ridge.mjs';

const started = performance.now();
const { features, labels, predict, columns } = JSON.parse(readFileSync(0, 'utf8'));
const parseMs = performance.now() - started;
const computeStarted = performance.now();
const results = columns.map(width => {
    const weights = fit(features.map((x, i) => ({ x, y: labels[i] })), width);
    const predictions = predict.map(x => Math.max(0, weights.reduce((sum, weight, i) => sum + weight * x[i], 0)));
    return { weights, predictions };
});
const computeMs = performance.now() - computeStarted;
const encodeStarted = performance.now();
const encoded = JSON.stringify({ results });
const encodeMs = performance.now() - encodeStarted;
console.log(encoded);
console.log(JSON.stringify({ computeMs, parseMs, encodeMs, peakRssKiB: process.resourceUsage().maxRSS }));
