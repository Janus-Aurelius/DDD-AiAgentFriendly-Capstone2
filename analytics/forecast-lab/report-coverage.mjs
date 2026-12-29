import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { generate, tiers } from './generate.mjs';
import { visibleObservation } from './visibility.mjs';

const entries = readFileSync(process.argv[2], 'utf8').trim().split('\n').map(JSON.parse);
for (const entry of entries) {
    const { tier, seed, results } = entry;
    const [skus, days] = tiers[tier];
    const { observed } = generate(skus, days, seed);
    assert.equal(createHash("sha256").update(JSON.stringify(observed)).digest("hex"), entry.digest,
        "Frozen test input changed");
    for (const result of results) {
        const { horizon, testStart, overall } = result;
        const counts = { prelaunch: 0, held: 0, stockout: 0, missingTarget: 0, unavailableHistory: 0, scored: 0 };
        for (const row of observed) {
            if (row.day < testStart) continue;
            const origin = row.day - horizon;
            const history = lag => visibleObservation(observed, row.sku, days, row.day - lag, origin);
            if (!row.released) counts.prelaunch++;
            else if (row.held) counts.held++;
            else if (row.stockout) counts.stockout++;
            else if (row.sales === null) counts.missingTarget++;
            else if (history(horizon === 7 ? 14 : 7)?.sales == null || history(horizon + 4)?.sales == null) {
                counts.unavailableHistory++;
            } else counts.scored++;
        }
        assert.ok(overall.every(model => model.n === counts.scored));
        assert.equal(Object.values(counts).reduce((a, b) => a + b, 0), skus * (days - testStart));
        console.log(JSON.stringify({ tier, seed, horizon, ...counts, pairedMaeImprovement: overall[1].mae - overall[2].mae }));
    }
}
