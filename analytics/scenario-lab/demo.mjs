import { readFileSync } from 'node:fs';
import { evaluateScenario } from './evaluate.mjs';

const { plans, ...inputs } = JSON.parse(readFileSync(new URL('./example.json', import.meta.url), 'utf8'));
console.log(JSON.stringify(plans.map(({ name, spendMinor }) => ({
    name, ...evaluateScenario({ ...inputs, spendMinor })
})), null, 2));
