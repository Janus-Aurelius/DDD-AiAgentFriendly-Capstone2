import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { evaluateScenario } from './evaluate.mjs';

const { plans, ...fixture } = JSON.parse(readFileSync(new URL('./example.json', import.meta.url), 'utf8'));
const rows = readFileSync(0, 'utf8').split(/\r?\n/)
    .filter(line => /^\d+\|(ELIGIBLE|WITHHELD|UNKNOWN)\|\d+\|\d+$/.test(line))
    .map(line => line.split('|'));
assert.equal(rows.length, 8, 'Expected four fixed extract rows and four replay rows');

const compare = entries => entries.map(([id, pimEligibility, supply, receipts]) => ({
    checkpoint: Number(id), receipts: Number(receipts),
    plans: plans.map(({ name, spendMinor }) => ({
        name,
        ...evaluateScenario({ ...fixture, spendMinor, constraints: {
            pimEligibility, sellableUnits: Number(supply), evidenceRef: `synthetic-checkpoint-${id}`
        } })
    }))
}));
const fixed = compare(rows.slice(0, 4));
const replay = compare(rows.slice(4));
assert.deepEqual(replay, fixed);
assert.equal(replay[1].plans[1].reason, 'PRODUCT_WITHHELD');
assert.equal(replay[2].plans[1].reason, 'ELIGIBILITY_UNAVAILABLE');
assert.equal(replay[3].plans[1].incrementalUnits, 0);
assert.equal(replay[3].plans[1].incrementalContributionAfterMarketingMinor, -2_000_000);
console.log('Matched all 12 scenario results across four as-of checkpoints.');
