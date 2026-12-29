import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

export function closeNumber(candidate, reference) {
    const error = Math.abs(candidate - reference);
    assert.ok(Number.isFinite(candidate) && error <= 1e-8 + 1e-8 * Math.abs(reference),
        `Parity failure: expected ${reference}, received ${candidate}, absolute difference ${error}`);
    return error;
}

function invoke(request) {
    const encodeStart = performance.now();
    const input = JSON.stringify(request);
    const jsEncodeMs = performance.now() - encodeStart;
    const started = performance.now();
    const result = spawnSync(process.env.PIM_RIDGE_PYTHON, [
        fileURLToPath(new URL('./python/ridge_worker.py', import.meta.url))
    ], {
        input, encoding: 'utf8', maxBuffer: 32 * 1024 * 1024, timeout: 120_000,
        env: { ...process.env, OPENBLAS_NUM_THREADS: '1', OMP_NUM_THREADS: '1' }
    });
    if (result.status !== 0) throw new Error(result.error?.message ?? (result.stderr || 'Forecast worker failed'));
    const elapsedMs = performance.now() - started;
    const decodeStarted = performance.now();
    const [output, telemetry] = result.stdout.split('\n', 2).map(JSON.parse);
    const jsDecodeMs = performance.now() - decodeStarted;
    return { output, measurements: { ...telemetry, elapsedMs, jsEncodeMs, jsDecodeMs,
        inputBytes: Buffer.byteLength(input), outputBytes: Buffer.byteLength(result.stdout) } };
}

function verify({ weights, predictions }, referenceWeights, referencePredictions) {
    assert.equal(weights.length, referenceWeights.length);
    assert.equal(predictions.length, referencePredictions.length);
    const maximum = (values, reference) => values.reduce((error, value, i) =>
        Math.max(error, closeNumber(value, reference[i])), 0);
    return { maxCoefficientError: maximum(weights, referenceWeights),
        maxPredictionError: maximum(predictions, referencePredictions) };
}

export function shadowFit(samples, predictionRows, columns, referenceWeights, referencePredictions) {
    const { output, measurements } = invoke({
        features: samples.map(({ x }) => x.slice(0, columns)),
        labels: samples.map(({ y }) => y),
        predict: predictionRows.map(x => x.slice(0, columns))
    });
    return { ...output, measurements: { ...measurements, ...verify(output, referenceWeights, referencePredictions) } };
}

export function shadowBatch(samples, predictionRows, columns, referenceWeights, referencePredictions) {
    const { output, measurements } = invoke({
        features: samples.map(({ x }) => x), labels: samples.map(({ y }) => y),
        predict: predictionRows, columns
    });
    assert.equal(output.results.length, columns.length);
    const candidates = output.results.map((model, index) => ({
        ...model, measurements: verify(model, referenceWeights[index], referencePredictions[index])
    }));
    return { candidates, measurements };
}
